package app.x3pro.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandParserTest {

    @Test
    fun openAppMatchesEachKnownTile() {
        for ((appId, names) in CommandParser.ENGLISH.appNames) {
            for (name in names) {
                val result = CommandParser.parse("Open $name")
                assertEquals(CommandParser.Intent.OpenApp(appId), (result as CommandParser.Parsed.Match).intent)
            }
        }
    }

    @Test
    fun normalizationMakesPunctuationAndCaseInsignificant() {
        val result = CommandParser.parse("  OPEN   YouTube!  ")
        assertEquals(CommandParser.Intent.OpenApp("youtube"), (result as CommandParser.Parsed.Match).intent)
    }

    @Test
    fun mediaPhrasesMatchExactly() {
        assertEquals(
            CommandParser.Intent.Media(CommandParser.MediaAction.Next),
            (CommandParser.parse("next track") as CommandParser.Parsed.Match).intent,
        )
        assertEquals(
            CommandParser.Intent.Media(CommandParser.MediaAction.Previous),
            (CommandParser.parse("previous song") as CommandParser.Parsed.Match).intent,
        )
        assertEquals(
            CommandParser.Intent.Media(CommandParser.MediaAction.Toggle),
            (CommandParser.parse("toggle play") as CommandParser.Parsed.Match).intent,
        )
    }

    @Test
    fun tripSummaryMatches() {
        assertEquals(
            CommandParser.Intent.TripSummary,
            (CommandParser.parse("trip summary") as CommandParser.Parsed.Match).intent,
        )
    }

    @Test
    fun dialTakesEverythingAfterPrefix() {
        val result = CommandParser.parse("call mom")
        assertEquals(CommandParser.Intent.Dial("mom"), (result as CommandParser.Parsed.Match).intent)
    }

    @Test
    fun unknownTextStaysUnknown() {
        assertTrue(CommandParser.parse("do the needful") is CommandParser.Parsed.Unknown)
        assertTrue(CommandParser.parse("") is CommandParser.Parsed.Unknown)
        assertTrue(CommandParser.parse("   ") is CommandParser.Parsed.Unknown)
    }

    @Test
    fun nearMissesDoNotMatch() {
        // "open" alone is not a command; "play" inside a sentence is not either.
        assertTrue(CommandParser.parse("open") is CommandParser.Parsed.Unknown)
        assertTrue(CommandParser.parse("please play the guitar") is CommandParser.Parsed.Unknown)
        // An unknown app name after "open" must not fall through to something else.
        assertTrue(CommandParser.parse("open whatsapp") is CommandParser.Parsed.Unknown)
    }

    @Test
    fun ambiguousInputIsReportedNotGuessed() {
        // "call radio" matches both the dial intent (query "radio") and a
        // media phrase, since exact media matching looks at the whole text.
        // Two different intents: the parser must report ambiguity, not guess.
        val phrases = CommandParser.Phrases(
            openPrefixes = emptyList(),
            appNames = emptyMap(),
            mediaPhrases = mapOf(CommandParser.MediaAction.Play to listOf("call radio")),
            tripPhrases = emptyList(),
            dialPrefixes = listOf("call"),
        )
        val result = CommandParser.parse("call radio", phrases)
        assertTrue(result is CommandParser.Parsed.Unclear)
        assertEquals(2, (result as CommandParser.Parsed.Unclear).candidates.size)
    }

    @Test
    fun severalSpellingsOfOneIntentStillMatch() {
        val phrases = CommandParser.Phrases(
            openPrefixes = listOf("open"),
            appNames = mapOf("radio" to listOf("radio", "the radio")),
            mediaPhrases = emptyMap(),
            tripPhrases = emptyList(),
            dialPrefixes = emptyList(),
        )
        val result = CommandParser.parse("open the radio", phrases)
        assertEquals(
            CommandParser.Intent.OpenApp("radio"),
            (result as CommandParser.Parsed.Match).intent,
        )
    }

    @Test
    fun normalizeStripsPunctuationAndCollapsesSpaces() {
        assertEquals("open youtube", CommandParser.normalize("  Open   YouTube!  "))
        assertEquals("call 911", CommandParser.normalize("Call 911?"))
    }
}