package eu.kanade.tachiyomi.animeextension.all.polysub

import eu.kanade.tachiyomi.animeextension.all.polysub.provider.ProviderRuntime
import eu.kanade.tachiyomi.animeextension.all.polysub.provider.TtlCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PerformanceTest {

    @Test
    fun `TtlCache returns cached values, expires stale ones, and evicts LRU entries`() {
        val cache = TtlCache<String>(maxEntries = 2)
        cache.put("a", "1", ttlMs = 1_000L, nowMs = 100L)
        cache.put("b", "2", ttlMs = 1_000L, nowMs = 100L)
        assertEquals("1", cache.get("a", nowMs = 200L)) // touch "a" so "b" is LRU
        cache.put("c", "3", ttlMs = 1_000L, nowMs = 300L) // evicts "b"

        assertEquals("1", cache.get("a", nowMs = 400L))
        assertNull(cache.get("b", nowMs = 400L))
        assertEquals("3", cache.get("c", nowMs = 400L))
        assertNull(cache.get("a", nowMs = 1_200L)) // expired
    }

    @Test
    fun `ProviderRuntime mapParallel isolates errors and gathers successful items`() {
        val out = ProviderRuntime.mapParallel(listOf("ok1", "boom", "ok2")) { item ->
            if (item == "boom") error("simulated failure")
            listOf(item.uppercase())
        }
        assertEquals(setOf("OK1", "OK2"), out.toSet())
    }
}
