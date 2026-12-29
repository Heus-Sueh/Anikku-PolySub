package eu.kanade.tachiyomi.animeextension.all.polysub

import android.content.SharedPreferences
import eu.kanade.tachiyomi.animeextension.all.polysub.provider.ProviderConfig
import eu.kanade.tachiyomi.animeextension.all.polysub.provider.ProviderRegistry
import eu.kanade.tachiyomi.animeextension.all.polysub.provider.TorrentProvider
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderProfile
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderRegistry

object PolySubPreferences {
    const val KEY_PROVIDERS = "active_providers"
    const val KEY_NEKOBT_SUB_LANG = "nekobt_sub_lang"
    const val KEY_NEKOBT_EXCLUDE_MTL = "nekobt_exclude_mtl"
    const val KEY_NEKOBT_EXCLUDE_HARDSUB = "nekobt_exclude_hardsub"

    const val KEY_UPLOADERS = "active_uploaders"
    const val KEY_CUSTOM_UPLOADERS = "custom_uploaders"
    const val KEY_REQUIRE_MULTISUB = "require_multisub"
    const val KEY_EXCLUDE_ERAI_RAWS = "exclude_erai_raws"
    const val KEY_PREFERRED_QUALITY = "preferred_quality"
    const val KEY_PREFERRED_CODEC = "preferred_codec"
    const val KEY_LINK_TYPE = "torrent_link_type"
    const val KEY_SHOW_BATCHES = "show_batches"
    const val KEY_TITLE_LANG = "title_lang"
    const val KEY_NYAA_BASE_URL = "nyaa_base_url"

    const val DEFAULT_QUALITY = "1080"
    const val DEFAULT_CODEC = "HEVC"
    const val DEFAULT_LINK_TYPE = "auto"
    const val DEFAULT_TITLE_LANG = "romaji"
    const val DEFAULT_NYAA_BASE_URL = "https://nyaa.si"

    fun activeProviders(prefs: SharedPreferences): List<TorrentProvider> {
        val selected = prefs.getStringSet(KEY_PROVIDERS, ProviderRegistry.defaultEnabledIds)
            ?: ProviderRegistry.defaultEnabledIds
        return ProviderRegistry.resolveActive(selected)
    }

    fun activeUploaders(prefs: SharedPreferences): List<UploaderProfile> {
        val selected = prefs.getStringSet(KEY_UPLOADERS, UploaderRegistry.defaultEnabledIds)
            ?: UploaderRegistry.defaultEnabledIds
        val custom = prefs.getString(KEY_CUSTOM_UPLOADERS, "").orEmpty()
        return UploaderRegistry.resolveActiveUploaders(selected, custom)
    }

    fun providerConfig(prefs: SharedPreferences): ProviderConfig = ProviderConfig(
        nyaaBaseUrl = nyaaBaseUrl(prefs),
        activeUploaders = activeUploaders(prefs),
        requireMultiSub = requireMultiSub(prefs),
        excludeEraiRaws = excludeEraiRaws(prefs),
        showBatches = showBatches(prefs),
        nekoBtSubLangFilter = nekoBtSubLang(prefs),
        nekoBtExcludeMtl = nekoBtExcludeMtl(prefs),
        nekoBtExcludeHardsub = nekoBtExcludeHardsub(prefs),
    )

    fun nekoBtSubLang(prefs: SharedPreferences): String =
        prefs.getString(KEY_NEKOBT_SUB_LANG, ProviderConfig.SUB_LANG_MULTISUB)
            ?: ProviderConfig.SUB_LANG_MULTISUB

    fun nekoBtExcludeMtl(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_NEKOBT_EXCLUDE_MTL, true)

    fun nekoBtExcludeHardsub(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_NEKOBT_EXCLUDE_HARDSUB, true)

    fun requireMultiSub(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_REQUIRE_MULTISUB, true)

    fun excludeEraiRaws(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_EXCLUDE_ERAI_RAWS, false)

    fun preferredQuality(prefs: SharedPreferences): Int =
        prefs.getString(KEY_PREFERRED_QUALITY, DEFAULT_QUALITY)?.toIntOrNull() ?: 1080

    fun preferredCodec(prefs: SharedPreferences): String =
        prefs.getString(KEY_PREFERRED_CODEC, DEFAULT_CODEC) ?: DEFAULT_CODEC

    fun preferTorrentFile(prefs: SharedPreferences): Boolean {
        val mode = prefs.getString(KEY_LINK_TYPE, DEFAULT_LINK_TYPE) ?: DEFAULT_LINK_TYPE
        return mode == "auto" || mode == "torrent"
    }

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
