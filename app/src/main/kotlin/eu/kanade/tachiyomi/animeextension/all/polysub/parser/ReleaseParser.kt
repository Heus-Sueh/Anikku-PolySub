package eu.kanade.tachiyomi.animeextension.all.polysub.parser

import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderProfile

/**
 * Extracts structured metadata (series name, season, episode/range, batch flag,
 * resolution, codec, source, audio, MultiSub status) from Nyaa torrent titles across
 * Erai-raws and other MultiSub uploaders (ToonsHub, VARYG, DKB, Judas, Trix, custom).
 */
object ReleaseParser {

    private val LEADING_GROUP_REGEX = Regex("""^\s*\[[^\]]+\]\s*""")
    private val TRAILING_GROUP_DASH_REGEX = Regex("""-(?:VARYG|ToonsHub|SubsPlease|Erai-raws|EMBER|ASW|DKB|Judas|Trix)\b""", RegexOption.IGNORE_CASE)

    private val RESOLUTION_REGEX = Regex("""(?i)\b(2160|1080|720|540|480)p\b""")
    private val CODEC_AV1_REGEX = Regex("""(?i)\bav1\b""")
    private val CODEC_HEVC_REGEX = Regex("""(?i)\b(?:hevc|x265|h\.?265)\b""")
    private val CODEC_AVC_REGEX = Regex("""(?i)\b(?:avc|x264|h\.?264)\b""")

    private val SOURCE_TAG_REGEX = Regex("""(?i)\b(CR|NF|AMZN|DSNP|HIDIVE|B-Global|BILI|TVING|ADN|ABEMA|BD|Blu-?Ray)\b""")
    private val AUDIO_TAG_REGEX = Regex("""(?i)\b(Multi-Audio|Dual-Audio|EAC3|DDP\d\.\d|FLAC|Opus\d?\.\d?|AAC\d?\.\d?)\b""")
    private val REPACK_OR_V2_REGEX = Regex("""(?i)(?:\brepack\b|\bproper\b|\d+(?:\.\d+)?v[2-9]\b)""")
    private val BATCH_KEYWORD_REGEX = Regex("""(?i)(?:\[\s*batch\s*]|\(\s*batch\s*\)|\bbatch\b)""")

    // Erai-raws / fansub batch range: "Title - 01 ~ 12 [1080p ...]" or "Title - 01-12"
    private val DASH_RANGE_REGEX = Regex("""^(.+?)\s+-\s+(\d{1,4}(?:\.\d)?)\s*(?:~|-)\s*(\d{1,4}(?:\.\d)?)(?:\s|\(|\[|$)""")

    // Standard SxxExx: "Title S01E10 ...", "Title - S01E10 [...]", "86.Eighty.Six.S01E01.1080p..."
    private val SEASON_EPISODE_REGEX = Regex("""^(.+?)(?:\s+-\s+|[\s.]+)S(\d{1,2})E(\d{1,4}(?:\.\d)?)(?:v\d+)?(?:[\s.( \[]|$)""", RegexOption.IGNORE_CASE)

    // Erai-raws / standard fansub episode: "Title - 10 [1080p ...]" or "Title - 12.5v2 (...)"
    private val DASH_EPISODE_REGEX = Regex("""^(.+?)\s+-\s+(\d{1,4}(?:\.\d)?)(?:v\d+)?(?:\s*(?:\(|\[|$)|\s+END\b)""", RegexOption.IGNORE_CASE)

    // Specials / Movies / OVAs: "Title - Movie [1080p ...]" or "Title - SP1 [1080p ...]"
    private val DASH_SPECIAL_REGEX = Regex("""^(.+?)\s+-\s+(Movie|OVA|OAD|Special|SP\s*\d*)(?:\s|\(|\[|$)""", RegexOption.IGNORE_CASE)

    // Batch without dash range: "Blue Box S02 (Batch) 1080p..." or "Title S01 1080p ... Batch"
    private val SEASON_BATCH_REGEX = Regex("""^(.+?)\s+S(\d{1,2})(?:\s+(?:Part\s*\d+|\(\d{1,3}-\d{1,3}\)|\(Batch\)|1080p|720p|480p|2160p|AMZN|NF|CR|DSNP|TVING|WEB))""", RegexOption.IGNORE_CASE)

    // Inline range inside parens: "(01-12)"
    private val PAREN_RANGE_REGEX = Regex("""\((\d{1,4})\s*(?:-|~)\s*(\d{1,4})\)""")

    // Season extraction from series title or full title
    private val SEASON_IN_TITLE_PATTERNS = listOf(
        Regex("""(?i)\bS(\d{1,2})(?:E\d+|\b)"""),
        Regex("""(?i)\bSeason\s+(\d{1,2})\b"""),
        Regex("""(?i)\b(\d{1,2})(?:nd|rd|th)\s+Season\b"""),
    )

    private val VIDEO_EXT_REGEX = Regex("""\.(?:mkv|mp4|avi|webm|m4v)$""", RegexOption.IGNORE_CASE)

    fun parse(
        item: NyaaItem,
        uploader: UploaderProfile,
        providerId: String = "nyaa",
        providerName: String = "Nyaa",
    ): ParsedRelease {
        val rawTitle = item.title.trim()
        val titleNoExt = VIDEO_EXT_REGEX.replace(rawTitle, "").trim()
        val isMultiSub = uploader.isMultiSub(titleNoExt)
        val resolution = RESOLUTION_REGEX.find(titleNoExt)?.groupValues?.get(1)?.toIntOrNull()
        val codec = detectCodec(titleNoExt)
        val sourceTag = SOURCE_TAG_REGEX.find(titleNoExt)?.groupValues?.get(1)?.uppercase()
        val audioTag = AUDIO_TAG_REGEX.find(titleNoExt)?.groupValues?.get(1)
        val isRepackOrV2 = REPACK_OR_V2_REGEX.containsMatchIn(titleNoExt)
        val hasBatchKeyword = BATCH_KEYWORD_REGEX.containsMatchIn(titleNoExt)

        val stripped = LEADING_GROUP_REGEX.replaceFirst(titleNoExt, "").trim()

        var seriesTitle = stripped
        var seasonNumber: Int? = null
        var episodeNumber: Float? = null
        var episodeEnd: Float? = null
        var specialLabel: String? = null
        var isBatch = hasBatchKeyword

        when {
            DASH_RANGE_REGEX.containsMatchIn(stripped) -> {
                val m = DASH_RANGE_REGEX.find(stripped)!!
                seriesTitle = cleanSeriesTitle(m.groupValues[1])
                episodeNumber = m.groupValues[2].toFloatOrNull()
                episodeEnd = m.groupValues[3].toFloatOrNull()
                isBatch = true
            }

            SEASON_EPISODE_REGEX.containsMatchIn(stripped) -> {
                val m = SEASON_EPISODE_REGEX.find(stripped)!!
                seriesTitle = cleanSeriesTitle(m.groupValues[1])
                seasonNumber = m.groupValues[2].toIntOrNull()
                episodeNumber = m.groupValues[3].toFloatOrNull()
            }

            DASH_EPISODE_REGEX.containsMatchIn(stripped) -> {
                val m = DASH_EPISODE_REGEX.find(stripped)!!
                seriesTitle = cleanSeriesTitle(m.groupValues[1])
                episodeNumber = m.groupValues[2].toFloatOrNull()
            }

            DASH_SPECIAL_REGEX.containsMatchIn(stripped) -> {
                val m = DASH_SPECIAL_REGEX.find(stripped)!!
                seriesTitle = cleanSeriesTitle(m.groupValues[1])
                specialLabel = m.groupValues[2].trim()
                episodeNumber = 1f
            }

            SEASON_BATCH_REGEX.containsMatchIn(stripped) -> {
                val m = SEASON_BATCH_REGEX.find(stripped)!!
                seriesTitle = cleanSeriesTitle(m.groupValues[1])
                seasonNumber = m.groupValues[2].toIntOrNull()
                val parenRange = PAREN_RANGE_REGEX.find(stripped)
                if (parenRange != null) {
                    episodeNumber = parenRange.groupValues[1].toFloatOrNull()
                    episodeEnd = parenRange.groupValues[2].toFloatOrNull()
                }
                isBatch = true
            }

            else -> {
                // Fallback: cut before first technical bracket or resolution token
                val cut = stripped
                    .substringBefore("[")
                    .replace(TRAILING_GROUP_DASH_REGEX, "")
                    .replace(Regex("""(?i)\b(?:2160|1080|720|480)p\b.*"""), "")
                    .trim()
                seriesTitle = cleanSeriesTitle(cut.ifEmpty { stripped })
            }
        }

        if (seasonNumber == null) {
            seasonNumber = extractSeasonNumber(seriesTitle) ?: extractSeasonNumber(rawTitle)
        }

        return ParsedRelease(
            providerId = providerId,
            providerName = providerName,
            uploaderId = uploader.id,
            uploaderName = uploader.displayName,
            rawTitle = rawTitle,
            seriesTitle = seriesTitle,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            episodeEnd = episodeEnd,
            specialLabel = specialLabel,
            isBatch = isBatch,
            isMultiSub = isMultiSub,
            resolution = resolution,
            codec = codec,
            sourceTag = sourceTag,
            audioTag = audioTag,
            isRepackOrV2 = isRepackOrV2,
            nyaaItem = item,
        )
    }

    fun extractSeasonNumber(text: String): Int? {
        for (pattern in SEASON_IN_TITLE_PATTERNS) {
            val match = pattern.find(text)
            if (match != null) {
                return match.groupValues[1].toIntOrNull()
            }
        }
        return null
    }

    private fun detectCodec(rawTitle: String): String? = when {
        CODEC_AV1_REGEX.containsMatchIn(rawTitle) -> "AV1"
        CODEC_HEVC_REGEX.containsMatchIn(rawTitle) -> "HEVC"
        CODEC_AVC_REGEX.containsMatchIn(rawTitle) -> "AVC"
        else -> null
    }

    private fun cleanSeriesTitle(raw: String): String {
        val spacesFixed = if (!raw.contains(' ') && raw.contains('.')) {
            raw.replace('.', ' ')
        } else {
            raw
        }
        return spacesFixed
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '-', '_')
    }
}
