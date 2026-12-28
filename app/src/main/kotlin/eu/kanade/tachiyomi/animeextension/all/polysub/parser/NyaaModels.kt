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
) {
    /** Canonical grouping key for merging multiple qualities/uploaders of the same episode. */
    fun episodeGroupKey(): String {
        if (isBatch) {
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
 * produce all torrent variants for that episode without extra Nyaa roundtrips.
 */
@Serializable
data class EpisodePayload(
    val options: List<TorrentOption>,
)

@Serializable
data class TorrentOption(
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
)
