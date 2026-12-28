package eu.kanade.tachiyomi.animeextension.all.polysub

import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.NyaaLookupMode
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UploaderRegistryTest {

    @Test
    fun `default enabled uploaders only includes Erai-raws`() {
        assertEquals(setOf("erai-raws"), UploaderRegistry.defaultEnabledIds)
        val active = UploaderRegistry.resolveActiveUploaders(UploaderRegistry.defaultEnabledIds, "")
        assertEquals(1, active.size)
        assertEquals("Erai-raws", active.first().displayName)
    }

    @Test
    fun `built-in uploaders include multiple multi-sub groups`() {
        val ids = UploaderRegistry.builtInProfiles.map { it.id }
        assertTrue("erai-raws" in ids)
        assertTrue("toonshub" in ids)
        assertTrue("varyg" in ids)
        assertTrue("dkb" in ids)
        assertTrue("judas" in ids)
        assertTrue("trix" in ids)
    }

    @Test
    fun `Erai-raws builds BY_USER rss and html urls`() {
        val rss = UploaderRegistry.ERAI_RAWS.buildRssUrl("https://nyaa.si", "Sousou no Frieren")
        assertTrue(rss.startsWith("https://nyaa.si/?page=rss&c=1_2&u=Erai-raws&q="))
        assertTrue(rss.contains("Sousou+no+Frieren"))

        val html = UploaderRegistry.ERAI_RAWS.buildHtmlSearchUrl("https://nyaa.si", "Frieren", page = 2)
        assertTrue(html.contains("u=Erai-raws"))
        assertTrue(html.contains("p=2"))
    }

    @Test
    fun `tag-based uploaders prefix query with group tag`() {
        val rss = UploaderRegistry.TOONSHUB.buildRssUrl("https://nyaa.si", "Psyren")
        assertFalse(rss.contains("&u="))
        assertTrue(rss.contains("q=%5BToonsHub%5D+Psyren"))
    }

    @Test
    fun `detects MultiSub and rejects non-MultiSub Erai-raws releases`() {
        val erai = UploaderRegistry.ERAI_RAWS
        assertTrue(erai.isMultiSub("[Erai-raws] Psyren - 10 [1080p CR WEBRip HEVC AAC][MultiSub][DA09A1D1]"))
        assertTrue(erai.isMultiSub("[Erai-raws] Ao no Hako - 18 (Repack) [1080p][HEVC][Multiple Subtitle]"))
        assertFalse(erai.isMultiSub("[Erai-raws] Meitantei Precure - 47 [720p CR WEB-DL AVC AAC][1A60BE68]"))
    }

    @Test
    fun `parses custom uploaders from user config`() {
        val config = """
            # comment line
            user:CustomSubber
            My Group=tag:[MyGroup]
            [AnotherTag], PlainUser
        """.trimIndent()

        val parsed = UploaderRegistry.parseCustomUploaders(config)
        assertEquals(4, parsed.size)

        assertEquals(NyaaLookupMode.BY_USER, parsed[0].lookupMode)
        assertEquals("CustomSubber", parsed[0].nyaaUser)

        assertEquals(NyaaLookupMode.BY_TAG_QUERY, parsed[1].lookupMode)
        assertEquals("My Group", parsed[1].displayName)
        assertEquals("[MyGroup]", parsed[1].queryPrefix)
        assertTrue(parsed[1].matchesReleaseGroup("[MyGroup] Anime - 01 [Multi-Subs]"))
        assertFalse(parsed[1].matchesReleaseGroup("[Other] Anime - 01 [Multi-Subs]"))

        assertEquals(NyaaLookupMode.BY_TAG_QUERY, parsed[2].lookupMode)
        assertEquals("[AnotherTag]", parsed[2].queryPrefix)

        assertEquals(NyaaLookupMode.BY_USER, parsed[3].lookupMode)
        assertEquals("PlainUser", parsed[3].nyaaUser)
    }
}
