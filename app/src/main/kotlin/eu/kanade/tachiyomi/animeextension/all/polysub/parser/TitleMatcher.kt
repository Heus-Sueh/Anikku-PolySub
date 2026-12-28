package eu.kanade.tachiyomi.animeextension.all.polysub.parser

import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderProfile
import java.text.Normalizer
import java.util.Locale

/**
 * Normalizes anime titles and matches Nyaa releases against AniList titles/synonyms,
 * taking season numbers into account to avoid mixing Season 1 and Season 2 episodes.
 */
object TitleMatcher {

    private val SEASON_SUFFIX_REGEX = Regex(
        """(?i)\b(?:season\s*\d+|s\d{1,2}|\d+(?:nd|rd|th)\s+season|part\s*\d+|cour\s*\d+|final\s+season)\b""",
    )
    private val YEAR_PAREN_REGEX = Regex("""\(\s*\d{4}\s*\)""")
    private val NON_ALNUM_REGEX = Regex("""[^a-z0-9\s]""")
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val CYRILLIC_LOOKALIKES = mapOf(
        'Я' to 'R',
        'я' to 'r',
        'А' to 'A',
        'В' to 'B',
        'Е' to 'E',
        'К' to 'K',
        'М' to 'M',
        'Н' to 'H',
        'О' to 'O',
        'Р' to 'P',
        'С' to 'C',
        'Т' to 'T',
        'Х' to 'X',
    )

    fun normalize(input: String): String {
        if (input.isBlank()) return ""
        val mapped = buildString(input.length) {
            for (ch in input) {
                append(CYRILLIC_LOOKALIKES[ch] ?: ch)
            }
        }
        val decomposed = Normalizer.normalize(mapped, Normalizer.Form.NFKD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        return decomposed
            .lowercase(Locale.ROOT)
            .replace(YEAR_PAREN_REGEX, " ")
            .replace(NON_ALNUM_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    fun stripSeasonTokens(input: String): String {
        return normalize(input)
            .replace(SEASON_SUFFIX_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    /**
     * Generates a compact ordered list of Nyaa search queries for an anime and uploader.
     * Erai-raws primarily uses Romaji; uploaders like ToonsHub/VARYG/Trix prefer English.
     */
    fun buildSearchQueries(
        romajiTitle: String?,
        englishTitle: String?,
        synonyms: List<String>,
        uploader: UploaderProfile,
    ): List<String> {
        val rawCandidates = mutableListOf<String>()
        if (uploader.preferEnglishTitle) {
            englishTitle?.let { rawCandidates += it }
            romajiTitle?.let { rawCandidates += it }
        } else {
            romajiTitle?.let { rawCandidates += it }
            englishTitle?.let { rawCandidates += it }
        }

        // Include ASCII-friendly synonyms (skip CJK/Arabic/Cyrillic-only synonyms for Nyaa search)
        synonyms
            .filter { it.length in 3..80 && it.any { ch -> ch in 'A'..'Z' || ch in 'a'..'z' } }
            .take(2)
            .forEach { rawCandidates += it }

        val queries = linkedSetOf<String>()
        for (candidate in rawCandidates) {
            val cleaned = cleanForNyaaQuery(candidate)
            if (cleaned.isNotBlank()) {
                queries += cleaned
            }
            // Also add season-stripped base title as fallback (e.g. "Ao no Hako Season 2" -> "Ao no Hako")
            // for uploaders using "S02" instead of "2nd Season" / "Season 2"
            val withoutSeason = candidate
                .replace(SEASON_SUFFIX_REGEX, " ")
                .let(::cleanForNyaaQuery)
            if (withoutSeason.isNotBlank() && withoutSeason != cleaned && withoutSeason.length >= 4) {
                queries += withoutSeason
            }
        }

        // Keep at most 3 distinct queries per uploader to stay fast and polite to Nyaa
        return queries.take(3)
    }

    /**
     * Verifies whether [release] belongs to the anime described by [candidateTitles].
     */
    fun matchesAnime(
        release: ParsedRelease,
        candidateTitles: List<String>,
    ): Boolean {
        val validCandidates = candidateTitles.filter { it.isNotBlank() }
        if (validCandidates.isEmpty()) return true

        val expectedSeason = validCandidates.firstNotNullOfOrNull { ReleaseParser.extractSeasonNumber(it) }
        val releaseSeason = release.seasonNumber

        // Strict season compatibility check:
        // - If the anime is Season 2+, reject releases explicitly tagged as another season or untagged S1
        // - If the anime has no season number (Season 1), reject releases explicitly tagged as Season 2+
        if (expectedSeason != null && expectedSeason > 1) {
            if (releaseSeason != null && releaseSeason != expectedSeason) return false
            if (releaseSeason == null) {
                // Only allow if rawTitle or seriesTitle contains an exact normalized match with a candidate
                val normSeries = normalize(release.seriesTitle)
                val exactMatch = validCandidates.any { normalize(it) == normSeries }
                if (!exactMatch) return false
            }
        } else if (expectedSeason == null) {
            if (releaseSeason != null && releaseSeason > 1) return false
        }

        val normReleaseSeries = normalize(release.seriesTitle)
        val normReleaseBase = stripSeasonTokens(release.seriesTitle)
        val normRawTitle = normalize(release.rawTitle)

        return validCandidates.any { candidate ->
            val normCandidate = normalize(candidate)
            val normCandidateBase = stripSeasonTokens(candidate)
            if (normCandidate.isEmpty()) return@any false

            if (normReleaseSeries == normCandidate || normReleaseBase == normCandidateBase) {
                return@any true
            }

            // Handle VARYG/ToonsHub/Trix titles that put romaji or alternate title in parentheses
            // e.g., "Blue Box S02 ... (Ao no Hako, Multi-Subs)"
            if (normCandidateBase.length >= 4 && containsWholePhrase(normRawTitle, normCandidateBase)) {
                return@any true
            }

            // Token overlap fallback for minor punctuation/subtitle differences
            val candidateTokens = significantTokens(normCandidateBase)
            val releaseTokens = significantTokens(normReleaseBase)
            if (candidateTokens.isEmpty() || releaseTokens.isEmpty()) return@any false

            val overlap = candidateTokens.intersect(releaseTokens).size
            val minSize = minOf(candidateTokens.size, releaseTokens.size)
            val maxSize = maxOf(candidateTokens.size, releaseTokens.size)
            overlap == minSize && (overlap.toDouble() / maxSize.toDouble()) >= 0.7
        }
    }

    private fun containsWholePhrase(haystack: String, needle: String): Boolean {
        val pattern = Regex("""(?:^|\s)${Regex.escape(needle)}(?:\s|$)""")
        return pattern.containsMatchIn(haystack)
    }

    private fun significantTokens(normalized: String): Set<String> {
        val stopWords = setOf("the", "no", "wa", "ni", "wo", "to", "ga", "of", "and", "in", "a", "an")
        val tokens = normalized.split(' ').filter { it.length >= 2 && it !in stopWords }.toSet()
        return tokens.ifEmpty { normalized.split(' ').filter { it.isNotEmpty() }.toSet() }
    }

    private fun cleanForNyaaQuery(title: String): String {
        return title
            .replace(Regex("""[:"'!?/\\()\[\]{},.*]"""), " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }
}
