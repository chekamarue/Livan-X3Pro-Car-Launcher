package app.x3pro.podcast

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import javax.xml.parsers.SAXParserFactory

/**
 * RSS 2.0 podcast parser, Android-free (JAXP SAX) so it is unit-testable on
 * the JVM. Tolerates missing fields and CDATA; only items with an audio
 * enclosure become episodes. Throws on malformed XML.
 */
object RssParser {
    fun parse(xml: String): PodcastFeed {
        val handler = Handler()
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        factory.newSAXParser().parse(xml.byteInputStream(Charsets.UTF_8), handler)
        return handler.feed()
    }

    private class Handler : DefaultHandler() {
        private var channelTitle = ""
        private var channelDesc = ""
        private var channelImage = ""
        private var channelLanguage = ""
        private var inChannel = false
        private var inItem = false
        private var inImage = false
        private var currentTag: String? = null
        private val text = StringBuilder()
        private val episodes = ArrayList<Episode>()
        private var title = ""
        private var desc = ""
        private var pubDate = ""
        private var duration = ""
        private var enclosureUrl = ""
        private var enclosureType = ""

        override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
            val tag = (qName.ifBlank { localName }).lowercase()
            when (tag) {
                "channel" -> inChannel = true
                "item" -> { inItem = true; title = ""; desc = ""; pubDate = ""; duration = ""; enclosureUrl = ""; enclosureType = "" }
                "image" -> inImage = true
                "enclosure" -> {
                    enclosureUrl = attributes.getValue("url").orEmpty()
                    enclosureType = attributes.getValue("type").orEmpty()
                }
            }
            currentTag = tag
            text.setLength(0)
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            currentTag?.let { text.append(ch, start, length) }
        }

        override fun endElement(uri: String, localName: String, qName: String) {
            val tag = (qName.ifBlank { localName }).lowercase()
            val value = text.toString().trim()
            when (tag) {
                "channel" -> inChannel = false
                "image" -> inImage = false
                "item" -> {
                    if (enclosureUrl.isNotBlank() && title.isNotBlank()) {
                        episodes += Episode(title, desc, enclosureUrl, enclosureType, pubDate, duration)
                    }
                    inItem = false
                }
                "title" -> when {
                    inItem -> title = value
                    inChannel && !inImage -> channelTitle = value
                }
                "description" -> if (inItem) desc = value else if (inChannel) channelDesc = value
                "language" -> if (inChannel && !inItem) channelLanguage = value
                "pubdate" -> if (inItem) pubDate = value
                "duration", "itunes:duration" -> if (inItem) duration = value
                "url" -> if (inImage) channelImage = value
            }
            currentTag = null
        }

        fun feed() = PodcastFeed(channelTitle, channelDesc, channelImage, episodes, channelLanguage)
    }
}
