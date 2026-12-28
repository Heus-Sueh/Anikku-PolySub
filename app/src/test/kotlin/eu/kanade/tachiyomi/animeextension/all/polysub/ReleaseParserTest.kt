package eu.kanade.tachiyomi.animeextension.all.polysub

import eu.kanade.tachiyomi.animeextension.all.polysub.parser.NyaaItem
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.ReleaseParser
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderProfile
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseParserTest {

    private fun parse(title: String, uploader: UploaderProfile = UploaderRegistry.ERAI_RAWS) =
        ReleaseParser.parse(
            NyaaItem(
                title = title,
                torrentUrl = "https://nyaa.si/download/1.torrent",
                viewUrl = "https://nyaa.si/view/1",
                pubDateEpochMs = 1_700_000_000_000L,
                seeders = 100,
                leechers = 10,
                downloads = 200,
                infoHash = "e36ead745089d97608c327d38f0bcf7e3974b266",
                size = "431.0 MiB",
            ),
            uploader,
        )

    @Test
    fun `parses modern Erai-raws MultiSub episode`() {
        val parsed = parse("[Erai-raws] Psyren - 10 [1080p CR WEBRip HEVC AAC][MultiSub][DA09A1D1]")
        assertEquals("Psyren", parsed.seriesTitle)
        assertEquals(10f, parsed.episodeNumber)
        assertNull(parsed.seasonNumber)
        assertEquals(1080, parsed.resolution)
        assertEquals("HEVC", parsed.codec)
        assertEquals("CR", parsed.sourceTag)
        assertTrue(parsed.isMultiSub)
        assertFalse(parsed.isBatch)
        assertEquals("ep:10", parsed.episodeGroupKey())
    }

    @Test
    fun `parses legacy Erai-raws Multiple Subtitle repack`() {
        val parsed = parse("[Erai-raws] Ao no Hako - 18 (Repack) [1080p][HEVC][Multiple Subtitle]")
        assertEquals("Ao no Hako", parsed.seriesTitle)
        assertEquals(18f, parsed.episodeNumber)
        assertTrue(parsed.isMultiSub)
        assertTrue(parsed.isRepackOrV2)
        assertEquals(1080, parsed.resolution)
        assertEquals("HEVC", parsed.codec)
    }

    @Test
    fun `parses Erai-raws batch release`() {
        val parsed = parse("[Erai-raws] Fool Night - 01 ~ 12 [1080p NF WEB-DL HEVC EAC3][MultiSub] [BATCH]")
        assertEquals("Fool Night", parsed.seriesTitle)
        assertEquals(1f, parsed.episodeNumber)
        assertEquals(12f, parsed.episodeEnd)
        assertTrue(parsed.isBatch)
        assertTrue(parsed.isMultiSub)
        assertEquals("batch:1-12", parsed.episodeGroupKey())
    }

    @Test
    fun `parses half episode and v2`() {
        val parsed = parse("[Erai-raws] Some Anime - 12.5v2 [720p CR WEB-DL AVC AAC][MultiSub][ABCDEF01]")
        assertEquals("Some Anime", parsed.seriesTitle)
        assertEquals(12.5f, parsed.episodeNumber)
        assertTrue(parsed.isRepackOrV2)
        assertEquals(720, parsed.resolution)
        assertEquals("AVC", parsed.codec)
        assertEquals("ep:12.5", parsed.episodeGroupKey())
    }

    @Test
    fun `groups same episode across Erai-raws, ToonsHub, VARYG, DKB, and Judas`() {
        val erai = parse(
            "[Erai-raws] Psyren - 10 [1080p CR WEBRip HEVC AAC][MultiSub][DA09A1D1]",
            UploaderRegistry.ERAI_RAWS,
        )
        val toons = parse(
            "[ToonsHub] PSYREN S01E10 1080p CR WEB-DL AAC2.0 H.264 (PSYЯEN, Multi-Subs)",
            UploaderRegistry.TOONSHUB,
        )
        val varyg = parse(
            "PSYREN S01E10 1080p CR WEB-DL AAC2.0 H.264-VARYG (PSYЯEN, Multi-Subs)",
            UploaderRegistry.VARYG,
        )
        val dkb = parse(
            "[DKB] Psyren - S01E10 [1080p][HEVC x265 10bit][Multi-Subs][weekly]",
            UploaderRegistry.DKB,
        )
        val judas = parse(
            "[Judas] PSYЯEN (PSYREN) - S01E10 [1080p][HEVC x265 10bit][Multi-Subs] (Weekly)",
            UploaderRegistry.JUDAS,
        )

        val keys = listOf(erai, toons, varyg, dkb, judas).map { it.episodeGroupKey() }.toSet()
        assertEquals(setOf("ep:10"), keys)
        assertTrue(listOf(erai, toons, varyg, dkb, judas).all { it.isMultiSub })
    }

    @Test
    fun `parses Trix AV1 batch release`() {
        val trix = parse(
            "[Trix] Blue Box S02 (Batch) 1080p NF WEB-DL Opus2.0 AV1 (Multi-Audio / Dual-Audio, Multi-Subs) (Ao no Hako) Season S2",
            UploaderRegistry.TRIX,
        )
        assertEquals("Blue Box", trix.seriesTitle)
        assertEquals(2, trix.seasonNumber)
        assertTrue(trix.isBatch)
        assertTrue(trix.isMultiSub)
        assertEquals(1080, trix.resolution)
        assertEquals("AV1", trix.codec)
    }
}
