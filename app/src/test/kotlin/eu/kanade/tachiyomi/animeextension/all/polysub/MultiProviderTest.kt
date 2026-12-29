package eu.kanade.tachiyomi.animeextension.all.polysub

import eu.kanade.tachiyomi.animeextension.all.polysub.parser.InfoHashNormalizer
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.MagnetBuilder
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.NyaaItem
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.ReleaseParser
import eu.kanade.tachiyomi.animeextension.all.polysub.parser.TorrentOption
import eu.kanade.tachiyomi.animeextension.all.polysub.provider.NekoBtProvider
import eu.kanade.tachiyomi.animeextension.all.polysub.provider.ProviderConfig
import eu.kanade.tachiyomi.animeextension.all.polysub.provider.ProviderRegistry
import eu.kanade.tachiyomi.animeextension.all.polysub.provider.SeaDexProvider
import eu.kanade.tachiyomi.animeextension.all.polysub.provider.TokyoToshoProvider
import eu.kanade.tachiyomi.animeextension.all.polysub.provider.TorrentAggregator
import eu.kanade.tachiyomi.animeextension.all.polysub.uploader.UploaderRegistry
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiProviderTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Test
    fun `normalizes TokyoTosho Base32 infoHash to exact Nyaa lowercase hex`() {
        // Real Psyren Ep 10 720p release observed on both Nyaa (hex) and TokyoTosho (Base32)
        val nyaaHex = "d7dbad1a2abfce7b6c783df2802a268189366931"
        val tokyoToshoBase32 = "27N22GRKX7HHW3DYHXZIAKRGQGETM2JR"

        assertEquals(nyaaHex, InfoHashNormalizer.normalize(tokyoToshoBase32))
        assertEquals(nyaaHex, InfoHashNormalizer.normalize(nyaaHex.uppercase()))
        assertEquals("", InfoHashNormalizer.normalize("<redacted>"))
        assertFalse(InfoHashNormalizer.isValid("<redacted>"))
    }

    @Test
    fun `nekoBT parses structured sub_lang and filters MTL, hardsub, and language`() {
        val sampleJson = """
            {
              "error": false,
              "data": {
                "results": [
                  {
                    "id": "16077214936840",
                    "uploaded_at": 1798491220847,
                    "title": "[Erai-raws] Psyren - 10 [1080p CR WEBRip HEVC AAC][MultiSub][DA09A1D1]",
                    "infohash": "e36ead745089d97608c327d38f0bcf7e3974b266",
                    "magnet": "magnet:?xt=urn:btih:e36ead745089d97608c327d38f0bcf7e3974b266&dn=Psyren",
                    "filesize": "451977220",
                    "hardsub": false,
                    "mtl": false,
                    "batch": false,
                    "audio_lang": "ja",
                    "sub_lang": "en,pt-br,es-419,fr-fr",
                    "fsub_lang": "",
                    "seeders": "83",
                    "uploader": {"display_name": "Erai-raws"},
                    "groups": [{"display_name": "Erai-raws"}]
                  },
                  {
                    "id": "2",
                    "title": "[BadMTL] Psyren - 10 [1080p][MultiSub]",
                    "infohash": "1111111111111111111111111111111111111111",
                    "filesize": "300000000",
                    "hardsub": false,
                    "mtl": true,
                    "sub_lang": "en,pt-br",
                    "seeders": "10"
                  },
                  {
                    "id": "3",
                    "title": "[HardSubGroup] Psyren - 10 [1080p]",
                    "infohash": "2222222222222222222222222222222222222222",
                    "filesize": "300000000",
                    "hardsub": true,
                    "mtl": false,
                    "sub_lang": "pt-br",
                    "seeders": "5"
                  },
                  {
                    "id": "4",
                    "title": "[PolishOnly] Psyren - S01E10 [1080p]",
                    "infohash": "3333333333333333333333333333333333333333",
                    "filesize": "300000000",
                    "hardsub": false,
                    "mtl": false,
                    "sub_lang": "",
                    "fsub_lang": "pl",
                    "seeders": "15"
                  }
                ]
              }
            }
        """.trimIndent()

        val ptBrConfig = ProviderConfig(
            nekoBtSubLangFilter = ProviderConfig.SUB_LANG_PT_BR,
            nekoBtExcludeMtl = true,
            nekoBtExcludeHardsub = true,
        )
        val results = NekoBtProvider.parseResponse(sampleJson, json, ptBrConfig)
        assertEquals(1, results.size)
        val first = results.first()
        assertEquals("nekobt", first.providerId)
        assertEquals("Erai-raws", first.uploaderName)
        assertEquals(10f, first.episodeNumber)
        assertEquals(83, first.nyaaItem.seeders)
        assertTrue("pt-br" in first.subLanguages)
        assertEquals("431.0 MiB", first.nyaaItem.size)
    }

    @Test
    fun `TokyoTosho parses RSS and normalizes Base32 magnet infoHash`() {
        val rss = """
            <rss version="2.0"><channel>
              <item>
                <title>[Erai-raws] Psyren - 10 [720p CR WEB-DL AVC AAC][MultiSub][0BD0C97D].mkv</title>
                <link><![CDATA[https://nyaa.si/download/2202074.torrent]]></link>
                <description><![CDATA[<a href="https://nyaa.si/download/2202074.torrent">Torrent Link</a><br />
                <a href="magnet:?xt=urn:btih:27N22GRKX7HHW3DYHXZIAKRGQGETM2JR&tr=http://nyaa.tracker.wf:7777/announce">Magnet Link</a><br />
                Size: 411.26MB<br />]]></description>
                <pubDate>Mon, 28 Dec 2026 18:15:18 GMT</pubDate>
              </item>
            </channel></rss>
        """.trimIndent()

        val releases = TokyoToshoProvider.parseRss(rss, ProviderConfig(requireMultiSub = true))
        assertEquals(1, releases.size)
        val rel = releases.first()
        assertEquals("tokyotosho", rel.providerId)
        assertEquals("d7dbad1a2abfce7b6c783df2802a268189366931", rel.canonicalHash)
        assertEquals(10f, rel.episodeNumber)
        assertEquals(720, rel.resolution)
        assertEquals("411.26MB", rel.nyaaItem.size)
    }

    @Test
    fun `SeaDex filters redacted private trackers and maps multi-file episodes with trailing index`() {
        val seaDexJson = """
            {
              "items": [
                {
                  "alID": 116589,
                  "expand": {
                    "trs": [
                      {
                        "infoHash": "f5b708c6cdad4c378309f4f81c7044a90c7c5b60",
                        "releaseGroup": "koala",
                        "dualAudio": true,
                        "isBest": true,
                        "tracker": "Nyaa",
                        "url": "https://nyaa.si/view/1895730",
                        "files": [
                          {"length": 2118286545, "name": "86.Eighty.Six.S01E01.REPACK.1080p.Blu-ray.Opus2.0.x265-koala.mkv"},
                          {"length": 120000000, "name": "86.Eighty.Six.NCOP1.1080p.Blu-ray.mkv"},
                          {"length": 2160184632, "name": "86.Eighty.Six.S01E02.REPACK.1080p.Blu-ray.Opus2.0.x265-koala.mkv"}
                        ]
                      },
                      {
                        "infoHash": "<redacted>",
                        "releaseGroup": "koala",
                        "dualAudio": true,
                        "isBest": true,
                        "tracker": "AB",
                        "url": "/torrents.php?id=70543",
                        "files": [
                          {"length": 2118286545, "name": "86.Eighty.Six.S01E01.mkv"}
                        ]
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val releases = SeaDexProvider.parseResponse(seaDexJson, json, "86")
        assertEquals(2, releases.size)
        assertEquals(1f, releases[0].episodeNumber)
        assertEquals(1, releases[0].fileIndex)
        assertTrue(releases[0].isSeaDexBest)
        assertTrue(releases[0].isDualAudio)
        assertEquals(1080, releases[0].resolution)
        assertEquals("HEVC", releases[0].codec)

        // NCOP1 at index 2 was skipped, so S01E02 retains its real torrent fileIndex = 3
        assertEquals(2f, releases[1].episodeNumber)
        assertEquals(3, releases[1].fileIndex)

        val option = TorrentOption(
            providerId = "seadex",
            providerName = "SeaDex",
            uploaderId = "seadex-koala",
            uploaderName = "koala",
            rawTitle = releases[1].rawTitle,
            infoHash = releases[1].canonicalHash,
            torrentUrl = "",
            resolution = 1080,
            codec = "HEVC",
            fileIndex = releases[1].fileIndex,
            isSeaDexBest = true,
            isDualAudio = true,
        )
        val magnet = MagnetBuilder.resolveVideoUrl(option, preferTorrentFile = true)
        assertTrue(magnet.endsWith("&index=3"))
        assertTrue(MagnetBuilder.formatVideoLabel(option).contains("★Best"))
        assertTrue(MagnetBuilder.formatVideoLabel(option).contains("Dual-Audio"))
    }

    @Test
    fun `deduplicates identical torrent across Nyaa, nekoBT, and TokyoTosho while merging richest metadata`() {
        val hash = "d7dbad1a2abfce7b6c783df2802a268189366931"

        val fromNyaa = ReleaseParser.parse(
            NyaaItem(
                title = "[Erai-raws] Psyren - 10 [720p CR WEB-DL AVC AAC][MultiSub][0BD0C97D]",
                torrentUrl = "https://nyaa.si/download/2202074.torrent",
                viewUrl = "https://nyaa.si/view/2202074",
                pubDateEpochMs = 1798491220000L,
                seeders = 145,
                leechers = 10,
                downloads = 500,
                infoHash = hash,
                size = "411.3 MiB",
            ),
            UploaderRegistry.ERAI_RAWS,
            providerId = ProviderRegistry.ID_NYAA,
            providerName = "Nyaa",
        )

        val fromNeko = fromNyaa.copy(
            providerId = ProviderRegistry.ID_NEKOBT,
            providerName = "nekoBT",
            subLanguages = listOf("en", "pt-br", "es-419"),
            nyaaItem = fromNyaa.nyaaItem.copy(
                torrentUrl = "",
                magnetUrl = "magnet:?xt=urn:btih:$hash&dn=Psyren",
                seeders = 90,
            ),
        )

        val fromTokyo = TokyoToshoProvider.parseRss(
            """
            <rss version="2.0"><channel><item>
              <title>[Erai-raws] Psyren - 10 [720p CR WEB-DL AVC AAC][MultiSub][0BD0C97D].mkv</title>
              <link><![CDATA[https://nyaa.si/download/2202074.torrent]]></link>
              <description><![CDATA[<a href="magnet:?xt=urn:btih:27N22GRKX7HHW3DYHXZIAKRGQGETM2JR">Magnet</a> Size: 411.26MB]]></description>
            </item></channel></rss>
            """.trimIndent(),
            ProviderConfig(requireMultiSub = true),
        ).first()

        val merged = TorrentAggregator.deduplicateAndMerge(listOf(fromNyaa, fromNeko, fromTokyo))
        assertEquals(1, merged.size)

        val item = merged.first()
        assertEquals("Nyaa+nekoBT+TokyoTosho", item.providerName)
        assertEquals(145, item.nyaaItem.seeders)
        assertEquals("https://nyaa.si/download/2202074.torrent", item.nyaaItem.torrentUrl)
        assertTrue(item.nyaaItem.magnetUrl?.startsWith("magnet:") == true)
        assertEquals(listOf("en", "pt-br", "es-419"), item.subLanguages)
    }
}
