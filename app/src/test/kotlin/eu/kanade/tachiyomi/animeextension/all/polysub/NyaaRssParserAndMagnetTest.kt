package eu.kanade.tachiyomi.animeextension.all.polysub

import eu.kanade.tachiyomi.animeextension.all.polysub.parser.MagnetBuilder
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.NyaaRssParser
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.TorrentOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NyaaRssParserAndMagnetTest {

    @Test
    fun `parses real Nyaa RSS XML item`() {
        val xml = """
            <rss xmlns:atom="http://www.w3.org/2005/Atom" xmlns:nyaa="https://nyaa.si/xmlns/nyaa" version="2.0">
              <channel>
                <item>
                  <title>[Erai-raws] Psyren - 10 [1080p CR WEBRip HEVC AAC][MultiSub][DA09A1D1]</title>
                  <link>https://nyaa.si/download/2202184.torrent</link>
                  <guid isPermaLink="true">https://nyaa.si/view/2202184</guid>
                  <pubDate>Mon, 28 Dec 2026 20:53:40 -0000</pubDate>
                  <nyaa:seeders>157</nyaa:seeders>
                  <nyaa:leechers>17</nyaa:leechers>
                  <nyaa:downloads>289</nyaa:downloads>
                  <nyaa:infoHash>E36EAD745089D97608C327D38F0BCF7E3974B266</nyaa:infoHash>
                  <nyaa:size>431.0 MiB</nyaa:size>
                  <nyaa:trusted>Yes</nyaa:trusted>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val items = NyaaRssParser.parseRss(xml)
        assertEquals(1, items.size)
        val item = items.first()
        assertEquals("[Erai-raws] Psyren - 10 [1080p CR WEBRip HEVC AAC][MultiSub][DA09A1D1]", item.title)
        assertEquals("https://nyaa.si/download/2202184.torrent", item.torrentUrl)
        assertEquals("e36ead745089d97608c327d38f0bcf7e3974b266", item.infoHash)
        assertEquals(157, item.seeders)
        assertEquals("431.0 MiB", item.size)
        assertTrue(item.trusted)
        assertTrue(item.pubDateEpochMs > 0L)
    }

    @Test
    fun `parses Nyaa HTML listing and pagination`() {
        val html = """
            <html><body>
              <table class="torrent-list"><tbody>
                <tr class="success">
                  <td>cat</td>
                  <td><a href="/view/2202184" title="[Erai-raws] Psyren - 10 [1080p CR WEBRip HEVC AAC][MultiSub][DA09A1D1]">[Erai-raws] Psyren - 10</a></td>
                  <td>
                    <a href="/download/2202184.torrent">dl</a>
                    <a href="magnet:?xt=urn:btih:e36ead745089d97608c327d38f0bcf7e3974b266&amp;dn=Psyren">mag</a>
                  </td>
                  <td>431.0 MiB</td>
                  <td data-timestamp="1798491220">2026-12-28 20:53</td>
                  <td>157</td>
                  <td>17</td>
                  <td>289</td>
                </tr>
              </tbody></table>
              <ul class="pagination"><li class="next"><a href="?p=2">Next</a></li></ul>
            </body></html>
        """.trimIndent()

        val items = NyaaRssParser.parseHtml(html, "https://nyaa.si")
        assertEquals(1, items.size)
        assertEquals("https://nyaa.si/download/2202184.torrent", items.first().torrentUrl)
        assertEquals("e36ead745089d97608c327d38f0bcf7e3974b266", items.first().infoHash)
        assertEquals(1798491220_000L, items.first().pubDateEpochMs)
        assertTrue(NyaaRssParser.hasNextHtmlPage(html))
        assertFalse(NyaaRssParser.hasNextHtmlPage("<ul class=\"pagination\"><li class=\"next disabled\"></li></ul>"))
    }

    @Test
    fun `builds magnet link and readable video label`() {
        val option = TorrentOption(
            uploaderId = "erai-raws",
            uploaderName = "Erai-raws",
            rawTitle = "[Erai-raws] Psyren - 10 [1080p CR WEBRip HEVC AAC][MultiSub][DA09A1D1]",
            infoHash = "e36ead745089d97608c327d38f0bcf7e3974b266",
            torrentUrl = "https://nyaa.si/download/2202184.torrent",
            resolution = 1080,
            codec = "HEVC",
            sourceTag = "CR",
            size = "431.0 MiB",
            seeders = 157,
        )

        val magnet = MagnetBuilder.resolveVideoUrl(option, preferTorrentFile = false)
        assertTrue(magnet.startsWith("magnet:?xt=urn:btih:e36ead745089d97608c327d38f0bcf7e3974b266"))
        assertTrue(magnet.contains("&tr="))

        val torrentFile = MagnetBuilder.resolveVideoUrl(option, preferTorrentFile = true)
        assertEquals("https://nyaa.si/download/2202184.torrent", torrentFile)

        val label = MagnetBuilder.formatVideoLabel(option)
        assertEquals("[Nyaa · Erai-raws] 1080p HEVC CR • 431.0 MiB • S:157", label)
    }
}
