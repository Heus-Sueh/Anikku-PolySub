package eu.kanade.tachiyomi.animeextension.all.polysub

import android.content.SharedPreferences
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderProfile
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderRegistry

object PolySubPreferences {
    const val KEY_UPLOADERS = "active_uploaders"
    const val KEY_CUSTOM_UPLOADERS = "custom_uploaders"
    const val KEY_REQUIRE_MULTISUB = "require_multisub"
    const val KEY_PREFERRED_QUALITY = "preferred_quality"
    const val KEY_PREFERRED_CODEC = "preferred_codec"
    const val KEY_LINK_TYPE = "torrent_link_type"
    const val KEY_SHOW_BATCHES = "show_batches"
    const val KEY_TITLE_LANG = "title_lang"
    const val KEY_NYAA_BASE_URL = "nyaa_base_url"

    const val DEFAULT_QUALITY = "1080"
    const val DEFAULT_CODEC = "HEVC"
    const val DEFAULT_LINK_TYPE = "magnet"
    const val DEFAULT_TITLE_LANG = "romaji"
    const val DEFAULT_NYAA_BASE_URL = "https://nyaa.si"

    fun activeUploaders(prefs: SharedPreferences): List<UploaderProfile> {
        val selected = prefs.getStringSet(KEY_UPLOADERS, UploaderRegistry.defaultEnabledIds)
            ?: UploaderRegistry.defaultEnabledIds
        val custom = prefs.getString(KEY_CUSTOM_UPLOADERS, "").orEmpty()
        return UploaderRegistry.resolveActiveUploaders(selected, custom)
    }

    fun requireMultiSub(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_REQUIRE_MULTISUB, true)

    fun preferredQuality(prefs: SharedPreferences): Int =
        prefs.getString(KEY_PREFERRED_QUALITY, DEFAULT_QUALITY)?.toIntOrNull() ?: 1080

    fun preferredCodec(prefs: SharedPreferences): String =
        prefs.getString(KEY_PREFERRED_CODEC, DEFAULT_CODEC) ?: DEFAULT_CODEC

    fun preferTorrentFile(prefs: SharedPreferences): Boolean =
        prefs.getString(KEY_LINK_TYPE, DEFAULT_LINK_TYPE) == "torrent"

    fun showBatches(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_SHOW_BATCHES, false)

    fun titleLang(prefs: SharedPreferences): String =
        prefs.getString(KEY_TITLE_LANG, DEFAULT_TITLE_LANG) ?: DEFAULT_TITLE_LANG

    fun nyaaBaseUrl(prefs: SharedPreferences): String =
        prefs.getString(KEY_NYAA_BASE_URL, DEFAULT_NYAA_BASE_URL)
            ?.trim()
            ?.trimEnd('/')
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?: DEFAULT_NYAA_BASE_URL
}
