package eu.kanade.tachiyomi.animeextension.all.polysub.uploader

import java.net.URLEncoder

enum class NyaaLookupMode {
    /** Queries Nyaa by uploader username: `u=<nyaaUser>`. */
    BY_USER,

    /** Queries Nyaa by release group tag in search query: `q=<queryPrefix> ...`. */
    BY_TAG_QUERY,
}

/**
 * Declarative definition of a Nyaa multi-sub uploader / release group.
 *
 * Adding support for a new multi-sub uploader requires adding a single [UploaderProfile]
 * to [UploaderRegistry.builtInProfiles] — or configuring one at runtime via extension settings.
 */
data class UploaderProfile(
    val id: String,
    val displayName: String,
    val enabledByDefault: Boolean,
    val lookupMode: NyaaLookupMode,
    val nyaaUser: String? = null,
    val queryPrefix: String? = null,
    val nyaaCategory: String = "1_2",
    val preferEnglishTitle: Boolean = false,
    val releaseGroupPatterns: List<Regex> = emptyList(),
    val multiSubPatterns: List<Regex> = DEFAULT_MULTI_SUB_PATTERNS,
) {
    fun matchesReleaseGroup(rawTitle: String): Boolean {
        if (releaseGroupPatterns.isEmpty()) return true
        return releaseGroupPatterns.any { it.containsMatchIn(rawTitle) }
    }

    fun isMultiSub(rawTitle: String): Boolean {
        return multiSubPatterns.any { it.containsMatchIn(rawTitle) }
    }

    fun buildRssUrl(nyaaBaseUrl: String, query: String? = null): String {
        val base = nyaaBaseUrl.trimEnd('/')
        val params = mutableListOf("page=rss", "c=$nyaaCategory")
        val combinedQuery = buildSearchQuery(query)
        if (lookupMode == NyaaLookupMode.BY_USER && !nyaaUser.isNullOrBlank()) {
            params += "u=${encode(nyaaUser)}"
        }
        if (!combinedQuery.isNullOrBlank()) {
            params += "q=${encode(combinedQuery)}"
        }
        return "$base/?${params.joinToString("&")}"
    }

    fun buildHtmlSearchUrl(nyaaBaseUrl: String, query: String? = null, page: Int = 1): String {
        val base = nyaaBaseUrl.trimEnd('/')
        val params = mutableListOf("f=0", "c=$nyaaCategory")
        val combinedQuery = buildSearchQuery(query)
        if (lookupMode == NyaaLookupMode.BY_USER && !nyaaUser.isNullOrBlank()) {
            params += "u=${encode(nyaaUser)}"
        }
        if (!combinedQuery.isNullOrBlank()) {
            params += "q=${encode(combinedQuery)}"
        }
        if (page > 1) {
            params += "p=$page"
        }
        return "$base/?${params.joinToString("&")}"
    }

    private fun buildSearchQuery(query: String?): String? {
        val cleanQuery = query?.trim().orEmpty()
        return when (lookupMode) {
            NyaaLookupMode.BY_USER -> cleanQuery.ifBlank { null }
            NyaaLookupMode.BY_TAG_QUERY -> {
                val prefix = queryPrefix?.trim().orEmpty()
                listOf(prefix, cleanQuery)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                    .ifBlank { null }
            }
        }
    }

    companion object {
        val DEFAULT_MULTI_SUB_PATTERNS: List<Regex> = listOf(
            Regex("""(?i)\bmulti[-_\s]?subs?\b"""),
            Regex("""(?i)\bmultiple\s+subtitles?\b"""),
            Regex("""(?i)\[\s*multisub\s*]"""),
            Regex("""(?i)\bmultilanguage\b"""),
            Regex("""(?i)\bpt[-_]?br\b.*\b(?:eng?|en[-_]?us|es[-_]?la|esp|vostfr|sub\s+esp)\b"""),
            Regex("""(?i)\b(?:eng?|en[-_]?us|es[-_]?la|esp|vostfr)\b.*\bpt[-_]?br\b"""),
        )

        private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    }
}

/**
 * Central registry of built-in and user-defined MultiSub uploaders.
 */
object UploaderRegistry {

    val ERAI_RAWS = UploaderProfile(
        id = "erai-raws",
        displayName = "Erai-raws",
        enabledByDefault = true,
        lookupMode = NyaaLookupMode.BY_USER,
        nyaaUser = "Erai-raws",
        preferEnglishTitle = false,
        releaseGroupPatterns = listOf(
            Regex("""(?i)^\s*\[?\s*erai[-_\s]?raws\s*\]?"""),
        ),
    )

    val TOONSHUB = UploaderProfile(
        id = "toonshub",
        displayName = "ToonsHub",
        enabledByDefault = false,
        lookupMode = NyaaLookupMode.BY_TAG_QUERY,
        queryPrefix = "[ToonsHub]",
        preferEnglishTitle = true,
        releaseGroupPatterns = listOf(
            Regex("""(?i)\[\s*toonshub\s*]"""),
        ),
    )

    val VARYG = UploaderProfile(
        id = "varyg",
        displayName = "VARYG",
        enabledByDefault = false,
        lookupMode = NyaaLookupMode.BY_TAG_QUERY,
        queryPrefix = "VARYG",
        preferEnglishTitle = true,
        releaseGroupPatterns = listOf(
            Regex("""(?i)(?:-varyg\b|\[\s*varyg\s*])"""),
        ),
    )

    val DKB = UploaderProfile(
        id = "dkb",
        displayName = "DKB",
        enabledByDefault = false,
        lookupMode = NyaaLookupMode.BY_TAG_QUERY,
        queryPrefix = "[DKB]",
        preferEnglishTitle = false,
        releaseGroupPatterns = listOf(
            Regex("""(?i)\[\s*dkb\s*]"""),
        ),
    )

    val JUDAS = UploaderProfile(
        id = "judas",
        displayName = "Judas",
        enabledByDefault = false,
        lookupMode = NyaaLookupMode.BY_TAG_QUERY,
        queryPrefix = "[Judas]",
        preferEnglishTitle = false,
        releaseGroupPatterns = listOf(
            Regex("""(?i)\[\s*judas\s*]"""),
        ),
    )

    val TRIX = UploaderProfile(
        id = "trix",
        displayName = "Trix",
        enabledByDefault = false,
        lookupMode = NyaaLookupMode.BY_TAG_QUERY,
        queryPrefix = "[Trix]",
        preferEnglishTitle = true,
        releaseGroupPatterns = listOf(
            Regex("""(?i)\[\s*trix\s*]"""),
        ),
    )

    val UNFUCKED = UploaderProfile(
        id = "unfucked",
        displayName = "Unfucked",
        enabledByDefault = false,
        lookupMode = NyaaLookupMode.BY_TAG_QUERY,
        queryPrefix = "[Unfucked]",
        preferEnglishTitle = false,
        releaseGroupPatterns = listOf(
            Regex("""(?i)\[\s*unfucked\s*]"""),
        ),
    )

    val KOTOBUKI = UploaderProfile(
        id = "kotobuki",
        displayName = "Kotobuki",
        enabledByDefault = false,
        lookupMode = NyaaLookupMode.BY_TAG_QUERY,
        queryPrefix = "[Kotobuki]",
        preferEnglishTitle = false,
        releaseGroupPatterns = listOf(
            Regex("""(?i)\[\s*kotobuki\s*]"""),
        ),
    )

    val KEKKAN = UploaderProfile(
        id = "kekkan",
        displayName = "Kekkan",
        enabledByDefault = false,
        lookupMode = NyaaLookupMode.BY_TAG_QUERY,
        queryPrefix = "[Kekkan]",
        preferEnglishTitle = false,
        releaseGroupPatterns = listOf(
            Regex("""(?i)\[\s*kekkan\s*]"""),
        ),
    )

    val ANITSU = UploaderProfile(
        id = "anitsu",
        displayName = "Anitsu",
        enabledByDefault = false,
        lookupMode = NyaaLookupMode.BY_TAG_QUERY,
        queryPrefix = "[Anitsu]",
        preferEnglishTitle = false,
        releaseGroupPatterns = listOf(
            Regex("""(?i)\[\s*anitsu\s*]"""),
        ),
    )

    val ICEBLUE = UploaderProfile(
        id = "iceblue",
        displayName = "IceBlue",
        enabledByDefault = false,
        lookupMode = NyaaLookupMode.BY_TAG_QUERY,
        queryPrefix = "[IceBlue]",
        preferEnglishTitle = false,
        releaseGroupPatterns = listOf(
            Regex("""(?i)\[\s*iceblue\s*]"""),
        ),
    )

    val LOSTYEARS = UploaderProfile(
        id = "lostyears",
        displayName = "LostYears",
        enabledByDefault = false,
        lookupMode = NyaaLookupMode.BY_TAG_QUERY,
        queryPrefix = "[LostYears]",
        preferEnglishTitle = true,
        releaseGroupPatterns = listOf(
            Regex("""(?i)\[\s*lostyears\s*]"""),
        ),
    )

    val ARI_M = UploaderProfile(
        id = "ari-m",
        displayName = "Ari-M",
        enabledByDefault = false,
        lookupMode = NyaaLookupMode.BY_TAG_QUERY,
        queryPrefix = "[Ari-M]",
        preferEnglishTitle = false,
        releaseGroupPatterns = listOf(
            Regex("""(?i)\[\s*ari-m\s*]"""),
        ),
    )

    val ANIME_TIME = UploaderProfile(
        id = "anime-time",
        displayName = "Anime Time",
        enabledByDefault = false,
        lookupMode = NyaaLookupMode.BY_TAG_QUERY,
        queryPrefix = "[Anime Time]",
        preferEnglishTitle = true,
        releaseGroupPatterns = listOf(
            Regex("""(?i)\[\s*anime\s+time\s*]"""),
        ),
    )

    val FEIBANYAMA = UploaderProfile(
        id = "feibanyama",
        displayName = "Feibanyama",
        enabledByDefault = false,
        lookupMode = NyaaLookupMode.BY_TAG_QUERY,
        queryPrefix = "[Feibanyama]",
        preferEnglishTitle = true,
        releaseGroupPatterns = listOf(
            Regex("""(?i)\[\s*feibanyama\s*]"""),
        ),
    )

    val ANON = UploaderProfile(
        id = "anon",
        displayName = "anon",
        enabledByDefault = false,
        lookupMode = NyaaLookupMode.BY_TAG_QUERY,
        queryPrefix = "[anon]",
        preferEnglishTitle = false,
        releaseGroupPatterns = listOf(
            Regex("""(?i)^\s*\[\s*anon\s*]"""),
        ),
    )

    val builtInProfiles: List<UploaderProfile> = listOf(
        ERAI_RAWS,
        TOONSHUB,
        VARYG,
        DKB,
        JUDAS,
        TRIX,
        ANIME_TIME,
        FEIBANYAMA,
        ANON,
        UNFUCKED,
        KOTOBUKI,
        KEKKAN,
        ANITSU,
        ICEBLUE,
        LOSTYEARS,
        ARI_M,
    )

    /** Fallback uploaders used when the user excludes Erai-raws without selecting other uploaders. */
    val nonEraiFallbackProfiles: List<UploaderProfile> = listOf(
        TOONSHUB,
        JUDAS,
        VARYG,
        UNFUCKED,
    )

    fun isEraiRaws(uploaderId: String, uploaderName: String, rawTitle: String): Boolean =
        uploaderId.equals(ERAI_RAWS.id, ignoreCase = true) ||
            uploaderName.equals(ERAI_RAWS.displayName, ignoreCase = true) ||
            ERAI_RAWS.matchesReleaseGroup(rawTitle)

    val defaultEnabledIds: Set<String> = builtInProfiles
        .filter { it.enabledByDefault }
        .map { it.id }
        .toSet()

    fun findBuiltIn(id: String): UploaderProfile? =
        builtInProfiles.firstOrNull { it.id.equals(id, ignoreCase = true) }

    /**
     * Parses custom uploader entries configured in preferences.
     *
     * Supported formats (one per line or comma-separated):
     * - `user:UploaderName` -> Nyaa user lookup (`&u=UploaderName`)
     * - `tag:[GroupTag]` -> Nyaa query tag lookup (`&q=[GroupTag] ...`)
     * - `DisplayName=user:UploaderName` or `DisplayName=tag:GroupTag`
     * - `[GroupTag]` -> shorthand for `tag:[GroupTag]`
     * - `UploaderName` -> shorthand for `user:UploaderName`
     */
    fun parseCustomUploaders(rawConfig: String): List<UploaderProfile> {
        if (rawConfig.isBlank()) return emptyList()

        return rawConfig
            .split('\n', ',', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { entry ->
                val (explicitName, spec) = if ('=' in entry) {
                    val parts = entry.split('=', limit = 2)
                    parts[0].trim() to parts[1].trim()
                } else {
                    null to entry
                }

                when {
                    spec.startsWith("user:", ignoreCase = true) -> {
                        val user = spec.substring(5).trim()
                        if (user.isEmpty()) return@mapNotNull null
                        val label = explicitName?.takeIf { it.isNotEmpty() } ?: user
                        UploaderProfile(
                            id = "custom-user-${slugify(user)}",
                            displayName = label,
                            enabledByDefault = true,
                            lookupMode = NyaaLookupMode.BY_USER,
                            nyaaUser = user,
                            releaseGroupPatterns = emptyList(),
                        )
                    }

                    spec.startsWith("tag:", ignoreCase = true) -> {
                        val tag = spec.substring(4).trim()
                        if (tag.isEmpty()) return@mapNotNull null
                        val cleanTag = tag.trim('[', ']', ' ')
                        val label = explicitName?.takeIf { it.isNotEmpty() } ?: cleanTag
                        UploaderProfile(
                            id = "custom-tag-${slugify(cleanTag)}",
                            displayName = label,
                            enabledByDefault = true,
                            lookupMode = NyaaLookupMode.BY_TAG_QUERY,
                            queryPrefix = tag,
                            releaseGroupPatterns = listOf(
                                Regex("""(?i)${Regex.escape(tag)}"""),
                            ),
                        )
                    }

                    spec.startsWith("[") && spec.endsWith("]") -> {
                        val cleanTag = spec.trim('[', ']', ' ')
                        if (cleanTag.isEmpty()) return@mapNotNull null
                        val label = explicitName?.takeIf { it.isNotEmpty() } ?: cleanTag
                        UploaderProfile(
                            id = "custom-tag-${slugify(cleanTag)}",
                            displayName = label,
                            enabledByDefault = true,
                            lookupMode = NyaaLookupMode.BY_TAG_QUERY,
                            queryPrefix = spec,
                            releaseGroupPatterns = listOf(
                                Regex("""(?i)${Regex.escape(spec)}"""),
                            ),
                        )
                    }

                    else -> {
                        val label = explicitName?.takeIf { it.isNotEmpty() } ?: spec
                        UploaderProfile(
                            id = "custom-user-${slugify(spec)}",
                            displayName = label,
                            enabledByDefault = true,
                            lookupMode = NyaaLookupMode.BY_USER,
                            nyaaUser = spec,
                            releaseGroupPatterns = emptyList(),
                        )
                    }
                }
            }
            .distinctBy { it.id }
    }

    fun resolveActiveUploaders(
        selectedBuiltInIds: Set<String>,
        customConfig: String,
    ): List<UploaderProfile> {
        val builtIn = builtInProfiles.filter { it.id in selectedBuiltInIds }
        val custom = parseCustomUploaders(customConfig)
        val combined = (builtIn + custom).distinctBy { it.id }
        return combined.ifEmpty { listOf(ERAI_RAWS) }
    }

    private fun slugify(value: String): String =
        value.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .ifEmpty { "custom" }
}
