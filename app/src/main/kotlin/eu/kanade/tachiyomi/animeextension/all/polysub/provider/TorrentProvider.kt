package eu.kanade.tachiyomi.animeextension.all.polysub.provider

import eu.kanade.tachiyomi.animeextension.all.polysub.parser.ParsedRelease
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderProfile
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderRegistry
import kotlinx.serialization.json.Json
import okhttp3.Headers
import okhttp3.OkHttpClient

data class ProviderConfig(
    val nyaaBaseUrl: String = "https://nyaa.si",
    val activeUploaders: List<UploaderProfile> = emptyList(),
    val requireMultiSub: Boolean = true,
    val excludeEraiRaws: Boolean = false,
    val showBatches: Boolean = false,
    val nekoBtSubLangFilter: String = SUB_LANG_MULTISUB,
    val nekoBtExcludeMtl: Boolean = true,
    val nekoBtExcludeHardsub: Boolean = true,
) {
    fun effectiveNyaaUploaders(): List<UploaderProfile> {
        if (!excludeEraiRaws) return activeUploaders
        val filtered = activeUploaders.filterNot { it.id == UploaderRegistry.ERAI_RAWS.id }
        return filtered.ifEmpty { UploaderRegistry.nonEraiFallbackProfiles }
    }
    companion object {
        const val SUB_LANG_MULTISUB = "multisub"
        const val SUB_LANG_PT_BR = "pt-br"
        const val SUB_LANG_EN = "en"
        const val SUB_LANG_ES = "es"
        const val SUB_LANG_ANY = "any"
    }
}

data class AnimeQueryContext(
    val aniListId: Int? = null,
    val romajiTitle: String? = null,
    val englishTitle: String? = null,
    val synonyms: List<String> = emptyList(),
) {
    fun candidateTitles(): List<String> = buildList {
        romajiTitle?.takeIf { it.isNotBlank() }?.let(::add)
        englishTitle?.takeIf { it.isNotBlank() }?.let(::add)
        synonyms.filter { it.isNotBlank() }.forEach(::add)
    }.distinct()
}

interface TorrentProvider {
    val id: String
    val displayName: String
    val enabledByDefault: Boolean

    fun fetchLatest(
        client: OkHttpClient,
        headers: Headers,
        json: Json,
        config: ProviderConfig,
        page: Int = 1,
    ): List<ParsedRelease>

    fun searchForAnime(
        client: OkHttpClient,
        headers: Headers,
        json: Json,
        config: ProviderConfig,
        anime: AnimeQueryContext,
    ): List<ParsedRelease>
}

object ProviderRegistry {
    const val ID_NYAA = "nyaa"
    const val ID_NEKOBT = "nekobt"
    const val ID_TOKYOTOSHO = "tokyotosho"
    const val ID_SEADEX = "seadex"

    val allProviders: List<TorrentProvider> = listOf(
        NyaaProvider,
        NekoBtProvider,
        TokyoToshoProvider,
        SeaDexProvider,
    )

    val defaultEnabledIds: Set<String> = allProviders
        .filter { it.enabledByDefault }
        .map { it.id }
        .toSet()

    fun resolveActive(selectedIds: Set<String>): List<TorrentProvider> {
        val active = allProviders.filter { it.id in selectedIds }
        return active.ifEmpty { listOf(NyaaProvider) }
    }
}

/**
 * Deduplicates releases returned across multiple providers (Nyaa, nekoBT, TokyoTosho, SeaDex)
 * using canonical 40-char lowercase hex infoHash (+ fileIndex for multi-file packs), while
 * merging the richest metadata from each provider (highest seeders, structured subLanguages,
 * magnet + torrent links, and SeaDex curated badges).
 */
object TorrentAggregator {

    fun deduplicateAndMerge(
        releases: List<ParsedRelease>,
        excludeEraiRaws: Boolean = false,
    ): List<ParsedRelease> {
        if (releases.isEmpty()) return emptyList()

        val filtered = if (excludeEraiRaws) {
            releases.filterNot {
                UploaderRegistry.isEraiRaws(it.uploaderId, it.uploaderName, it.rawTitle)
            }
        } else {
            releases
        }

        val merged = LinkedHashMap<String, ParsedRelease>(filtered.size)
        for (incoming in filtered) {
            val key = incoming.dedupKey()
            val existing = merged[key]
            if (existing == null) {
                merged[key] = incoming
            } else {
                merged[key] = mergePair(existing, incoming)
            }
        }
        return merged.values.toList()
    }

    private fun mergePair(existing: ParsedRelease, incoming: ParsedRelease): ParsedRelease {
        val combinedProviders = listOf(existing.providerName, incoming.providerName)
            .flatMap { it.split("+") }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString("+")

        val mergedSubs = (existing.subLanguages + incoming.subLanguages)
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()

        val mergedAudios = (existing.audioLanguages + incoming.audioLanguages)
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()

        val bestSeeders = maxOf(existing.nyaaItem.seeders, incoming.nyaaItem.seeders)
        val bestPubDate = maxOf(existing.nyaaItem.pubDateEpochMs, incoming.nyaaItem.pubDateEpochMs)
        val bestTorrentUrl = existing.nyaaItem.torrentUrl.ifBlank { incoming.nyaaItem.torrentUrl }
        val bestMagnet = existing.nyaaItem.magnetUrl?.takeIf { it.isNotBlank() }
            ?: incoming.nyaaItem.magnetUrl?.takeIf { it.isNotBlank() }
        val bestSize = existing.nyaaItem.size.ifBlank { incoming.nyaaItem.size }
        val canonicalHash = existing.canonicalHash.ifEmpty { incoming.canonicalHash }

        // Prefer concrete uploader names over generic fallback labels
        val betterUploaderName = if (existing.uploaderId == "generic" && incoming.uploaderId != "generic") {
            incoming.uploaderName
        } else {
            existing.uploaderName
        }
        val betterUploaderId = if (existing.uploaderId == "generic" && incoming.uploaderId != "generic") {
            incoming.uploaderId
        } else {
            existing.uploaderId
        }

        return existing.copy(
            providerName = combinedProviders,
            uploaderId = betterUploaderId,
            uploaderName = betterUploaderName,
            isMultiSub = existing.isMultiSub || incoming.isMultiSub || mergedSubs.size >= 2,
            resolution = existing.resolution ?: incoming.resolution,
            codec = existing.codec ?: incoming.codec,
            sourceTag = existing.sourceTag ?: incoming.sourceTag,
            audioTag = existing.audioTag ?: incoming.audioTag,
            isRepackOrV2 = existing.isRepackOrV2 || incoming.isRepackOrV2,
            subLanguages = mergedSubs,
            audioLanguages = mergedAudios,
            isSeaDexBest = existing.isSeaDexBest || incoming.isSeaDexBest,
            isDualAudio = existing.isDualAudio || incoming.isDualAudio,
            nyaaItem = existing.nyaaItem.copy(
                torrentUrl = bestTorrentUrl,
                magnetUrl = bestMagnet,
                infoHash = canonicalHash,
                seeders = bestSeeders,
                pubDateEpochMs = bestPubDate,
                size = bestSize,
            ),
        )
    }
}
