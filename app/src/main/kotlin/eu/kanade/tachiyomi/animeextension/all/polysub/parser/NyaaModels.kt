package eu.kanade.tachiyomi.animeextension.all.polysub.parser

import kotlinx.serialization.Serializable

data class NyaaItem(
    val title: String,
    val torrentUrl: String,
    val viewUrl: String,
    val pubDateEpochMs: Long,
    val seeders: Int,
    val leechers: Int,
    val downloads: Int,
    val infoHash: String,
    val size: String,
    val magnetUrl: String? = null,
    val trusted: Boolean = false,
)

data class ParsedRelease(
    val providerId: String = "nyaa",
    val providerName: String = "Nyaa",
    val uploaderId: String,
    val uploaderName: String,
    val rawTitle: String,
    val seriesTitle: String,
    val seasonNumber: Int?,
    val episodeNumber: Float?,
    val episodeEnd: Float?,
    val specialLabel: String?,
    val isBatch: Boolean,
    val isMultiSub: Boolean,
    val resolution: Int?,
    val codec: String?,
    val sourceTag: String?,
    val audioTag: String?,
    val isRepackOrV2: Boolean,
    val nyaaItem: NyaaItem,
    val subLanguages: List<String> = emptyList(),
    val audioLanguages: List<String> = emptyList(),
    val fileIndex: Int? = null,
    val isSeaDexBest: Boolean = false,
    val isDualAudio: Boolean = false,
) {
    val canonicalHash: String
        get() = InfoHashNormalizer.normalize(nyaaItem.infoHash)
            .ifEmpty { InfoHashNormalizer.extractFromMagnet(nyaaItem.magnetUrl) }

    /** Unique deduplication key across all providers (handles multi-file SeaDex entries safely). */
    fun dedupKey(): String {
        val hash = canonicalHash
        return if (hash.isNotEmpty()) {
            "$hash:${fileIndex ?: 0}"
        } else {
            "raw:${rawTitle.lowercase()}:${fileIndex ?: 0}"
        }
    }

    /** Canonical grouping key for merging multiple qualities/uploaders/providers of the same episode. */
    fun episodeGroupKey(): String {
        if (isBatch && fileIndex == null) {
            val start = episodeNumber?.let { formatEpisodeNumber(it) } ?: "batch"
            val end = episodeEnd?.let { formatEpisodeNumber(it) }
            return if (end != null) "batch:$start-$end" else "batch:$start"
        }
        if (episodeNumber != null) {
            return "ep:${formatEpisodeNumber(episodeNumber)}"
        }
        if (!specialLabel.isNullOrBlank()) {
            return "sp:${specialLabel.lowercase()}"
        }
        return "raw:${rawTitle.lowercase()}"
    }

    companion object {
        fun formatEpisodeNumber(number: Float): String {
            return if (number % 1f == 0f) {
                number.toInt().toString()
            } else {
                number.toString()
            }
        }
    }
}

/**
 * Compact serializable payload stored in `SEpisode.url` so `getVideoList` can immediately
 * produce all torrent variants for that episode without extra provider roundtrips.
 */
@Serializable
data class EpisodePayload(
    val options: List<TorrentOption>,
)

@Serializable
data class TorrentOption(
    val providerId: String = "nyaa",
    val providerName: String = "Nyaa",
    val uploaderId: String,
    val uploaderName: String,
    val rawTitle: String,
    val infoHash: String,
    val torrentUrl: String,
    val magnetUrl: String? = null,
    val resolution: Int? = null,
    val codec: String? = null,
    val sourceTag: String? = null,
    val audioTag: String? = null,
    val size: String = "",
    val seeders: Int = 0,
    val isBatch: Boolean = false,
    val isRepackOrV2: Boolean = false,
    val subLanguages: List<String> = emptyList(),
    val audioLanguages: List<String> = emptyList(),
    val fileIndex: Int? = null,
    val isSeaDexBest: Boolean = false,
    val isDualAudio: Boolean = false,
)
