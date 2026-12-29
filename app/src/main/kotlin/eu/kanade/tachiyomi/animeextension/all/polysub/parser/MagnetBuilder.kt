package eu.kanade.tachiyomi.animeextension.all.polysub.parser

import java.net.URLEncoder

/**
 * Builds magnet URIs (with reliable anime trackers and optional Anikku-compatible `&index=N`)
 * and human-readable quality labels for Anikku's built-in TorrentServer / MPV player.
 */
object MagnetBuilder {

    val DEFAULT_TRACKERS: List<String> = listOf(
        "http://nyaa.tracker.wf:7777/announce",
        "https://tracker.nekobt.to/api/tracker/public/announce",
        "udp://open.stealth.si:80/announce",
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://exodus.desync.com:6969/announce",
        "udp://tracker.torrent.eu.org:451/announce",
    )

    fun buildMagnet(
        infoHash: String,
        displayName: String,
        trackers: List<String> = DEFAULT_TRACKERS,
        fileIndex: Int? = null,
    ): String {
        val hash = InfoHashNormalizer.normalize(infoHash).ifEmpty { infoHash.trim().lowercase() }
        val encodedName = URLEncoder.encode(displayName, "UTF-8")
        val trackerParams = trackers.joinToString("") { "&tr=${URLEncoder.encode(it, "UTF-8")}" }
        // Anikku PlayerActivity parses `videoUrl.substringAfter("index=").toInt()`,
        // so `&index=` MUST always be the final parameter in the magnet URI.
        val indexSuffix = if (fileIndex != null && fileIndex > 0) "&index=$fileIndex" else ""
        return "magnet:?xt=urn:btih:$hash&dn=$encodedName$trackerParams$indexSuffix"
    }

    fun resolveVideoUrl(option: TorrentOption, preferTorrentFile: Boolean): String {
        // Multi-file indexed playback (e.g. SeaDex Blu-ray packs) requires magnet + &index=N
        if (option.fileIndex != null && option.fileIndex > 0) {
            val hash = InfoHashNormalizer.normalize(option.infoHash)
                .ifEmpty { InfoHashNormalizer.extractFromMagnet(option.magnetUrl) }
            if (hash.isNotEmpty()) {
                return buildMagnet(hash, option.rawTitle, fileIndex = option.fileIndex)
            }
        }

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
        val sourceHeader = if (option.providerName.equals(option.uploaderName, ignoreCase = true)) {
            "[${option.uploaderName}]"
        } else {
            "[${option.providerName} · ${option.uploaderName}]"
        }
        parts += sourceHeader

        if (option.isSeaDexBest) {
            parts += "★Best"
        }

        val qualityParts = buildList {
            option.resolution?.let { add("${it}p") }
            option.codec?.let { add(it) }
            option.sourceTag?.let { add(it) }
            if (option.isDualAudio) {
                add("Dual-Audio")
            } else {
                option.audioTag?.let { add(it) }
            }
        }
        if (qualityParts.isNotEmpty()) {
            parts += qualityParts.joinToString(" ")
        }

        if (option.subLanguages.isNotEmpty()) {
            val hasPtBr = option.subLanguages.any { it.equals("pt-br", ignoreCase = true) || it.equals("pt", ignoreCase = true) }
            val langBadge = when {
                hasPtBr && option.subLanguages.size > 1 -> "MultiSub(PT-BR+${option.subLanguages.size - 1})"
                hasPtBr -> "PT-BR"
                option.subLanguages.size > 1 -> "MultiSub(${option.subLanguages.size})"
                else -> option.subLanguages.first().uppercase()
            }
            parts += langBadge
        }

        if (option.isBatch && option.fileIndex == null) {
            parts += "[BATCH]"
        }
        if (option.isRepackOrV2) {
            parts += "(v2/Repack)"
        }
        if (option.size.isNotBlank()) {
            parts += "• ${option.size}"
        }
        if (option.seeders > 0) {
            parts += "• S:${option.seeders}"
        }

        return parts.joinToString(" ")
    }
}
