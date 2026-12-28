package eu.kanade.tachiyomi.animeextension.all.polysub

import eu.kanade.tachiyomi.animeextension.all.polysub.parser.NyaaItem
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.ReleaseParser
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.TitleMatcher
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderProfile
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleMatcherTest {

    private fun release(title: String, uploader: UploaderProfile = UploaderRegistry.ERAI_RAWS) =
        ReleaseParser.parse(
            NyaaItem(
                title = title,
                torrentUrl = "",
                viewUrl = "",
                pubDateEpochMs = 0L,
                seeders = 10,
                leechers = 1,
                downloads = 50,
                infoHash = "0123456789abcdef0123456789abcdef01234567",
                size = "300 MiB",
            ),
            uploader,
        )

    @Test
    fun `separates Season 1 and Season 2 strictly`() {
        val s2Release = release("[Erai-raws] Sousou no Frieren 2nd Season - 10 [1080p CR WEBRip HEVC AAC][MultiSub][8DF1FC34]")
        val s1Release = release("[Erai-raws] Sousou no Frieren - 10 [1080p][HEVC][Multiple Subtitle]")

        val s2Candidates = listOf("Sousou no Frieren 2nd Season", "Frieren: Beyond Journey's End Season 2")
        val s1Candidates = listOf("Sousou no Frieren", "Frieren: Beyond Journey's End")

        assertTrue(TitleMatcher.matchesAnime(s2Release, s2Candidates))
        assertFalse(TitleMatcher.matchesAnime(s1Release, s2Candidates))

        assertTrue(TitleMatcher.matchesAnime(s1Release, s1Candidates))
        assertFalse(TitleMatcher.matchesAnime(s2Release, s1Candidates))
    }

    @Test
    fun `matches VARYG and ToonsHub English titles with Romaji in parentheses`() {
        val varygS2 = release(
            "Blue Box S02 1080p NF MULTi WEB-DL DDP5.1 H.264-VARYG (Ao no Hako, Multi-Audio, Multi-Subs, Batch)",
            UploaderRegistry.VARYG,
        )
        val candidates = listOf("Ao no Hako Season 2", "Blue Box Season 2")
        assertTrue(TitleMatcher.matchesAnime(varygS2, candidates))
    }

    @Test
    fun `normalizes Cyrillic lookalike letters in Judas and ToonsHub releases`() {
        val judas = release(
            "[Judas] PSYЯEN (PSYREN) - S01E10 [1080p][HEVC x265 10bit][Multi-Subs] (Weekly)",
            UploaderRegistry.JUDAS,
        )
        assertTrue(TitleMatcher.matchesAnime(judas, listOf("Psyren")))
    }

    @Test
    fun `builds uploader-appropriate search queries`() {
        val eraiQueries = TitleMatcher.buildSearchQueries(
            romajiTitle = "Ao no Hako Season 2",
            englishTitle = "Blue Box Season 2",
            synonyms = listOf("Ao no Hako 2nd Season"),
            uploader = UploaderRegistry.ERAI_RAWS,
        )
        assertTrue(eraiQueries.first().startsWith("Ao no Hako"))

        val varygQueries = TitleMatcher.buildSearchQueries(
            romajiTitle = "Ao no Hako Season 2",
            englishTitle = "Blue Box Season 2",
            synonyms = emptyList(),
            uploader = UploaderRegistry.VARYG,
        )
        assertTrue(varygQueries.first().startsWith("Blue Box"))
    }
}
