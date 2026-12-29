package eu.kanade.tachiyomi.animeextension.all.polysub.provider

import eu.kanade.tachiyomi.animeextension.all.polysub.parser.InfoHashNormalizer
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.NyaaItem
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.ParsedRelease
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.ReleaseParser
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.TitleMatcher
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.NyaaLookupMode
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderProfile
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderRegistry
import eu.kanade.tachiyomi.network.GET
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Headers
import okhttp3.OkHttpClient
import java.net.URLEncoder
import java.util.Locale

/**
 * nekoBT (`https://nekobt.to`) open JSON API provider with structured subtitle/audio language
 * metadata (`sub_lang`, `fsub_lang`, `audio_lang`), MTL exclusion, and hardsub exclusion.
 */
object NekoBtProvider : TorrentProvider {

    override val id = ProviderRegistry.ID_NEKOBT
    override val displayName = "nekoBT"
    override val enabledByDefault = true

    private const val API_BASE = "https://nekobt.to/api/v1/torrents/search"
    private const val DEFAULT_LIMIT = 80

    override fun fetchLatest(
        client: OkHttpClient,
        headers: Headers,
        json: Json,
        config: ProviderConfig,
        page: Int,
    ): List<ParsedRelease> {
        if (page > 1) return emptyList()
        val url = "$API_BASE?limit=$DEFAULT_LIMIT"
        val body = fetchText(client, headers, url)
        return parseResponse(body, json, config)
    }

    override fun searchForAnime(
        client: OkHttpClient,
        headers: Headers,
        json: Json,
        config: ProviderConfig,
        anime: AnimeQueryContext,
    ): List<ParsedRelease> {
        val candidateTitles = anime.candidateTitles()
        val queries = buildQueries(anime)
        val matched = mutableListOf<ParsedRelease>()

        for (query in queries) {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val body = fetchText(client, headers, "$API_BASE?query=$encoded&limit=$DEFAULT_LIMIT")
            val parsed = parseResponse(body, json, config)
                .filter { TitleMatcher.matchesAnime(it, candidateTitles) }
            matched += parsed
            if (parsed.isNotEmpty()) break
        }
        return matched
    }

    internal fun parseResponse(
        body: String,
        json: Json,
        config: ProviderConfig,
    ): List<ParsedRelease> {
        if (body.isBlank()) return emptyList()
        val response = runCatching {
            json.decodeFromString<NekoBtSearchResponse>(body)
        }.getOrNull() ?: return emptyList()

        if (response.error) return emptyList()
        val results = response.data?.results ?: return emptyList()

        return results.mapNotNull { entry ->
            toParsedRelease(entry, config)
        }
    }

    private fun toParsedRelease(entry: NekoBtTorrent, config: ProviderConfig): ParsedRelease? {
        if (entry.deleted != null || entry.hidden) return null
        if (config.nekoBtExcludeMtl && entry.mtl) return null
        if (config.nekoBtExcludeHardsub && entry.hardsub) return null

        val canonicalHash = InfoHashNormalizer.normalize(entry.infohash)
            .ifEmpty { InfoHashNormalizer.extractFromMagnet(entry.magnet) }
        if (canonicalHash.isEmpty()) return null

        val subLangs = parseLangList(entry.subLang) + parseLangList(entry.fsubLang)
        val distinctSubs = subLangs.distinct()
        val audioLangs = parseLangList(entry.audioLang).distinct()

        val uploaderName = entry.groups.firstOrNull { it.displayName.isNotBlank() }?.displayName
            ?: entry.uploader?.displayName?.takeIf { it.isNotBlank() }
            ?: "nekoBT"

        val matchedProfile = UploaderRegistry.builtInProfiles.firstOrNull {
            it.displayName.equals(uploaderName, ignoreCase = true) ||
                it.matchesReleaseGroup(entry.title)
        } ?: UploaderProfile(
            id = "nekobt-${uploaderName.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-")}",
            displayName = uploaderName,
            enabledByDefault = true,
            lookupMode = NyaaLookupMode.BY_TAG_QUERY,
        )

        val item = NyaaItem(
            title = entry.title,
            torrentUrl = "",
            viewUrl = "https://nekobt.to/torrents/${entry.id}",
            pubDateEpochMs = entry.uploadedAt ?: 0L,
            seeders = entry.seeders?.toIntOrNull() ?: 0,
            leechers = entry.leechers?.toIntOrNull() ?: 0,
            downloads = entry.completed?.toIntOrNull() ?: 0,
            infoHash = canonicalHash,
            size = formatBytes(entry.filesize?.toLongOrNull()),
            magnetUrl = entry.magnet?.takeIf { it.startsWith("magnet:") },
            trusted = true,
        )

        val base = ReleaseParser.parse(item, matchedProfile, providerId = id, providerName = displayName)
        val isMultiSub = base.isMultiSub || distinctSubs.size >= 2

        if (!passesLanguageFilter(distinctSubs, isMultiSub, config)) {
            return null
        }

        return base.copy(
            isBatch = base.isBatch || entry.batch,
            isMultiSub = isMultiSub,
            subLanguages = distinctSubs,
            audioLanguages = audioLangs,
            isDualAudio = audioLangs.size >= 2,
        )
    }

    internal fun passesLanguageFilter(
        subLangs: List<String>,
        isMultiSub: Boolean,
        config: ProviderConfig,
    ): Boolean {
        val filter = config.nekoBtSubLangFilter.lowercase(Locale.ROOT)
        return when (filter) {
            ProviderConfig.SUB_LANG_ANY -> !config.requireMultiSub || isMultiSub
            ProviderConfig.SUB_LANG_MULTISUB -> isMultiSub || subLangs.size >= 2
            ProviderConfig.SUB_LANG_PT_BR -> subLangs.any { it == "pt-br" || it == "pt" || it == "ptbr" } ||
                (subLangs.isEmpty() && isMultiSub)
            ProviderConfig.SUB_LANG_EN -> subLangs.any { it == "en" || it.startsWith("en-") } ||
                (subLangs.isEmpty() && isMultiSub)
            ProviderConfig.SUB_LANG_ES -> subLangs.any { it == "es" || it.startsWith("es-") } ||
                (subLangs.isEmpty() && isMultiSub)
            else -> subLangs.any { it.equals(filter, ignoreCase = true) } || (subLangs.isEmpty() && isMultiSub)
        }
    }

    private fun buildQueries(anime: AnimeQueryContext): List<String> {
        val raw = listOfNotNull(anime.romajiTitle, anime.englishTitle) + anime.synonyms.take(1)
        val queries = linkedSetOf<String>()
        for (title in raw) {
            val cleaned = title.replace(Regex("""[:"'!?/\\()\[\]{},.*]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (cleaned.isNotBlank()) queries += cleaned
        }
        return queries.take(2)
    }

    private fun parseLangList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(',')
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
    }

    internal fun formatBytes(bytes: Long?): String {
        if (bytes == null || bytes <= 0L) return ""
        val mib = bytes / (1024.0 * 1024.0)
        return if (mib >= 1024.0) {
            String.format(Locale.US, "%.2f GiB", mib / 1024.0)
        } else {
            String.format(Locale.US, "%.1f MiB", mib)
        }
    }

    private fun fetchText(client: OkHttpClient, headers: Headers, url: String): String {
        return runCatching {
            client.newCall(GET(url, headers)).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
            }
        }.getOrDefault("")
    }

    @Serializable
    private data class NekoBtSearchResponse(
        val error: Boolean = false,
        val data: NekoBtSearchData? = null,
    )

    @Serializable
    private data class NekoBtSearchData(
        val results: List<NekoBtTorrent> = emptyList(),
    )

    @Serializable
    private data class NekoBtTorrent(
        val id: String = "",
        @SerialName("uploaded_at") val uploadedAt: Long? = null,
        val title: String = "",
        val infohash: String? = null,
        val magnet: String? = null,
        val filesize: String? = null,
        val hardsub: Boolean = false,
        val mtl: Boolean = false,
        val batch: Boolean = false,
        val deleted: String? = null,
        val hidden: Boolean = false,
        @SerialName("audio_lang") val audioLang: String? = null,
        @SerialName("sub_lang") val subLang: String? = null,
        @SerialName("fsub_lang") val fsubLang: String? = null,
        val seeders: String? = null,
        val leechers: String? = null,
        val completed: String? = null,
        val uploader: NekoBtUser? = null,
        val groups: List<NekoBtGroup> = emptyList(),
    )

    @Serializable
    private data class NekoBtUser(
        @SerialName("display_name") val displayName: String = "",
    )

    @Serializable
    private data class NekoBtGroup(
        @SerialName("display_name") val displayName: String = "",
    )
}
