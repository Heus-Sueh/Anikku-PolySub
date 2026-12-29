package eu.kanade.tachiyomi.animeextension.all.polysub.parser

import java.util.Locale

/**
 * Normalizes BitTorrent v1 infoHashes to canonical 40-character lowercase hex so that
 * torrents from Nyaa/nekoBT/SeaDex (hex) and TokyoTosho (32-char Base32) deduplicate accurately.
 */
object InfoHashNormalizer {

    private val HEX_40_REGEX = Regex("""^[a-fA-F0-9]{40}$""")
    private val BASE32_32_REGEX = Regex("""^[A-Z2-7]{32}$""")
    private val MAGNET_BTIH_REGEX = Regex("""(?i)xt=urn:btih:([a-zA-Z0-9]{32,40})""")

    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    fun normalize(raw: String?): String {
        val candidate = raw?.trim().orEmpty()
        if (candidate.isEmpty()) return ""

        if (HEX_40_REGEX.matches(candidate)) {
            return candidate.lowercase(Locale.ROOT)
        }

        val upper = candidate.uppercase(Locale.ROOT)
        if (BASE32_32_REGEX.matches(upper)) {
            return base32ToHex(upper)
        }

        return ""
    }

    fun extractFromMagnet(magnetUrl: String?): String {
        if (magnetUrl.isNullOrBlank()) return ""
        val rawHash = MAGNET_BTIH_REGEX.find(magnetUrl)?.groupValues?.get(1) ?: return ""
        return normalize(rawHash)
    }

    fun isValid(raw: String?): Boolean = normalize(raw).isNotEmpty()

    private fun base32ToHex(base32: String): String {
        val out = ByteArray(20)
        var buffer = 0
        var bitsLeft = 0
        var outIndex = 0

        for (ch in base32) {
            val value = BASE32_ALPHABET.indexOf(ch)
            if (value < 0) return ""
            buffer = (buffer shl 5) or value
            bitsLeft += 5
            if (bitsLeft >= 8) {
                bitsLeft -= 8
                if (outIndex < out.size) {
                    out[outIndex++] = ((buffer ushr bitsLeft) and 0xFF).toByte()
                }
            }
        }

        return out.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xFF) }
    }
}
