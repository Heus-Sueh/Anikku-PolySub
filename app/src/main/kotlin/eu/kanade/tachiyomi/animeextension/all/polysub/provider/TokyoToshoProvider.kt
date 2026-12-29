package eu.kanade.tachiyomi.animeextension.all.polysub.provider

import eu.kanade.tachiyomi.animeextension.all.polysub.parser.InfoHashNormalizer
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.NyaaItem
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.NyaaRssParser
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.ParsedRelease
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.ReleaseParser
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.TitleMatcher
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.NyaaLookupMode
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderProfile
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderRegistry
import eu.kanade.tachiyomi.network.GET
import kotlinx.serialization.json.Json
import okhttp3.Headers
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URLEncoder

/**
 * TokyoTosho (`https://www.tokyotosho.info/rss.php`) open RSS provider.
 * Serves as an independent mirror/fallback for MultiSub releases (normalizing Base32 btih to hex
 * so duplicates with Nyaa/nekoBT collapse cleanly).
 */
object TokyoToshoProvider : TorrentProvider {

    override val id = ProviderRegistry.ID_TOKYOTOSHO
    override val displayName = "TokyoTosho"
    override val enabledByDefault = false

    private const val RSS_BASE = "https://www.tokyotosho.info/rss.php"
    private val MAGNET_HREF_REGEX = Regex("""href="(magnet:\?[^"]+)"""", RegexOption.IGNORE_CASE)
    private val SIZE_REGEX = Regex("""Size:\s*([0-9.]+\s*[KMGTP]i?B)""", RegexOption.IGNORE_CASE)
    private val GROUP_TAG_REGEX = Regex("""^\s*\[([^\]]+)]""")

    override fun fetchLatest(
        client: OkHttpClient,
        headers: Headers,
        json: Json,
        config: ProviderConfig,
        page: Int,
    ): List<ParsedRelease> {
        if (page > 1) return emptyList()
        val url = "$RSS_BASE?filter=1&terms=MultiSub&entries=60"
        val xml = fetchText(client, headers, url)
        return parseRss(xml, config)
    }

    override fun searchForAnime(
        client: OkHttpClient,
        headers: Headers,
        json: Json,
        config: ProviderConfig,
        anime: AnimeQueryContext,
    ): List<ParsedRelease> {
        val candidateTitles = anime.candidateTitles()
        val primaryTitle = anime.romajiTitle ?: anime.englishTitle ?: return emptyList()
        val cleanQuery = primaryTitle.replace(Regex("""[:"'!?/\\()\[\]{},.*]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (cleanQuery.isBlank()) return emptyList()

        val terms = if (config.requireMultiSub) "$cleanQuery MultiSub" else cleanQuery
        val url = "$RSS_BASE?filter=1&terms=${URLEncoder.encode(terms, "UTF-8")}&entries=75"
        val xml = fetchText(client, headers, url)
        return parseRss(xml, config)
            .filter { TitleMatcher.matchesAnime(it, candidateTitles) }
    }

    internal fun parseRss(xml: String, config: ProviderConfig): List<ParsedRelease> {
        if (xml.isBlank()) return emptyList()
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())

        return doc.select("item").mapNotNull { item ->
            val title = item.selectFirst("title")?.text()?.trim().orEmpty()
            if (title.isEmpty()) return@mapNotNull null

            val torrentUrl = item.selectFirst("link")?.text()?.trim().orEmpty()
            val viewUrl = item.selectFirst("guid")?.text()?.trim().orEmpty()
            val pubDateRaw = item.selectFirst("pubDate")?.text()?.trim().orEmpty()
            val description = item.selectFirst("description")?.text().orEmpty()

            val magnetUrl = MAGNET_HREF_REGEX.find(description)?.groupValues?.get(1)
                ?.replace("&amp;", "&")
            val canonicalHash = InfoHashNormalizer.extractFromMagnet(magnetUrl)
            if (canonicalHash.isEmpty() && torrentUrl.isEmpty()) return@mapNotNull null

            val size = SIZE_REGEX.find(description)?.groupValues?.get(1).orEmpty()

            val groupName = GROUP_TAG_REGEX.find(title)?.groupValues?.get(1)?.trim()
            val profile = UploaderRegistry.builtInProfiles.firstOrNull { it.matchesReleaseGroup(title) }
                ?: UploaderProfile(
                    id = "tt-${groupName?.lowercase()?.replace(Regex("[^a-z0-9]+"), "-") ?: "generic"}",
                    displayName = groupName ?: "TokyoTosho",
                    enabledByDefault = true,
                    lookupMode = NyaaLookupMode.BY_TAG_QUERY,
                )

            val nyaaItem = NyaaItem(
                title = title,
                torrentUrl = torrentUrl,
                viewUrl = viewUrl,
                pubDateEpochMs = NyaaRssParser.parseRssDate(pubDateRaw),
                seeders = 0,
                leechers = 0,
                downloads = 0,
                infoHash = canonicalHash,
                size = size,
                magnetUrl = magnetUrl,
                trusted = false,
            )

            val parsed = ReleaseParser.parse(nyaaItem, profile, providerId = id, providerName = displayName)
            if (config.excludeEraiRaws && UploaderRegistry.isEraiRaws(parsed.uploaderId, parsed.uploaderName, parsed.rawTitle)) {
                return@mapNotNull null
            }
            if (config.requireMultiSub && !parsed.isMultiSub) return@mapNotNull null
            parsed
        }
    }

    private fun fetchText(client: OkHttpClient, headers: Headers, url: String): String =
        ProviderRuntime.fetchCachedText(client, headers, url)
}
