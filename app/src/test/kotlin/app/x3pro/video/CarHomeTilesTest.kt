package app.x3pro.video

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Home tile editor (Phase 2.1): the pure ordering logic that decides which
 * tiles show and in what order, given the stored id CSV and the catalog.
 */
class CarHomeTilesTest {

    private val catalog = listOf(
        CarHomeTiles.Entry("android_auto", "Android Auto", 0),
        CarHomeTiles.Entry("phone_screen", "Phone screen", 0),
        CarHomeTiles.Entry("youtube", "YouTube", 0),
        CarHomeTiles.Entry("contacts", "Contacts", 0),
        CarHomeTiles.Entry("radio", "Radio", 0),
        CarHomeTiles.Entry("quran", "Quran", 0),
        CarHomeTiles.Entry("app_drawer", "All apps", 0),
    )

    private fun idsOf(list: List<CarHomeTiles.Entry>) = list.map { it.id }

    @Test
    fun `default order is factory order`() {
        assertEquals(
            listOf("android_auto", "phone_screen", "youtube", "contacts", "radio", "quran", "app_drawer"),
            idsOf(CarHomeTiles.applyOrder(catalog, CarHomeTiles.defaultIds)),
        )
    }

    @Test
    fun `stored order reorders known ids`() {
        val stored = listOf("radio", "youtube", "contacts", "phone_screen", "android_auto", "quran")
        // app_drawer is missing from stored, so applyOrder appends it last.
        assertEquals(stored + "app_drawer", idsOf(CarHomeTiles.applyOrder(catalog, stored)))
    }

    @Test
    fun `unknown stored ids are ignored`() {
        val stored = listOf("radio", "deleted_tile", "youtube", "contacts", "phone_screen", "android_auto", "quran")
        assertEquals(listOf("radio", "youtube", "contacts", "phone_screen", "android_auto", "quran", "app_drawer"), idsOf(CarHomeTiles.applyOrder(catalog, stored)))
    }

    @Test
    fun `missing catalog tiles are appended in catalog order`() {
        // Stored omits radio and quran (hidden or removed): they still show.
        val stored = listOf("youtube", "android_auto")
        assertEquals(listOf("youtube", "android_auto", "phone_screen", "contacts", "radio", "quran", "app_drawer"), idsOf(CarHomeTiles.applyOrder(catalog, stored)))
    }

    @Test
    fun `empty stored order appends the whole catalog`() {
        assertEquals(
            listOf("android_auto", "phone_screen", "youtube", "contacts", "radio", "quran", "app_drawer"),
            idsOf(CarHomeTiles.applyOrder(catalog, emptyList())),
        )
    }
}