package eu.kanade.tachiyomi.animeextension.all.polysub.parser

import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Parses Nyaa.si RSS XML and HTML listing pages into [NyaaItem] entries.
 */
object NyaaRssParser {

    private val RSS_DATE_FORMAT = ThreadLocal.withInitial {
        SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.ENGLISH).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }

    private val HTML_DATE_FORMAT = ThreadLocal.withInitial {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ENGLISH).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }

    private val INFO_HASH_REGEX = Regex("""(?i)xt=urn:btih:([a-f0-9]{40}|[a-z2-7]{32})""")

    fun parseRss(xml: String): List<NyaaItem> {
        if (xml.isBlank()) return emptyList()
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        return doc.select("item").mapNotNull { item ->
            val title = item.selectFirst("title")?.text()?.trim().orEmpty()
            if (title.isEmpty()) return@mapNotNull null

            val torrentUrl = item.selectFirst("link")?.text()?.trim().orEmpty()
            val viewUrl = item.selectFirst("guid")?.text()?.trim().orEmpty()
            val pubDateRaw = item.selectFirst("pubDate")?.text()?.trim().orEmpty()
            val seeders = item.selectFirst("nyaa|seeders")?.text()?.trim()?.toIntOrNull() ?: 0
            val leechers = item.selectFirst("nyaa|leechers")?.text()?.trim()?.toIntOrNull() ?: 0
            val downloads = item.selectFirst("nyaa|downloads")?.text()?.trim()?.toIntOrNull() ?: 0
            val infoHash = item.selectFirst("nyaa|infoHash")?.text()?.trim().orEmpty()
            val size = item.selectFirst("nyaa|size")?.text()?.trim().orEmpty()
            val trusted = item.selectFirst("nyaa|trusted")?.text()?.trim().equals("Yes", ignoreCase = true)

            if (infoHash.isEmpty() && torrentUrl.isEmpty()) return@mapNotNull null

            NyaaItem(
                title = title,
                torrentUrl = torrentUrl,
                viewUrl = viewUrl,
                pubDateEpochMs = parseRssDate(pubDateRaw),
                seeders = seeders,
                leechers = leechers,
                downloads = downloads,
                infoHash = infoHash.lowercase(Locale.ROOT),
                size = size,
                magnetUrl = null,
                trusted = trusted,
            )
        }
    }

    /**
     * Parses a Nyaa.si HTML table listing page (used for pagination beyond the 75-item RSS cap).
     */
    fun parseHtml(html: String, baseUrl: String): List<NyaaItem> {
        if (html.isBlank()) return emptyList()
        val cleanBase = baseUrl.trimEnd('/')
        val doc = Jsoup.parse(html, cleanBase)

        return doc.select("table.torrent-list tbody tr").mapNotNull { row ->
            val cols = row.select("td")
            if (cols.size < 8) return@mapNotNull null

            val titleLink = cols[1].select("a[href^=/view/]").lastOrNull() ?: return@mapNotNull null
            val title = titleLink.attr("title").ifBlank { titleLink.text() }.trim()
            if (title.isEmpty()) return@mapNotNull null

            val viewHref = titleLink.attr("href")
            val viewUrl = if (viewHref.startsWith("http")) viewHref else "$cleanBase$viewHref"

            val torrentHref = cols[2].selectFirst("a[href$=.torrent]")?.attr("href").orEmpty()
            val torrentUrl = when {
                torrentHref.isEmpty() -> ""
                torrentHref.startsWith("http") -> torrentHref
                else -> "$cleanBase$torrentHref"
            }

            val magnetUrl = cols[2].selectFirst("a[href^=magnet:]")?.attr("href")?.takeIf { it.isNotBlank() }
            val infoHash = magnetUrl
                ?.let { INFO_HASH_REGEX.find(it)?.groupValues?.get(1)?.lowercase(Locale.ROOT) }
                .orEmpty()

            if (infoHash.isEmpty() && torrentUrl.isEmpty()) return@mapNotNull null

            val size = cols[3].text().trim()
            val timestampAttr = cols[4].attr("data-timestamp").toLongOrNull()
            val pubDateEpochMs = if (timestampAttr != null) {
                timestampAttr * 1000L
            } else {
                parseHtmlDate(cols[4].text().trim())
            }
            val seeders = cols[5].text().trim().toIntOrNull() ?: 0
            val leechers = cols[6].text().trim().toIntOrNull() ?: 0
            val downloads = cols[7].text().trim().toIntOrNull() ?: 0
            val trusted = row.hasClass("success")

            NyaaItem(
                title = title,
                torrentUrl = torrentUrl,
                viewUrl = viewUrl,
                pubDateEpochMs = pubDateEpochMs,
                seeders = seeders,
                leechers = leechers,
                downloads = downloads,
                infoHash = infoHash,
                size = size,
                magnetUrl = magnetUrl,
                trusted = trusted,
            )
        }
    }

    fun hasNextHtmlPage(html: String): Boolean {
        if (html.isBlank()) return false
        val doc = Jsoup.parse(html)
        val nextLi = doc.selectFirst("ul.pagination li.next") ?: return false
        return !nextLi.hasClass("disabled")
    }

    internal fun parseRssDate(value: String): Long {
        if (value.isBlank()) return 0L
        return runCatching { RSS_DATE_FORMAT.get()?.parse(value)?.time ?: 0L }.getOrDefault(0L)
    }

    private fun parseHtmlDate(value: String): Long {
        if (value.isBlank()) return 0L
        return runCatching { HTML_DATE_FORMAT.get()?.parse(value)?.time ?: 0L }.getOrDefault(0L)
    }
}
