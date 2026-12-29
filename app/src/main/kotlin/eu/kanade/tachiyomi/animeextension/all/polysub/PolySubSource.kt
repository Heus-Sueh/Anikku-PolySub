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
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.NyaaRssParser
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.ParsedRelease
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.TitleMatcher
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.TorrentOption
import eu.kanade.tachiyomi.animeextension.all.polysub.provider.AnimeQueryContext
import eu.kanade.tachiyomi.animeextension.all.polysub.provider.NyaaProvider
import eu.kanade.tachiyomi.animeextension.all.polysub.provider.ProviderConfig
import eu.kanade.tachiyomi.animeextension.all.polysub.provider.ProviderRegistry
import eu.kanade.tachiyomi.animeextension.all.polysub.provider.ProviderRuntime
import eu.kanade.tachiyomi.animeextension.all.polysub.provider.TorrentAggregator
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
 * Anikku / Aniyomi multi-provider MultiSub torrent extension (Nyaa, nekoBT, TokyoTosho, SeaDex)
 * with canonical hex infoHash deduplication and pluggable MultiSub uploaders.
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

    // ============================== Latest (Multi-Provider MultiSub Feed) ==============================

    @Suppress("OVERRIDE_DEPRECATION")
    override fun fetchLatestUpdates(page: Int): Observable<AnimesPage> {
        return Observable.fromCallable {
            val providers = PolySubPreferences.activeProviders(preferences)
            val config = PolySubPreferences.providerConfig(preferences)
            val collected = ProviderRuntime.mapParallel(providers) { provider ->
                provider.fetchLatest(client, headers, json, config, page)
            }

            val deduped = TorrentAggregator.deduplicateAndMerge(
                collected,
                excludeEraiRaws = config.excludeEraiRaws,
            ).sortedByDescending { it.nyaaItem.pubDateEpochMs }

            val hasNext = page == 1 && providers.any { it.id == ProviderRegistry.ID_NYAA } && deduped.isNotEmpty()
            buildAnimesPageFromReleases(deduped, hasNextPage = hasNext)
        }
    }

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
        val config = PolySubPreferences.providerConfig(preferences)
        val primary = config.activeUploaders.first()
        val body = response.body?.string().orEmpty()
        val items = NyaaRssParser.parseRss(body)
        val releases = NyaaProvider.filterReleases(items, primary, config.requireMultiSub)
        return buildAnimesPageFromReleases(releases, hasNextPage = items.size >= NYAA_PAGE_SIZE)
    }

    // ============================== Search (AniList or Nyaa Direct) ==============================

    override fun searchAnimeRequest(page: Int, query: String, filters: AnimeFilterList): Request {
        val searchMode = filters.filterIsInstance<PolySubFilters.SearchModeFilter>().firstOrNull()
        val uploaderFilter = filters.filterIsInstance<PolySubFilters.UploaderFilter>().firstOrNull()
        val excludeEraiFilter = filters.filterIsInstance<PolySubFilters.ExcludeEraiRawsFilter>().firstOrNull()

        if (searchMode?.isNyaaDirect == true) {
            val config = PolySubPreferences.providerConfig(preferences).copy(
                excludeEraiRaws = excludeEraiFilter?.state ?: PolySubPreferences.excludeEraiRaws(preferences),
            )
            val active = config.effectiveNyaaUploaders()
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

        val config = PolySubPreferences.providerConfig(preferences)
        val matchedUploader = config.activeUploaders.firstOrNull { uploader ->
            val user = uploader.nyaaUser
            val prefix = uploader.queryPrefix
            (user != null && requestUrl.contains("u=$user", ignoreCase = true)) ||
                (prefix != null && requestUrl.contains(prefix, ignoreCase = true))
        } ?: config.activeUploaders.first()

        val releases = NyaaProvider.filterReleases(items, matchedUploader, config.requireMultiSub)
        return buildAnimesPageFromReleases(releases, hasNextPage = hasNext)
    }

    // ============================== Anime Details ==============================

    @Suppress("OVERRIDE_DEPRECATION")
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
                    description = anime.description ?: "Série encontrada diretamente nos providers (${ref.romaji ?: anime.title})."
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

    // ============================== Episode List (Multi-Provider Aggregation) ==============================

    @Suppress("OVERRIDE_DEPRECATION")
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
        val config = PolySubPreferences.providerConfig(preferences)
        val primary = config.activeUploaders.first()
        val items = NyaaRssParser.parseRss(response.body?.string().orEmpty())
        val releases = NyaaProvider.filterReleases(items, primary, config.requireMultiSub)
        return groupReleasesToEpisodes(releases)
    }

    private fun loadEpisodesForAnime(anime: SAnime): List<SEpisode> {
        val ref = decodeAnimeRef(anime.url)
        val providers = PolySubPreferences.activeProviders(preferences)
        val config = PolySubPreferences.providerConfig(preferences)
        val queryContext = AnimeQueryContext(
            aniListId = ref.aniListId,
            romajiTitle = ref.romaji ?: anime.title,
            englishTitle = ref.english,
            synonyms = ref.synonyms,
        )

        val rawMatches = ProviderRuntime.mapParallel(providers) { provider ->
            provider.searchForAnime(client, headers, json, config, queryContext)
        }

        val deduped = TorrentAggregator.deduplicateAndMerge(
            rawMatches,
            excludeEraiRaws = config.excludeEraiRaws,
        )
        return groupReleasesToEpisodes(deduped)
    }

    internal fun groupReleasesToEpisodes(releases: List<ParsedRelease>): List<SEpisode> {
        if (releases.isEmpty()) return emptyList()

        val showBatches = PolySubPreferences.showBatches(preferences)
        val filtered = if (showBatches) releases else releases.filterNot { it.isBatch && it.fileIndex == null }

        val grouped = filtered.groupBy { it.episodeGroupKey() }

        return grouped.entries.map { (_, group) ->
            val primary = group.first()
            val options = TorrentAggregator.deduplicateAndMerge(group).map { it.toTorrentOption() }

            val episodeNum = when {
                primary.isBatch && primary.fileIndex == null -> primary.episodeNumber ?: -1f
                primary.episodeNumber != null -> primary.episodeNumber
                else -> -1f
            }

            val episodeName = when {
                primary.isBatch && primary.fileIndex == null && primary.episodeNumber != null && primary.episodeEnd != null -> {
                    val start = ParsedRelease.formatEpisodeNumber(primary.episodeNumber)
                    val end = ParsedRelease.formatEpisodeNumber(primary.episodeEnd)
                    "[BATCH] Episodes $start ~ $end"
                }
                primary.isBatch && primary.fileIndex == null -> "[BATCH] ${primary.seriesTitle}"
                !primary.specialLabel.isNullOrBlank() -> primary.specialLabel
                primary.episodeNumber != null -> "Episode ${ParsedRelease.formatEpisodeNumber(primary.episodeNumber)}"
                else -> primary.rawTitle
            }

            val uploaderNames = options.map { it.uploaderName }.distinct().take(3).joinToString(", ")
            val qualitySummary = options
                .mapNotNull { opt ->
                    val res = opt.resolution?.let { "${it}p" } ?: return@mapNotNull null
                    if (opt.codec != null) "$res ${opt.codec}" else res
                }
                .distinct()
                .take(3)
                .joinToString("/")

            val payload = EpisodePayload(options = options)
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

    @Suppress("OVERRIDE_DEPRECATION")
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
                compareBy<TorrentOption> { it.seeders in 1..4 && !it.isSeaDexBest }
                    .thenByDescending { it.resolution == preferredQuality }
                    .thenByDescending {
                        preferredCodec != "ANY" && it.codec.equals(preferredCodec, ignoreCase = true)
                    }
                    .thenBy { uploaderOrder[it.uploaderId] ?: Int.MAX_VALUE }
                    .thenByDescending { it.isSeaDexBest }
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

    override fun getFilterList(): AnimeFilterList {
        val config = PolySubPreferences.providerConfig(preferences)
        return PolySubFilters.buildFilterList(
            activeUploaders = config.effectiveNyaaUploaders(),
            excludeEraiRawsDefault = config.excludeEraiRaws,
        )
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        // ---- Providers ----
        val providerNames = ProviderRegistry.allProviders.map {
            when (it.id) {
                ProviderRegistry.ID_NYAA -> "Nyaa.si (Multi-Uploader)"
                ProviderRegistry.ID_NEKOBT -> "nekoBT (API JSON + idiomas de legenda)"
                ProviderRegistry.ID_TOKYOTOSHO -> "TokyoTosho (Fallback RSS)"
                ProviderRegistry.ID_SEADEX -> "SeaDex (Curadoria BD/Dual-Audio por AniList ID)"
                else -> it.displayName
            }
        }.toTypedArray()
        val providerIds = ProviderRegistry.allProviders.map { it.id }.toTypedArray()

        MultiSelectListPreference(screen.context).apply {
            key = PolySubPreferences.KEY_PROVIDERS
            title = "Providers de torrent ativos"
            summary = "Deduplicados automaticamente por infoHash entre todos os providers ativos"
            entries = providerNames
            entryValues = providerIds
            setDefaultValue(ProviderRegistry.defaultEnabledIds)
            setOnPreferenceChangeListener { _, newValue ->
                @Suppress("UNCHECKED_CAST")
                val selected = (newValue as? Set<String>) ?: ProviderRegistry.defaultEnabledIds
                preferences.edit().putStringSet(key, selected).commit()
            }
        }.also(screen::addPreference)

        ListPreference(screen.context).apply {
            key = PolySubPreferences.KEY_NEKOBT_SUB_LANG
            title = "Filtro de idioma de legenda (nekoBT)"
            entries = arrayOf(
                "MultiSub (2+ idiomas ou tag MultiSub)",
                "Português (PT-BR)",
                "Inglês (EN)",
                "Espanhol (ES / LatAm)",
                "Qualquer idioma",
            )
            entryValues = arrayOf(
                ProviderConfig.SUB_LANG_MULTISUB,
                ProviderConfig.SUB_LANG_PT_BR,
                ProviderConfig.SUB_LANG_EN,
                ProviderConfig.SUB_LANG_ES,
                ProviderConfig.SUB_LANG_ANY,
            )
            setDefaultValue(ProviderConfig.SUB_LANG_MULTISUB)
            summary = "%s"
            setOnPreferenceChangeListener { _, newValue ->
                preferences.edit().putString(key, newValue as String).commit()
            }
        }.also(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = PolySubPreferences.KEY_NEKOBT_EXCLUDE_MTL
            title = "Excluir traduções por máquina (MTL — nekoBT)"
            summary = "Ignora releases marcados como tradução automática (machine-translated)"
            setDefaultValue(true)
            setOnPreferenceChangeListener { _, newValue ->
                preferences.edit().putBoolean(key, newValue as Boolean).commit()
            }
        }.also(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = PolySubPreferences.KEY_NEKOBT_EXCLUDE_HARDSUB
            title = "Excluir Hardsubs (nekoBT)"
            summary = "Mantém apenas softsubs selecionáveis no player"
            setDefaultValue(true)
            setOnPreferenceChangeListener { _, newValue ->
                preferences.edit().putBoolean(key, newValue as Boolean).commit()
            }
        }.also(screen::addPreference)

        // ---- Uploaders (Nyaa) ----
        val builtInNames = UploaderRegistry.builtInProfiles.map { it.displayName }.toTypedArray()
        val builtInIds = UploaderRegistry.builtInProfiles.map { it.id }.toTypedArray()

        MultiSelectListPreference(screen.context).apply {
            key = PolySubPreferences.KEY_UPLOADERS
            title = "Uploaders MultiSub ativos (Nyaa)"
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
            title = "Exigir tag MultiSub (Nyaa / TokyoTosho)"
            summary = "Filtra apenas lançamentos marcados com [MultiSub], [Multiple Subtitle] ou Multi-Subs"
            setDefaultValue(true)
            setOnPreferenceChangeListener { _, newValue ->
                preferences.edit().putBoolean(key, newValue as Boolean).commit()
            }
        }.also(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = PolySubPreferences.KEY_EXCLUDE_ERAI_RAWS
            title = "Excluir releases do Erai-raws"
            summary = "Remove Erai-raws de todos os providers (Nyaa, nekoBT, TokyoTosho, SeaDex) e usa ToonsHub/Judas/VARYG/Unfucked se nenhum outro estiver marcado"
            setDefaultValue(false)
            setOnPreferenceChangeListener { _, newValue ->
                preferences.edit().putBoolean(key, newValue as Boolean).commit()
            }
        }.also(screen::addPreference)

        // ---- Playback & Quality ----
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
            entries = arrayOf(
                "Híbrido (.torrent primeiro p/ início rápido, magnet fallback)",
                "Magnet (com trackers)",
                "Arquivo .torrent (quando disponível)",
            )
            entryValues = arrayOf("auto", "magnet", "torrent")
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
        providerId = providerId,
        providerName = providerName,
        uploaderId = uploaderId,
        uploaderName = uploaderName,
        rawTitle = rawTitle,
        infoHash = canonicalHash,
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
        subLanguages = subLanguages,
        audioLanguages = audioLanguages,
        fileIndex = fileIndex,
        isSeaDexBest = isSeaDexBest,
        isDualAudio = isDualAudio,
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
    }
}
