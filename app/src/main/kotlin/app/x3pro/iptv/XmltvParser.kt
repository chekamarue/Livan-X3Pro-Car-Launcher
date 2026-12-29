package app.x3pro.iptv

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.xml.parsers.SAXParserFactory

/** One XMLTV programme: channel id + start/stop + title (best-effort). */
data class EpgProgramme(
    val channelId: String,
    val start: Date,
    val stop: Date,
    val title: String,
) {
    fun isCurrent(now: Date): Boolean = !now.before(start) && now.before(stop)

    /** "10:00 – 11:00" style range, locale short time. */
    fun timeRange(): String {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        return "${fmt.format(start)} – ${fmt.format(stop)}"
    }
}

/**
 * Minimal XMLTV parser (Android-free, JAXP SAX). Only `programme` entries
 * with a parseable start/stop and a title are kept; malformed entries are
 * skipped, never fatal. Callers cap input size and parse off the main thread.
 */
object XmltvParser {
    private val DATE_PATTERNS = listOf("yyyyMMddHHmmss Z", "yyyyMMddHHmmss")

    fun parse(xml: String): List<EpgProgramme> {
        val handler = Handler()
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        factory.newSAXParser().parse(xml.byteInputStream(Charsets.UTF_8), handler)
        return handler.programmes
    }

    /** The programme airing on [channelId] at [now], or null. */
    fun currentFor(programmes: List<EpgProgramme>, channelId: String, now: Date): EpgProgramme? =
        programmes.firstOrNull { it.channelId == channelId && it.isCurrent(now) }

    // SimpleDateFormat is not thread-safe; create per-parse instances.
    private fun parseDate(value: String): Date? = DATE_PATTERNS.firstNotNullOfOrNull { pattern ->
        runCatching { SimpleDateFormat(pattern, Locale.US).parse(value.trim()) }.getOrNull()
    }

    private class Handler : DefaultHandler() {
        val programmes = ArrayList<EpgProgramme>()
        private var inProgramme = false
        private var inTitle = false
        private var channelId = ""
        private var start: Date? = null
        private var stop: Date? = null
        private val text = StringBuilder()

        override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
            val tag = (qName.ifBlank { localName }).lowercase()
            when (tag) {
                "programme" -> {
                    inProgramme = true
                    channelId = attributes.getValue("channel").orEmpty()
                    start = attributes.getValue("start")?.let { parseDate(it) }
                    stop = attributes.getValue("stop")?.let { parseDate(it) }
                }
                "title" -> if (inProgramme) inTitle = true
            }
            text.setLength(0)
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (inTitle) text.append(ch, start, length)
        }

        override fun endElement(uri: String, localName: String, qName: String) {
            val tag = (qName.ifBlank { localName }).lowercase()
            when (tag) {
                "title" -> {
                    val title = text.toString().trim()
                    if (inProgramme && start != null && stop != null && title.isNotBlank()) {
                        programmes += EpgProgramme(channelId, start!!, stop!!, title)
                    }
                    inTitle = false
                }
                "programme" -> inProgramme = false
            }
        }
    }
}
