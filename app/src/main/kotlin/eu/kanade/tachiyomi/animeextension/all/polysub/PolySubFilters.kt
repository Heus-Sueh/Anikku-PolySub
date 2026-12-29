package eu.kanade.tachiyomi.animeextension.all.polysub

import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderProfile
import eu.kanade.tachiyomi.animesource.model.AnimeFilter
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList

object PolySubFilters {

    class SearchModeFilter : AnimeFilter.Select<String>(
        "Modo de busca",
        arrayOf("AniList + Nyaa (Recomendado)", "Nyaa Direto (Uploaders ativos)"),
    ) {
        val isNyaaDirect: Boolean get() = state == 1
    }

    class UploaderFilter(
        private val options: List<Pair<String, String?>>,
    ) : AnimeFilter.Select<String>(
        "Uploader MultiSub",
        options.map { it.first }.toTypedArray(),
    ) {
        fun selectedUploaderId(): String? = options.getOrNull(state)?.second
    }

    class ExcludeEraiRawsFilter(defaultExcluded: Boolean = false) : AnimeFilter.CheckBox(
        "Excluir releases do Erai-raws",
        defaultExcluded,
    )

    class SortFilter : AnimeFilter.Select<String>(
        "Ordenação (AniList)",
        SORT_OPTIONS.map { it.first }.toTypedArray(),
    ) {
        fun selectedValue(): String? = SORT_OPTIONS.getOrNull(state)?.second
    }

    class SeasonFilter : AnimeFilter.Select<String>(
        "Temporada (AniList)",
        SEASON_OPTIONS.map { it.first }.toTypedArray(),
    ) {
        fun selectedValue(): String? = SEASON_OPTIONS.getOrNull(state)?.second
    }

    class YearFilter : AnimeFilter.Text("Ano (ex: 2026)")

    class FormatFilter : AnimeFilter.Select<String>(
        "Formato (AniList)",
        FORMAT_OPTIONS.map { it.first }.toTypedArray(),
    ) {
        fun selectedValue(): String? = FORMAT_OPTIONS.getOrNull(state)?.second
    }

    class StatusFilter : AnimeFilter.Select<String>(
        "Status (AniList)",
        STATUS_OPTIONS.map { it.first }.toTypedArray(),
    ) {
        fun selectedValue(): String? = STATUS_OPTIONS.getOrNull(state)?.second
    }

    fun buildFilterList(
        activeUploaders: List<UploaderProfile>,
        excludeEraiRawsDefault: Boolean = false,
    ): AnimeFilterList {
        val uploaderOptions = buildList {
            add("Todos os ativos (${activeUploaders.joinToString(", ") { it.displayName }})" to null)
            activeUploaders.forEach { add(it.displayName to it.id) }
        }
        return AnimeFilterList(
            SearchModeFilter(),
            UploaderFilter(uploaderOptions),
            ExcludeEraiRawsFilter(excludeEraiRawsDefault),
            AnimeFilter.Separator(),
            AnimeFilter.Header("Filtros do catálogo AniList"),
            SortFilter(),
            SeasonFilter(),
            YearFilter(),
            FormatFilter(),
            StatusFilter(),
        )
    }

    private val SORT_OPTIONS = listOf(
        "Padrão (Relevância / Trending)" to null,
        "Em Alta (Trending)" to "TRENDING_DESC",
        "Mais Populares" to "POPULARITY_DESC",
        "Melhor Nota" to "SCORE_DESC",
        "Mais Recentes" to "START_DATE_DESC",
    )

    private val SEASON_OPTIONS = listOf(
        "Qualquer" to null,
        "Inverno (Winter)" to "WINTER",
        "Primavera (Spring)" to "SPRING",
        "Verão (Summer)" to "SUMMER",
        "Outono (Fall)" to "FALL",
    )

    private val FORMAT_OPTIONS = listOf(
        "Qualquer" to null,
        "TV" to "TV",
        "Filme (Movie)" to "MOVIE",
        "OVA" to "OVA",
        "ONA" to "ONA",
        "Especial" to "SPECIAL",
    )

    private val STATUS_OPTIONS = listOf(
        "Qualquer" to null,
        "Em Lançamento" to "RELEASING",
        "Finalizado" to "FINISHED",
        "Ainda não lançado" to "NOT_YET_RELEASED",
    )
}
