package eu.kanade.tachiyomi.animeextension.all.polysub.anilist

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Lightweight GraphQL helper for AniList catalog browsing, search, and metadata lookup.
 */
object AniListClient {

    const val GRAPHQL_URL = "https://graphql.anilist.co"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    private const val MEDIA_FIELDS = """
        id
        title { romaji english native }
        synonyms
        description(asHtml: false)
        genres
        status
        format
        episodes
        season
        seasonYear
        averageScore
        coverImage { extraLarge large }
        studios(isMain: true) { nodes { name } }
    """

    private const val PAGE_QUERY = """
        query (
            ${'$'}page: Int,
            ${'$'}perPage: Int,
            ${'$'}search: String,
            ${'$'}sort: [MediaSort],
            ${'$'}season: MediaSeason,
            ${'$'}seasonYear: Int,
            ${'$'}format: MediaFormat,
            ${'$'}status: MediaStatus
        ) {
            Page(page: ${'$'}page, perPage: ${'$'}perPage) {
                pageInfo { currentPage hasNextPage }
                media(
                    type: ANIME,
                    isAdult: false,
                    search: ${'$'}search,
                    sort: ${'$'}sort,
                    season: ${'$'}season,
                    seasonYear: ${'$'}seasonYear,
                    format: ${'$'}format,
                    status: ${'$'}status
                ) {
                    $MEDIA_FIELDS
                }
            }
        }
    """

    private const val DETAILS_QUERY = """
        query (${'$'}id: Int) {
            Media(id: ${'$'}id, type: ANIME) {
                $MEDIA_FIELDS
            }
        }
    """

    fun buildPopularRequest(page: Int, perPage: Int = 25): Request {
        val variables = buildJsonObject {
            put("page", JsonPrimitive(page))
            put("perPage", JsonPrimitive(perPage))
            put("sort", JsonPrimitive("TRENDING_DESC"))
        }
        return buildGraphQlRequest(PAGE_QUERY, variables)
    }

    fun buildSearchRequest(
        page: Int,
        query: String,
        sort: String? = null,
        season: String? = null,
        seasonYear: Int? = null,
        format: String? = null,
        status: String? = null,
        perPage: Int = 25,
    ): Request {
        val effectiveSort = sort ?: if (query.isNotBlank()) "SEARCH_MATCH" else "TRENDING_DESC"
        val variables = buildJsonObject {
            put("page", JsonPrimitive(page))
            put("perPage", JsonPrimitive(perPage))
            if (query.isNotBlank()) put("search", JsonPrimitive(query.trim()))
            put("sort", JsonPrimitive(effectiveSort))
            if (!season.isNullOrBlank()) put("season", JsonPrimitive(season))
            if (seasonYear != null) put("seasonYear", JsonPrimitive(seasonYear))
            if (!format.isNullOrBlank()) put("format", JsonPrimitive(format))
            if (!status.isNullOrBlank()) put("status", JsonPrimitive(status))
        }
        return buildGraphQlRequest(PAGE_QUERY, variables)
    }

    fun buildDetailsRequest(id: Int): Request {
        val variables = buildJsonObject {
            put("id", JsonPrimitive(id))
        }
        return buildGraphQlRequest(DETAILS_QUERY, variables)
    }

    /**
     * Resolves metadata for a batch of recent Nyaa series titles in a single GraphQL request
     * using aliased `Media(search: ..., type: ANIME)` queries.
     */
    fun lookupBatchByTitles(
        client: OkHttpClient,
        json: Json,
        titles: List<String>,
    ): Map<String, AniListMedia> {
        val cleanTitles = titles.distinct().take(15)
        if (cleanTitles.isEmpty()) return emptyMap()

        val queryBuilder = StringBuilder("query {\n")
        cleanTitles.forEachIndexed { index, title ->
            val escaped = title.replace("\\", "\\\\").replace("\"", "\\\"")
            queryBuilder.append(
                """  m$index: Page(page: 1, perPage: 1) { media(search: "$escaped", type: ANIME, isAdult: false) { $MEDIA_FIELDS } }""",
            ).append('\n')
        }
        queryBuilder.append("}")

        val request = buildGraphQlRequest(queryBuilder.toString(), buildJsonObject {})
        return runCatching {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) return emptyMap()
                val root = json.decodeFromString<JsonObject>(body)
                val data = root["data"] as? JsonObject ?: return emptyMap()

                buildMap {
                    cleanTitles.forEachIndexed { index, title ->
                        val pageObj = data["m$index"] as? JsonObject ?: return@forEachIndexed
                        val mediaArr = pageObj["media"] as? kotlinx.serialization.json.JsonArray ?: return@forEachIndexed
                        val firstElem = mediaArr.firstOrNull() as? JsonObject ?: return@forEachIndexed
                        runCatching {
                            json.decodeFromString(AniListMedia.serializer(), firstElem.toString())
                        }.getOrNull()?.let { media ->
                            put(title, media)
                        }
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun cleanDescription(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw
            .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""<[^>]+>"""), "")
            .replace("&quot;", "\"")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&#039;", "'")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()
    }

    private fun buildGraphQlRequest(query: String, variables: JsonObject): Request {
        val payload = buildJsonObject {
            put("query", JsonPrimitive(query))
            put("variables", variables)
        }.toString()

        return Request.Builder()
            .url(GRAPHQL_URL)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
    }
}
