package app.x3pro.video

import app.x3pro.R

/**
 * Phase 2.1 of docs/INTERN_ROADMAP.md: the car home tiles with a stable id
 * per tile, so their order (and which are shown) can be edited and stored as
 * a CSV of ids (pref `car_home_tiles`). The catalog is pure data; the session
 * supplies the actions.
 */
object CarHomeTiles {

    /** A tile's identity as stored/edited: stable id + label + icon. */
    data class Entry(
        val id: String,
        val label: String,
        val iconRes: Int,
    )

    /** The shipped tiles, in factory order. */
    fun catalog(ui: android.content.Context): List<Entry> = listOf(
        Entry("android_auto", "Android Auto", R.drawable.ic_tile_android_auto),
        Entry("phone_screen", ui.getString(R.string.car_tile_phone_screen), R.drawable.ic_tile_phone_screen),
        Entry("youtube", "YouTube", R.drawable.ic_tile_youtube),
        Entry("contacts", ui.getString(R.string.car_tile_contacts), R.drawable.ic_tile_contacts),
        Entry("radio", ui.getString(R.string.car_tile_radio), R.drawable.ic_tile_radio),
        Entry("quran", ui.getString(R.string.car_tile_quran), R.drawable.ic_tile_quran),
        Entry("app_drawer", ui.getString(R.string.car_tile_app_drawer), R.drawable.ic_tile_apps),
    )

    /** Factory order of the shipped tiles. */
    val defaultIds = listOf("android_auto", "phone_screen", "youtube", "contacts", "radio", "quran", "app_drawer")

    /** Pref key for the stored order/composition (CSV of ids). */
    const val PREF_KEY = "car_home_tiles"

    /**
     * Pure: applies the stored id order to the catalog. Ids not in the catalog
     * are ignored; catalog tiles missing from the stored list are appended in
     * catalog order (so new tiles still appear after an upgrade).
     */
    fun applyOrder(catalog: List<Entry>, stored: List<String>): List<Entry> {
        val ordered = stored.mapNotNull { id -> catalog.firstOrNull { it.id == id } }
        val missing = catalog.filterNot { e -> stored.contains(e.id) }
        return ordered + missing
    }

    /** Reads the stored order, falling back to [defaultIds] when absent or empty. */
    fun storedOrder(context: android.content.Context): List<String> {
        val raw = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
            .getString(PREF_KEY, null)
        if (raw.isNullOrBlank()) return defaultIds
        val ids = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        return if (ids.isEmpty()) defaultIds else ids
    }

    /** Writes [ids] (in order) to the pref. */
    fun saveOrder(context: android.content.Context, ids: List<String>) {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
            .edit().putString(PREF_KEY, ids.joinToString(",")).apply()
    }
}