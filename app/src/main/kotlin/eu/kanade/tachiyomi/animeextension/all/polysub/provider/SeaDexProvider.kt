package eu.kanade.tachiyomi.animeextension.all.polysub.provider

import eu.kanade.tachiyomi.animeextension.all.polysub.parser.InfoHashNormalizer
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.NyaaItem
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.ParsedRelease
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.ReleaseParser
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.NyaaLookupMode
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderProfile
import eu.kanade.tachiyomi.network.GET
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Headers
import okhttp3.OkHttpClient
import java.net.URLEncoder
import java.util.Locale

/**
 * SeaDex (`https://releases.moe`) curated anime release index mapped directly by AniList ID (`alID`).
 *
 * Filters out private/redacted trackers (`infoHash == "<redacted>"`) and expands multi-file
 * Blu-ray packs into per-episode [ParsedRelease]s using Anikku-compatible 1-based `fileIndex`.
 */
object SeaDexProvider : TorrentProvider {

    override val id = ProviderRegistry.ID_SEADEX
    override val displayName = "SeaDex"
    override val enabledByDefault = false

    private const val API_URL = "https://releases.moe/api/collections/entries/records"
    private val VIDEO_EXT_REGEX = Regex("""\.(?:mkv|mp4|avi|webm|m4v)$""", RegexOption.IGNORE_CASE)
    private val EXTRA_FILE_REGEX = Regex("""(?i)\b(?:NCOP\d*|NCED\d*|OP\d+|ED\d+|PV\d*|CM\d*|Menu|Trailer|Creditless)\b""")

    override fun fetchLatest(
        client: OkHttpClient,
        headers: Headers,
        json: Json,
        config: ProviderConfig,
        page: Int,
    ): List<ParsedRelease> = emptyList()

    override fun searchForAnime(
        client: OkHttpClient,
        headers: Headers,
        json: Json,
        config: ProviderConfig,
        anime: AnimeQueryContext,
    ): List<ParsedRelease> {
        val aniListId = anime.aniListId ?: return emptyList()
        val filter = URLEncoder.encode("(alID=$aniListId)", "UTF-8")
        val url = "$API_URL?filter=$filter&expand=trs"
        val body = fetchText(client, headers, url)
        return parseResponse(body, json, anime.romajiTitle ?: anime.englishTitle ?: "Anime")
    }

    internal fun parseResponse(
        body: String,
        json: Json,
        fallbackSeriesTitle: String,
    ): List<ParsedRelease> {
        if (body.isBlank()) return emptyList()
        val response = runCatching {
            json.decodeFromString<SeaDexResponse>(body)
        }.getOrNull() ?: return emptyList()

        val releases = mutableListOf<ParsedRelease>()
        for (entry in response.items) {
            val torrents = entry.expand?.trs ?: continue
            for (tr in torrents) {
                val canonicalHash = InfoHashNormalizer.normalize(tr.infoHash)
                if (canonicalHash.isEmpty()) continue // Drops `<redacted>` private tracker records

                val group = tr.releaseGroup.ifBlank { "SeaDex" }
                val profile = UploaderProfile(
                    id = "seadex-${group.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-")}",
                    displayName = group,
                    enabledByDefault = true,
                    lookupMode = NyaaLookupMode.BY_TAG_QUERY,
                )

                val videoFiles = tr.files.mapIndexedNotNull { idx, file ->
                    val baseName = file.name.substringAfterLast('/')
                    if (!VIDEO_EXT_REGEX.containsMatchIn(baseName)) return@mapIndexedNotNull null
                    if (EXTRA_FILE_REGEX.containsMatchIn(baseName)) return@mapIndexedNotNull null
                    (idx + 1) to file
                }

                if (videoFiles.isEmpty()) continue

                for ((oneBasedIndex, file) in videoFiles) {
                    val baseName = file.name.substringAfterLast('/')
                    val item = NyaaItem(
                        title = baseName,
                        torrentUrl = "",
                        viewUrl = tr.url,
                        pubDateEpochMs = 0L,
                        seeders = 0,
                        leechers = 0,
                        downloads = 0,
                        infoHash = canonicalHash,
                        size = NekoBtProvider.formatBytes(file.length),
                        magnetUrl = null,
                        trusted = tr.isBest,
                    )
                    val parsed = ReleaseParser.parse(item, profile, providerId = id, providerName = displayName)
                    releases += parsed.copy(
                        seriesTitle = parsed.seriesTitle.ifBlank { fallbackSeriesTitle },
                        isBatch = false,
                        // SeaDex is curated manually (often BD/Dual-Audio); mark eligible when SeaDex is explicitly enabled
                        isMultiSub = true,
                        fileIndex = if (tr.files.size > 1) oneBasedIndex else null,
                        isSeaDexBest = tr.isBest,
                        isDualAudio = tr.dualAudio,
                    )
                }
            }
        }
        return releases
    }

    private fun fetchText(client: OkHttpClient, headers: Headers, url: String): String {
        return runCatching {
            client.newCall(GET(url, headers)).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
            }
        }.getOrDefault("")
    }

    @Serializable
    private data class SeaDexResponse(
        val items: List<SeaDexEntry> = emptyList(),
    )

    @Serializable
    private data class SeaDexEntry(
        val alID: Int = 0,
        val expand: SeaDexExpand? = null,
    )

    @Serializable
    private data class SeaDexExpand(
        val trs: List<SeaDexTorrent> = emptyList(),
    )

    @Serializable
    private data class SeaDexTorrent(
        val infoHash: String = "",
        val releaseGroup: String = "",
        val dualAudio: Boolean = false,
        val isBest: Boolean = false,
        val tracker: String = "",
        val url: String = "",
        val files: List<SeaDexFile> = emptyList(),
    )

    @Serializable
    private data class SeaDexFile(
        val name: String = "",
        val length: Long = 0L,
    )
}
