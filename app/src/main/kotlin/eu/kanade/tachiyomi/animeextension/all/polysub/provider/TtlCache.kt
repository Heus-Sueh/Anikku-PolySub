package eu.kanade.tachiyomi.animeextension.all.polysub.provider

import eu.kanade.tachiyomi.network.GET
import okhttp3.Headers
import okhttp3.OkHttpClient
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Lightweight thread-safe LRU + TTL in-memory cache with zero external dependencies.
 */
class TtlCache<V : Any>(
    private val maxEntries: Int = 256,
) {
    private data class Entry<V>(val value: V, val expiresAtMs: Long)

    private val map = object : LinkedHashMap<String, Entry<V>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry<V>>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun get(key: String, nowMs: Long = System.currentTimeMillis()): V? {
        val entry = map[key] ?: return null
        if (entry.expiresAtMs <= nowMs) {
            map.remove(key)
            return null
        }
        return entry.value
    }

    @Synchronized
    fun put(key: String, value: V, ttlMs: Long, nowMs: Long = System.currentTimeMillis()) {
        if (ttlMs <= 0L) return
        map[key] = Entry(value, nowMs + ttlMs)
    }

    @Synchronized
    fun clear() {
        map.clear()
    }
}

/**
 * Shared HTTP response cache + bounded daemon thread pool for parallel provider/uploader fan-out.
 */
object ProviderRuntime {
    const val TTL_FEED_MS: Long = 3L * 60_000L // 3 minutes
    const val TTL_SEADEX_MS: Long = 6L * 3_600_000L // 6 hours
    const val TTL_ANILIST_TITLE_MS: Long = 24L * 3_600_000L // 24 hours
    const val HTTP_TIMEOUT_SECONDS: Long = 8L

    val httpCache = TtlCache<String>(maxEntries = 200)

    private val executor = Executors.newFixedThreadPool(6) { runnable ->
        Thread(runnable, "polysub-io").apply { isDaemon = true }
    }

    fun fetchCachedText(
        client: OkHttpClient,
        headers: Headers,
        url: String,
        ttlMs: Long = TTL_FEED_MS,
    ): String {
        if (ttlMs > 0L) {
            httpCache.get(url)?.let { return it }
        }
        val boundedClient = client.newBuilder()
            .callTimeout(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
        val body = runCatching {
            boundedClient.newCall(GET(url, headers)).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
            }
        }.getOrDefault("")
        if (body.isNotBlank() && ttlMs > 0L) {
            httpCache.put(url, body, ttlMs)
        }
        return body
    }

    fun <T, R> mapParallel(
        items: List<T>,
        timeoutSeconds: Long = 10L,
        block: (T) -> List<R>,
    ): List<R> {
        if (items.isEmpty()) return emptyList()
        if (items.size == 1) {
            return runCatching { block(items.first()) }.getOrDefault(emptyList())
        }
        val futures = items.map { item ->
            executor.submit(Callable { runCatching { block(item) }.getOrDefault(emptyList()) })
        }
        val results = mutableListOf<R>()
        for (future in futures) {
            results += runCatching { future.get(timeoutSeconds, TimeUnit.SECONDS) }
                .getOrDefault(emptyList())
        }
        return results
    }
}
