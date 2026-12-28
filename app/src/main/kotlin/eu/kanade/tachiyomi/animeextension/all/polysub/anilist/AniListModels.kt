package eu.kanade.tachiyomi.animeextension.all.polysub.anilist

import kotlinx.serialization.Serializable

@Serializable
data class AniListPageResponse(
    val data: AniListPageData? = null,
)

@Serializable
data class AniListPageData(
    @kotlinx.serialization.SerialName("Page")
    val page: AniListPage? = null,
)

@Serializable
data class AniListPage(
    val pageInfo: AniListPageInfo? = null,
    val media: List<AniListMedia> = emptyList(),
)

@Serializable
data class AniListPageInfo(
    val currentPage: Int = 1,
    val hasNextPage: Boolean = false,
)

@Serializable
data class AniListSingleResponse(
    val data: AniListSingleData? = null,
)

@Serializable
data class AniListSingleData(
    @kotlinx.serialization.SerialName("Media")
    val media: AniListMedia? = null,
)

@Serializable
data class AniListMedia(
    val id: Int,
    val title: AniListTitle? = null,
    val synonyms: List<String> = emptyList(),
    val description: String? = null,
    val genres: List<String> = emptyList(),
    val status: String? = null,
    val format: String? = null,
    val episodes: Int? = null,
    val season: String? = null,
    val seasonYear: Int? = null,
    val averageScore: Int? = null,
    val coverImage: AniListCoverImage? = null,
    val studios: AniListStudioConnection? = null,
) {
    fun preferredTitle(titleLang: String): String {
        val romaji = title?.romaji?.takeIf { it.isNotBlank() }
        val english = title?.english?.takeIf { it.isNotBlank() }
        val native = title?.native?.takeIf { it.isNotBlank() }
        return when (titleLang) {
            "english" -> english ?: romaji ?: native ?: "Unknown"
            "native" -> native ?: romaji ?: english ?: "Unknown"
            else -> romaji ?: english ?: native ?: "Unknown"
        }
    }

    fun allCandidateTitles(): List<String> = buildList {
        title?.romaji?.takeIf { it.isNotBlank() }?.let(::add)
        title?.english?.takeIf { it.isNotBlank() }?.let(::add)
        synonyms.filter { it.isNotBlank() }.forEach(::add)
    }.distinct()
}

@Serializable
data class AniListTitle(
    val romaji: String? = null,
    val english: String? = null,
    val native: String? = null,
)

@Serializable
data class AniListCoverImage(
    val extraLarge: String? = null,
    val large: String? = null,
) {
    fun best(): String? = extraLarge?.takeIf { it.isNotBlank() } ?: large?.takeIf { it.isNotBlank() }
}

@Serializable
data class AniListStudioConnection(
    val nodes: List<AniListStudio> = emptyList(),
)

@Serializable
data class AniListStudio(
    val name: String = "",
)
