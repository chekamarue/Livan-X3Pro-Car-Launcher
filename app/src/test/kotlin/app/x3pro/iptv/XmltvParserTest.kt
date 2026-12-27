package app.x3pro.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Date

class XmltvParserTest {
    private val xml = """
        <tv>
          <channel id="bbc.uk"><display-name>BBC</display-name></channel>
          <programme start="20240101100000 +0000" stop="20240101110000 +0000" channel="bbc.uk">
            <title>Morning News</title>
          </programme>
          <programme start="20240101110000 +0000" stop="20240101120000 +0000" channel="bbc.uk">
            <title>Midday Show</title>
          </programme>
          <programme start="not-a-date" stop="20240101120000 +0000" channel="bbc.uk">
            <title>Broken entry</title>
          </programme>
          <programme start="20240101120000 +0000" stop="20240101130000 +0000" channel="sport">
            <title>Sport Live</title>
          </programme>
        </tv>
    """.trimIndent()

    @Test fun parsesProgrammesAndSkipsMalformed() {
        val programmes = XmltvParser.parse(xml)
        assertEquals(3, programmes.size)
        assertEquals("Morning News", programmes[0].title)
        assertEquals("bbc.uk", programmes[0].channelId)
    }

    @Test fun currentForFindsAiringProgramme() {
        val programmes = XmltvParser.parse(xml)
        val at1030 = Date(java.text.SimpleDateFormat("yyyyMMddHHmmss Z", java.util.Locale.US).parse("20240101103000 +0000")!!.time)
        assertEquals("Morning News", XmltvParser.currentFor(programmes, "bbc.uk", at1030)?.title)
        assertNull(XmltvParser.currentFor(programmes, "unknown", at1030))
    }
}
