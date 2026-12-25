package app.x3pro.video

import org.junit.Assert.assertEquals
import org.junit.Test

/** Pure checks for app shortcut storage rules (v1.6.0). */
class AppShortcutsTest {

    @Test
    fun `available packages keep order and drop uninstalled ones`() {
        val stored = listOf("com.a", "com.gone", "com.b", "com.alsoGone", "com.c")
        val launchable = setOf("com.a", "com.b", "com.c")
        assertEquals(
            listOf("com.a", "com.b", "com.c"),
            AppShortcuts.availablePackages(stored) { it in launchable },
        )
    }

    @Test
    fun `available packages cap at the maximum`() {
        val stored = (1..12).map { "com.app$it" }
        val result = AppShortcuts.availablePackages(stored) { true }
        assertEquals(AppShortcuts.MAX_SHORTCUTS, result.size)
        assertEquals(stored.take(AppShortcuts.MAX_SHORTCUTS), result)
    }

    @Test
    fun `empty stored list stays empty`() {
        assertEquals(emptyList<String>(), AppShortcuts.availablePackages(emptyList()) { true })
    }

    @Test
    fun `tile ids never collide with catalog ids`() {
        val id = AppShortcuts.tileId("com.example.app")
        assertEquals("app:com.example.app", id)
        // Catalog ids are plain names; the prefix keeps them apart.
        assertEquals(false, id.contains(":") && !id.startsWith("app:"))
    }
}