package eu.kanade.tachiyomi.animeextension.all.polysub.parser

import java.net.URLEncoder

/**
 * Builds magnet URIs (with reliable anime trackers) and human-readable quality labels
 * for Anikku's built-in TorrentServer / MPV player.
 */
object MagnetBuilder {

    val DEFAULT_TRACKERS: List<String> = listOf(
        "http://nyaa.tracker.wf:7777/announce",
        "udp://open.stealth.si:80/announce",
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://exodus.desync.com:6969/announce",
        "udp://tracker.torrent.eu.org:451/announce",
    )

    fun buildMagnet(infoHash: String, displayName: String, trackers: List<String> = DEFAULT_TRACKERS): String {
        val hash = infoHash.trim().lowercase()
        val encodedName = URLEncoder.encode(displayName, "UTF-8")
        val trackerParams = trackers.joinToString("") { "&tr=${URLEncoder.encode(it, "UTF-8")}" }
        return "magnet:?xt=urn:btih:$hash&dn=$encodedName$trackerParams"
    }

    fun resolveVideoUrl(option: TorrentOption, preferTorrentFile: Boolean): String {
        if (preferTorrentFile && option.torrentUrl.isNotBlank()) {
            return option.torrentUrl
        }
        if (!option.magnetUrl.isNullOrBlank()) {
            return option.magnetUrl
        }
        if (option.infoHash.isNotBlank()) {
            return buildMagnet(option.infoHash, option.rawTitle)
        }
        return option.torrentUrl
    }

    fun formatVideoLabel(option: TorrentOption): String {
        val parts = mutableListOf<String>()
        parts += "[${option.uploaderName}]"

        val qualityParts = buildList {
            option.resolution?.let { add("${it}p") }
            option.codec?.let { add(it) }
            option.sourceTag?.let { add(it) }
            option.audioTag?.let { add(it) }
        }
        if (qualityParts.isNotEmpty()) {
            parts += qualityParts.joinToString(" ")
        }
        if (option.isBatch) {
            parts += "[BATCH]"
        }
        if (option.isRepackOrV2) {
            parts += "(v2/Repack)"
        }
        if (option.size.isNotBlank()) {
            parts += "• ${option.size}"
        }
        parts += "• S:${option.seeders}"

        return parts.joinToString(" ")
    }
}
