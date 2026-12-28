package eu.kanade.tachiyomi.animeextension.all.polysub

import android.app.Application
import android.content.SharedPreferences
import android.util.Base64
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.animeextension.all.polysub.anilist.AniListClient
import eu.kanade.tachiyomi.animeextension.all.polysub.anilist.AniListMedia
import eu.kanade.tachiyomi.animeextension.all.polysub.anilist.AniListPageResponse
import eu.kanade.tachiyomi.animeextension.all.polysub.anilist.AniListSingleResponse
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.EpisodePayload
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.MagnetBuilder
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.NyaaItem
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.NyaaRssParser
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.ParsedRelease
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.ReleaseParser
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.TitleMatcher
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.TorrentOption
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderProfile
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderRegistry
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.network.GET
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Request
import okhttp3.Response
import rx.Observable
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Anikku / Aniyomi torrent extension for Erai-raws MultiSub releases, architected with a
 * pluggable [UploaderRegistry] to support additional Nyaa MultiSub uploaders out of the box
 * or via custom user settings.
 */
class PolySubSource : ConfigurableAnimeSource, AnimeHttpSource() {

    override val name = "PolySub"

    override val baseUrl: String
        get() = PolySubPreferences.nyaaBaseUrl(preferences)

    override val lang = "all"

    override val supportsLatest = true

    private val preferences: SharedPreferences by lazy {
        Injekt.get<Application>().getSharedPreferences("source_$id", 0x0000)
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = false
    }

    // ============================== Popular (AniList Trending) ==============================

    override fun popularAnimeRequest(page: Int): Request =
        AniListClient.buildPopularRequest(page)

    override fun popularAnimeParse(response: Response): AnimesPage =
        parseAniListPage(response)

    // ============================== Latest (Live Nyaa MultiSub Feed) ==============================

    override fun latestUpdatesRequest(page: Int): Request {
        val primary = PolySubPreferences.activeUploaders(preferences).first()
        val url = if (page <= 1) {
            primary.buildRssUrl(baseUrl)
        } else {
            primary.buildHtmlSearchUrl(baseUrl, page = page)
        }
        return GET(url, headers)
    }

    override fun latestUpdatesParse(response: Response): AnimesPage {
        val uploaders = PolySubPreferences.activeUploaders(preferences)
        val primary = uploaders.first()
        val body = response.body?.string().orEmpty()
        val isRss = response.request.url.toString().contains("page=rss")

        val rawItems = if (isRss) {
            NyaaRssParser.parseRss(body)
        } else {
            NyaaRssParser.parseHtml(body, baseUrl)
        }
        val hasNextPage = if (isRss) {
            rawItems.size >= NYAA_PAGE_SIZE
        } else {
            NyaaRssParser.hasNextHtmlPage(body)
        }

        val allReleases = mutableListOf<ParsedRelease>()
        allReleases += filterReleases(rawItems, primary)

        // When on page 1 and multiple uploaders are enabled, also merge their latest RSS items
        if (isRss && uploaders.size > 1) {
            for (extra in uploaders.drop(1)) {
                val extraItems = fetchNyaaRssSafe(extra.buildRssUrl(baseUrl))
                allReleases += filterReleases(extraItems, extra)
            }
        }

        allReleases.sortByDescending { it.nyaaItem.pubDateEpochMs }

        return buildAnimesPageFromReleases(allReleases, hasNextPage = hasNextPage)
    }

    // ============================== Search (AniList or Nyaa Direct) ==============================

    override fun searchAnimeRequest(page: Int, query: String, filters: AnimeFilterList): Request {
        val searchMode = filters.filterIsInstance<PolySubFilters.SearchModeFilter>().firstOrNull()
        val uploaderFilter = filters.filterIsInstance<PolySubFilters.UploaderFilter>().firstOrNull()

        if (searchMode?.isNyaaDirect == true) {
            val active = PolySubPreferences.activeUploaders(preferences)
            val chosen = uploaderFilter?.selectedUploaderId()
                ?.let { id -> active.firstOrNull { it.id == id } }
                ?: active.first()
            val url = chosen.buildHtmlSearchUrl(baseUrl, query = query, page = page)
            return GET(url, headers)
        }

        val sort = filters.filterIsInstance<PolySubFilters.SortFilter>().firstOrNull()?.selectedValue()
        val season = filters.filterIsInstance<PolySubFilters.SeasonFilter>().firstOrNull()?.selectedValue()
        val year = filters.filterIsInstance<PolySubFilters.YearFilter>().firstOrNull()?.state?.trim()?.toIntOrNull()
        val format = filters.filterIsInstance<PolySubFilters.FormatFilter>().firstOrNull()?.selectedValue()
        val status = filters.filterIsInstance<PolySubFilters.StatusFilter>().firstOrNull()?.selectedValue()

        return AniListClient.buildSearchRequest(
            page = page,
            query = query,
            sort = sort,
            season = season,
            seasonYear = year,
            format = format,
            status = status,
        )
    }

    override fun searchAnimeParse(response: Response): AnimesPage {
        val requestUrl = response.request.url.toString()
        if (requestUrl.startsWith(AniListClient.GRAPHQL_URL)) {
            return parseAniListPage(response)
        }

        val body = response.body?.string().orEmpty()
        val items = NyaaRssParser.parseHtml(body, baseUrl)
        val hasNext = NyaaRssParser.hasNextHtmlPage(body)

        val uploaders = PolySubPreferences.activeUploaders(preferences)
        val matchedUploader = uploaders.firstOrNull { uploader ->
            val user = uploader.nyaaUser
            val prefix = uploader.queryPrefix
            (user != null && requestUrl.contains("u=$user", ignoreCase = true)) ||
                (prefix != null && requestUrl.contains(prefix, ignoreCase = true))
        } ?: uploaders.first()

        val releases = filterReleases(items, matchedUploader)
        return buildAnimesPageFromReleases(releases, hasNextPage = hasNext)
    }

    // ============================== Anime Details ==============================

    override fun fetchAnimeDetails(anime: SAnime): Observable<SAnime> {
        return Observable.fromCallable {
            val ref = decodeAnimeRef(anime.url)
            if (ref.aniListId != null) {
                val request = AniListClient.buildDetailsRequest(ref.aniListId)
                client.newCall(request).execute().use { response ->
                    val parsed = json.decodeFromString<AniListSingleResponse>(response.body?.string().orEmpty())
                    val media = parsed.data?.media
                    if (media != null) {
                        media.toSAnime(PolySubPreferences.titleLang(preferences))
                    } else {
                        anime
                    }
                }
            } else {
                SAnime.create().apply {
                    url = anime.url
                    title = anime.title
                    thumbnail_url = anime.thumbnail_url
                    description = anime.description ?: "Série encontrada diretamente no Nyaa (${ref.romaji ?: anime.title})."
                    status = SAnime.UNKNOWN
                    initialized = true
                }
            }
        }
    }

    override fun animeDetailsRequest(anime: SAnime): Request {
        val ref = decodeAnimeRef(anime.url)
        return if (ref.aniListId != null) {
            AniListClient.buildDetailsRequest(ref.aniListId)
        } else {
            val primary = PolySubPreferences.activeUploaders(preferences).first()
            GET(primary.buildRssUrl(baseUrl, query = ref.romaji ?: anime.title), headers)
        }
    }

    override fun animeDetailsParse(response: Response): SAnime {
        val body = response.body?.string().orEmpty()
        if (response.request.url.toString().startsWith(AniListClient.GRAPHQL_URL)) {
            val parsed = json.decodeFromString<AniListSingleResponse>(body)
            val media = parsed.data?.media
            if (media != null) {
                return media.toSAnime(PolySubPreferences.titleLang(preferences))
            }
        }
        return SAnime.create().apply { status = SAnime.UNKNOWN }
    }

    // ============================== Episode List (Multi-Uploader Nyaa Aggregation) ==============================

    override fun fetchEpisodeList(anime: SAnime): Observable<List<SEpisode>> {
        return Observable.fromCallable {
            loadEpisodesForAnime(anime)
        }
    }

    override fun episodeListRequest(anime: SAnime): Request {
        val ref = decodeAnimeRef(anime.url)
        val primary = PolySubPreferences.activeUploaders(preferences).first()
        val query = ref.romaji ?: ref.english ?: anime.title
        return GET(primary.buildRssUrl(baseUrl, query = query), headers)
    }

    override fun episodeListParse(response: Response): List<SEpisode> {
        val primary = PolySubPreferences.activeUploaders(preferences).first()
        val items = NyaaRssParser.parseRss(response.body?.string().orEmpty())
        val releases = filterReleases(items, primary)
        return groupReleasesToEpisodes(releases)
    }

    private fun loadEpisodesForAnime(anime: SAnime): List<SEpisode> {
        val ref = decodeAnimeRef(anime.url)
        val uploaders = PolySubPreferences.activeUploaders(preferences)
        val candidateTitles = buildList {
            ref.romaji?.takeIf { it.isNotBlank() }?.let(::add)
            ref.english?.takeIf { it.isNotBlank() }?.let(::add)
            ref.synonyms.filter { it.isNotBlank() }.forEach(::add)
            if (isEmpty() && anime.title.isNotBlank()) add(anime.title)
        }.distinct()

        val allMatched = mutableListOf<ParsedRelease>()
        val seenHashPerUploader = mutableSetOf<String>()

        for (uploader in uploaders) {
            val queries = TitleMatcher.buildSearchQueries(
                romajiTitle = ref.romaji ?: anime.title,
                englishTitle = ref.english,
                synonyms = ref.synonyms,
                uploader = uploader,
            )

            var foundForUploader = 0
            for (query in queries) {
                val items = fetchNyaaItemsWithPagination(uploader, query)
                val parsed = filterReleases(items, uploader)
                    .filter { TitleMatcher.matchesAnime(it, candidateTitles) }

                for (release in parsed) {
                    val dedupKey = "${uploader.id}:${release.nyaaItem.infoHash.ifEmpty { release.rawTitle }}"
                    if (seenHashPerUploader.add(dedupKey)) {
                        allMatched += release
                        foundForUploader++
                    }
                }

                // Stop fallback queries once the primary query already found matching releases
                if (foundForUploader > 0) break
            }
        }

        return groupReleasesToEpisodes(allMatched)
    }

    internal fun groupReleasesToEpisodes(releases: List<ParsedRelease>): List<SEpisode> {
        if (releases.isEmpty()) return emptyList()

        val showBatches = PolySubPreferences.showBatches(preferences)
        val filtered = if (showBatches) releases else releases.filterNot { it.isBatch }

        val grouped = filtered.groupBy { it.episodeGroupKey() }

        return grouped.entries.map { (_, group) ->
            val primary = group.first()
            val sortedOptions = group
                .distinctBy { it.nyaaItem.infoHash.ifEmpty { it.rawTitle } }
                .map { it.toTorrentOption() }

            val episodeNum = when {
                primary.isBatch -> primary.episodeNumber ?: -1f
                primary.episodeNumber != null -> primary.episodeNumber
                else -> -1f
            }

            val episodeName = when {
                primary.isBatch && primary.episodeNumber != null && primary.episodeEnd != null -> {
                    val start = ParsedRelease.formatEpisodeNumber(primary.episodeNumber)
                    val end = ParsedRelease.formatEpisodeNumber(primary.episodeEnd)
                    "[BATCH] Episodes $start ~ $end"
                }
                primary.isBatch -> "[BATCH] ${primary.seriesTitle}"
                !primary.specialLabel.isNullOrBlank() -> primary.specialLabel
                primary.episodeNumber != null -> "Episode ${ParsedRelease.formatEpisodeNumber(primary.episodeNumber)}"
                else -> primary.rawTitle
            }

            val uploaderNames = sortedOptions.map { it.uploaderName }.distinct().joinToString(", ")
            val qualitySummary = sortedOptions
                .mapNotNull { opt ->
                    val res = opt.resolution?.let { "${it}p" } ?: return@mapNotNull null
                    if (opt.codec != null) "$res ${opt.codec}" else res
                }
                .distinct()
                .take(3)
                .joinToString("/")

            val payload = EpisodePayload(options = sortedOptions)
            val encodedPayload = encodeBase64Url(json.encodeToString(payload))

            SEpisode.create().apply {
                url = "$EPISODE_URL_PREFIX$encodedPayload"
                name = episodeName
                episode_number = episodeNum
                date_upload = group.maxOfOrNull { it.nyaaItem.pubDateEpochMs } ?: 0L
                scanlator = listOf(uploaderNames, qualitySummary)
                    .filter { it.isNotBlank() }
                    .joinToString(" • ")
            }
        }.sortedWith(
            compareBy<SEpisode> { it.name.startsWith("[BATCH]") }
                .thenByDescending { it.episode_number }
                .thenByDescending { it.date_upload },
        )
    }

    // ============================== Video List ==============================

    override fun fetchVideoList(episode: SEpisode): Observable<List<Video>> {
        return Observable.fromCallable {
            buildVideoList(episode.url)
        }
    }

    override fun videoListParse(response: Response): List<Video> =
        throw UnsupportedOperationException("Videos are resolved directly from episode payload")

    private fun buildVideoList(episodeUrl: String): List<Video> {
        val encoded = episodeUrl.removePrefix(EPISODE_URL_PREFIX)
        val payload = runCatching {
            json.decodeFromString<EpisodePayload>(decodeBase64Url(encoded))
        }.getOrNull() ?: return emptyList()

        val preferTorrentFile = PolySubPreferences.preferTorrentFile(preferences)
        val preferredQuality = PolySubPreferences.preferredQuality(preferences)
        val preferredCodec = PolySubPreferences.preferredCodec(preferences)
        val uploaderOrder = PolySubPreferences.activeUploaders(preferences)
            .mapIndexed { idx, profile -> profile.id to idx }
            .toMap()

        return payload.options
            .sortedWith(
                compareByDescending<TorrentOption> { it.resolution == preferredQuality }
                    .thenByDescending {
                        preferredCodec != "ANY" && it.codec.equals(preferredCodec, ignoreCase = true)
                    }
                    .thenBy { uploaderOrder[it.uploaderId] ?: Int.MAX_VALUE }
                    .thenByDescending { it.resolution ?: 0 }
                    .thenByDescending { it.isRepackOrV2 }
                    .thenByDescending { it.seeders },
            )
            .map { option ->
                val videoUrl = MagnetBuilder.resolveVideoUrl(option, preferTorrentFile)
                val label = MagnetBuilder.formatVideoLabel(option)
                Video(videoUrl, label, videoUrl)
            }
    }

    override fun List<Video>.sort(): List<Video> = this

    // ============================== Filters & Preferences ==============================

    override fun getFilterList(): AnimeFilterList =
        PolySubFilters.buildFilterList(PolySubPreferences.activeUploaders(preferences))

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        val builtInNames = UploaderRegistry.builtInProfiles.map { it.displayName }.toTypedArray()
        val builtInIds = UploaderRegistry.builtInProfiles.map { it.id }.toTypedArray()

        MultiSelectListPreference(screen.context).apply {
            key = PolySubPreferences.KEY_UPLOADERS
            title = "Uploaders MultiSub ativos"
            summary = "Selecione quais uploaders MultiSub consultar no Nyaa (Erai-raws ativo por padrão)"
            entries = builtInNames
            entryValues = builtInIds
            setDefaultValue(UploaderRegistry.defaultEnabledIds)
            setOnPreferenceChangeListener { _, newValue ->
                @Suppress("UNCHECKED_CAST")
                val selected = (newValue as? Set<String>) ?: UploaderRegistry.defaultEnabledIds
                preferences.edit().putStringSet(key, selected).commit()
            }
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = PolySubPreferences.KEY_CUSTOM_UPLOADERS
            title = "Uploaders customizados (Nyaa)"
            dialogMessage = "Adicione outros uploaders MultiSub (um por linha ou separados por vírgula).\n\n" +
                "Exemplos:\n" +
                "• user:NomeDoUsuarioNyaa\n" +
                "• tag:[NomeDoGrupo]\n" +
                "• MeuGrupo=tag:[MeuGrupo]"
            summary = "Ex.: user:OutroUploader, tag:[GrupoMultiSub]"
            setDefaultValue("")
            setOnPreferenceChangeListener { _, newValue ->
                val text = (newValue as? String).orEmpty().trim()
                preferences.edit().putString(key, text).commit()
            }
        }.also(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = PolySubPreferences.KEY_REQUIRE_MULTISUB
            title = "Exigir tag MultiSub"
            summary = "Filtra apenas lançamentos marcados com [MultiSub], [Multiple Subtitle] ou Multi-Subs"
            setDefaultValue(true)
            setOnPreferenceChangeListener { _, newValue ->
                preferences.edit().putBoolean(key, newValue as Boolean).commit()
            }
        }.also(screen::addPreference)

        ListPreference(screen.context).apply {
            key = PolySubPreferences.KEY_PREFERRED_QUALITY
            title = "Resolução preferida"
            entries = arrayOf("1080p", "720p", "480p", "2160p (4K)")
            entryValues = arrayOf("1080", "720", "480", "2160")
            setDefaultValue(PolySubPreferences.DEFAULT_QUALITY)
            summary = "%s"
            setOnPreferenceChangeListener { _, newValue ->
                preferences.edit().putString(key, newValue as String).commit()
            }
        }.also(screen::addPreference)

        ListPreference(screen.context).apply {
            key = PolySubPreferences.KEY_PREFERRED_CODEC
            title = "Codec preferido"
            entries = arrayOf("HEVC (x265)", "AVC (H.264)", "AV1", "Qualquer")
            entryValues = arrayOf("HEVC", "AVC", "AV1", "ANY")
            setDefaultValue(PolySubPreferences.DEFAULT_CODEC)
            summary = "%s"
            setOnPreferenceChangeListener { _, newValue ->
                preferences.edit().putString(key, newValue as String).commit()
            }
        }.also(screen::addPreference)

        ListPreference(screen.context).apply {
            key = PolySubPreferences.KEY_LINK_TYPE
            title = "Tipo de link torrent"
            entries = arrayOf("Magnet (com trackers)", "Arquivo .torrent (Nyaa)")
            entryValues = arrayOf("magnet", "torrent")
            setDefaultValue(PolySubPreferences.DEFAULT_LINK_TYPE)
            summary = "%s"
            setOnPreferenceChangeListener { _, newValue ->
                preferences.edit().putString(key, newValue as String).commit()
            }
        }.also(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = PolySubPreferences.KEY_SHOW_BATCHES
            title = "Mostrar packs [BATCH]"
            summary = "Inclui torrents de temporada completa na lista de episódios"
            setDefaultValue(false)
            setOnPreferenceChangeListener { _, newValue ->
                preferences.edit().putBoolean(key, newValue as Boolean).commit()
            }
        }.also(screen::addPreference)

        ListPreference(screen.context).apply {
            key = PolySubPreferences.KEY_TITLE_LANG
            title = "Idioma dos títulos (AniList)"
            entries = arrayOf("Romaji", "English", "Native")
            entryValues = arrayOf("romaji", "english", "native")
            setDefaultValue(PolySubPreferences.DEFAULT_TITLE_LANG)
            summary = "%s"
            setOnPreferenceChangeListener { _, newValue ->
                preferences.edit().putString(key, newValue as String).commit()
            }
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = PolySubPreferences.KEY_NYAA_BASE_URL
            title = "URL base do Nyaa"
            summary = "Padrão: https://nyaa.si (altere apenas se usar mirror/proxy)"
            setDefaultValue(PolySubPreferences.DEFAULT_NYAA_BASE_URL)
            setOnPreferenceChangeListener { _, newValue ->
                val value = (newValue as? String)?.trim()?.trimEnd('/').orEmpty()
                    .ifBlank { PolySubPreferences.DEFAULT_NYAA_BASE_URL }
                preferences.edit().putString(key, value).commit()
            }
        }.also(screen::addPreference)
    }

    // ============================== Internal Helpers ==============================

    private fun parseAniListPage(response: Response): AnimesPage {
        val body = response.body?.string().orEmpty()
        val parsed = json.decodeFromString<AniListPageResponse>(body)
        val page = parsed.data?.page ?: return AnimesPage(emptyList(), false)
        val titleLang = PolySubPreferences.titleLang(preferences)
        val animes = page.media.map { it.toSAnime(titleLang) }
        val hasNext = page.pageInfo?.hasNextPage ?: false
        return AnimesPage(animes, hasNext)
    }

    private fun buildAnimesPageFromReleases(
        releases: List<ParsedRelease>,
        hasNextPage: Boolean,
    ): AnimesPage {
        val uniqueSeries = linkedMapOf<String, ParsedRelease>()
        for (release in releases) {
            val key = TitleMatcher.normalize(release.seriesTitle)
            if (key.isNotEmpty() && key !in uniqueSeries) {
                uniqueSeries[key] = release
            }
        }

        val seriesTitles = uniqueSeries.values.map { it.seriesTitle }
        val aniListMatches = AniListClient.lookupBatchByTitles(client, json, seriesTitles)
        val titleLang = PolySubPreferences.titleLang(preferences)

        val seenAniListIds = mutableSetOf<Int>()
        val animes = mutableListOf<SAnime>()

        for (release in uniqueSeries.values) {
            val media = aniListMatches[release.seriesTitle]
            if (media != null && seenAniListIds.add(media.id)) {
                animes += media.toSAnime(titleLang)
            } else if (media == null) {
                val ref = AnimeRef(romaji = release.seriesTitle)
                animes += SAnime.create().apply {
                    url = encodeAnimeRef(ref)
                    title = release.seriesTitle
                    status = SAnime.UNKNOWN
                }
            }
        }

        return AnimesPage(animes, hasNextPage)
    }

    private fun fetchNyaaItemsWithPagination(uploader: UploaderProfile, query: String): List<NyaaItem> {
        val rssItems = fetchNyaaRssSafe(uploader.buildRssUrl(baseUrl, query = query))
        if (rssItems.size < NYAA_PAGE_SIZE) {
            return rssItems
        }

        // Long-running anime exceeded the 75-item RSS cap; pull additional HTML pages (up to 3 total)
        val collected = rssItems.toMutableList()
        for (page in 2..MAX_HTML_PAGES) {
            val html = fetchTextSafe(uploader.buildHtmlSearchUrl(baseUrl, query = query, page = page))
            if (html.isBlank()) break
            val pageItems = NyaaRssParser.parseHtml(html, baseUrl)
            if (pageItems.isEmpty()) break
            collected += pageItems
            if (!NyaaRssParser.hasNextHtmlPage(html)) break
        }
        return collected
    }

    private fun fetchNyaaRssSafe(url: String): List<NyaaItem> {
        val body = fetchTextSafe(url)
        return if (body.isBlank()) emptyList() else NyaaRssParser.parseRss(body)
    }

    private fun fetchTextSafe(url: String): String {
        return runCatching {
            client.newCall(GET(url, headers)).execute().use { response ->
                if (response.isSuccessful) response.body?.string().orEmpty() else ""
            }
        }.getOrDefault("")
    }

    private fun filterReleases(items: List<NyaaItem>, uploader: UploaderProfile): List<ParsedRelease> {
        val requireMultiSub = PolySubPreferences.requireMultiSub(preferences)
        return items
            .filter { uploader.matchesReleaseGroup(it.title) }
            .map { ReleaseParser.parse(it, uploader) }
            .filter { !requireMultiSub || it.isMultiSub }
    }

    private fun AniListMedia.toSAnime(titleLang: String): SAnime {
        val ref = AnimeRef(
            aniListId = id,
            romaji = title?.romaji,
            english = title?.english,
            synonyms = synonyms
                .filter { it.length in 3..80 && it.any { ch -> ch in 'A'..'Z' || ch in 'a'..'z' } }
                .take(4),
        )
        return SAnime.create().apply {
            url = encodeAnimeRef(ref)
            title = preferredTitle(titleLang)
            thumbnail_url = coverImage?.best()
            author = studios?.nodes?.joinToString(", ") { it.name }?.takeIf { it.isNotBlank() }
            genre = genres.joinToString(", ").takeIf { it.isNotBlank() }
            description = buildString {
                val synopsis = AniListClient.cleanDescription(this@toSAnime.description)
                if (synopsis.isNotBlank()) append(synopsis)
                val meta = listOfNotNull(
                    format?.let { "Formato: $it" },
                    episodes?.let { "Episódios: $it" },
                    averageScore?.let { "Nota AniList: $it%" },
                )
                if (meta.isNotEmpty()) {
                    if (isNotEmpty()) append("\n\n")
                    append(meta.joinToString(" • "))
                }
            }
            status = when (this@toSAnime.status) {
                "RELEASING" -> SAnime.ONGOING
                "FINISHED" -> SAnime.COMPLETED
                "CANCELLED" -> SAnime.CANCELLED
                "HIATUS" -> SAnime.ON_HIATUS
                else -> SAnime.UNKNOWN
            }
        }
    }

    private fun ParsedRelease.toTorrentOption(): TorrentOption = TorrentOption(
        uploaderId = uploaderId,
        uploaderName = uploaderName,
        rawTitle = rawTitle,
        infoHash = nyaaItem.infoHash,
        torrentUrl = nyaaItem.torrentUrl,
        magnetUrl = nyaaItem.magnetUrl,
        resolution = resolution,
        codec = codec,
        sourceTag = sourceTag,
        audioTag = audioTag,
        size = nyaaItem.size,
        seeders = nyaaItem.seeders,
        isBatch = isBatch,
        isRepackOrV2 = isRepackOrV2,
    )

    private fun encodeAnimeRef(ref: AnimeRef): String =
        "$ANIME_URL_PREFIX${encodeBase64Url(json.encodeToString(ref))}"

    private fun decodeAnimeRef(url: String): AnimeRef {
        if (!url.startsWith(ANIME_URL_PREFIX)) {
            return AnimeRef(romaji = url.trim('/'))
        }
        val encoded = url.removePrefix(ANIME_URL_PREFIX)
        return runCatching {
            json.decodeFromString<AnimeRef>(decodeBase64Url(encoded))
        }.getOrDefault(AnimeRef())
    }

    private fun encodeBase64Url(value: String): String =
        Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP)

    private fun decodeBase64Url(value: String): String =
        String(Base64.decode(value, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8)

    @Serializable
    private data class AnimeRef(
        val aniListId: Int? = null,
        val romaji: String? = null,
        val english: String? = null,
        val synonyms: List<String> = emptyList(),
    )

    companion object {
        private const val ANIME_URL_PREFIX = "/anime/"
        private const val EPISODE_URL_PREFIX = "/episode/"
        private const val NYAA_PAGE_SIZE = 75
        private const val MAX_HTML_PAGES = 3
    }
}
