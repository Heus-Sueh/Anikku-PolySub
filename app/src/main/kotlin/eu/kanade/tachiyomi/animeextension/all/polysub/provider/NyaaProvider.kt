package eu.kanade.tachiyomi.animeextension.all.polysub.provider

import eu.kanade.tachiyomi.animeextension.all.polysub.parser.NyaaItem
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.NyaaRssParser
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.ParsedRelease
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.ReleaseParser
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.TitleMatcher
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderProfile
import eu.kanade.tachiyomi.network.GET
import kotlinx.serialization.json.Json
import okhttp3.Headers
import okhttp3.OkHttpClient

/**
 * Queries Nyaa.si across all active [UploaderProfile]s (Erai-raws, ToonsHub, VARYG, DKB, Judas, Trix, custom).
 */
object NyaaProvider : TorrentProvider {

    override val id = ProviderRegistry.ID_NYAA
    override val displayName = "Nyaa"
    override val enabledByDefault = true

    private const val NYAA_PAGE_SIZE = 75
    private const val MAX_HTML_PAGES = 3

    override fun fetchLatest(
        client: OkHttpClient,
        headers: Headers,
        json: Json,
        config: ProviderConfig,
        page: Int,
    ): List<ParsedRelease> {
        val uploaders = config.effectiveNyaaUploaders()
        if (uploaders.isEmpty()) return emptyList()

        if (page <= 1) {
            return ProviderRuntime.mapParallel(uploaders) { uploader ->
                val xml = ProviderRuntime.fetchCachedText(client, headers, uploader.buildRssUrl(config.nyaaBaseUrl))
                val items = NyaaRssParser.parseRss(xml)
                filterReleases(items, uploader, config.requireMultiSub)
            }
        }
        val primary = uploaders.first()
        val html = ProviderRuntime.fetchCachedText(
            client,
            headers,
            primary.buildHtmlSearchUrl(config.nyaaBaseUrl, page = page),
        )
        val items = NyaaRssParser.parseHtml(html, config.nyaaBaseUrl)
        return filterReleases(items, primary, config.requireMultiSub)
    }

    override fun searchForAnime(
        client: OkHttpClient,
        headers: Headers,
        json: Json,
        config: ProviderConfig,
        anime: AnimeQueryContext,
    ): List<ParsedRelease> {
        val candidateTitles = anime.candidateTitles()
        val uploaders = config.effectiveNyaaUploaders()
        return ProviderRuntime.mapParallel(uploaders) { uploader ->
            val queries = TitleMatcher.buildSearchQueries(
                romajiTitle = anime.romajiTitle,
                englishTitle = anime.englishTitle,
                synonyms = anime.synonyms,
                uploader = uploader,
            )

            val hits = mutableListOf<ParsedRelease>()
            for (query in queries) {
                val items = fetchPaginated(client, headers, config.nyaaBaseUrl, uploader, query)
                val parsed = filterReleases(items, uploader, config.requireMultiSub)
                    .filter { TitleMatcher.matchesAnime(it, candidateTitles) }
                hits += parsed
                if (parsed.isNotEmpty()) break
            }
            hits
        }
    }

    fun filterReleases(
        items: List<NyaaItem>,
        uploader: UploaderProfile,
        requireMultiSub: Boolean,
    ): List<ParsedRelease> {
        return items
            .filter { uploader.matchesReleaseGroup(it.title) }
            .map { ReleaseParser.parse(it, uploader, providerId = id, providerName = displayName) }
            .filter { !requireMultiSub || it.isMultiSub }
    }

    private fun fetchPaginated(
        client: OkHttpClient,
        headers: Headers,
        baseUrl: String,
        uploader: UploaderProfile,
        query: String,
    ): List<NyaaItem> {
        val xml = fetchText(client, headers, uploader.buildRssUrl(baseUrl, query = query))
        val rssItems = NyaaRssParser.parseRss(xml)
        if (rssItems.size < NYAA_PAGE_SIZE) return rssItems

        val collected = rssItems.toMutableList()
        for (page in 2..MAX_HTML_PAGES) {
            val html = fetchText(client, headers, uploader.buildHtmlSearchUrl(baseUrl, query = query, page = page))
            if (html.isBlank()) break
            val pageItems = NyaaRssParser.parseHtml(html, baseUrl)
            if (pageItems.isEmpty()) break
            collected += pageItems
            if (!NyaaRssParser.hasNextHtmlPage(html)) break
        }
        return collected
    }

    private fun fetchText(client: OkHttpClient, headers: Headers, url: String): String =
        ProviderRuntime.fetchCachedText(client, headers, url)
}
