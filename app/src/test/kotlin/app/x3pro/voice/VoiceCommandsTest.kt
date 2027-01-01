package app.x3pro.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Voice grammar: prefixes in all three languages, transport words, matching. */
class VoiceCommandsTest {

    @Test
    fun `navigate prefixes in each language`() {
        assertEquals(VoiceCommands.Command.Navigate("rabat"), VoiceCommands.parse("Navigate to Rabat"))
        assertEquals(VoiceCommands.Command.Navigate("casablanca"), VoiceCommands.parse("aller à Casablanca"))
        assertEquals(VoiceCommands.Command.Navigate("fès"), VoiceCommands.parse("اذهب إلى fès"))
    }

    @Test
    fun `call and open`() {
        assertEquals(VoiceCommands.Command.Call("ahmed"), VoiceCommands.parse("call Ahmed"))
        assertEquals(VoiceCommands.Command.Call("ahmed"), VoiceCommands.parse("appelle Ahmed"))
        assertEquals(VoiceCommands.Command.Open("youtube"), VoiceCommands.parse("open YouTube"))
        assertEquals(VoiceCommands.Command.Open("radio"), VoiceCommands.parse("ouvre radio"))
    }

    @Test
    fun `transport words`() {
        assertEquals(VoiceCommands.Command.PlayPause, VoiceCommands.parse("pause"))
        assertEquals(VoiceCommands.Command.Next, VoiceCommands.parse("Next track"))
        assertEquals(VoiceCommands.Command.Previous, VoiceCommands.parse("précédent"))
    }

    @Test
    fun `unknown and empty input`() {
        assertEquals(VoiceCommands.Command.Unknown("blah"), VoiceCommands.parse("blah"))
        assertEquals(VoiceCommands.Command.Unknown("  "), VoiceCommands.parse("  "))
    }

    @Test
    fun `bestMatch prefers exact then contains`() {
        val labels = listOf("YouTube Music", "Radio", "Map")
        assertEquals("Radio", VoiceCommands.bestMatch("radio", labels))
        assertEquals("YouTube Music", VoiceCommands.bestMatch("youtube", labels))
        assertNull(VoiceCommands.bestMatch("spotify", labels))
    }
}
