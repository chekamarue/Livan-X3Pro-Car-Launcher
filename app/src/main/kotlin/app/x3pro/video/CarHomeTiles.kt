package app.x3pro.video

import app.x3pro.R

/**
 * Car home tile composition.
 *
 * The shipped home tiles and their fixed factory order, used for the home
 * rebuild. App shortcuts and the app drawer (v1.6.0/v1.6.1) were removed
 * after field testing: they never proved reliable, so the catalog is static
 * again.
 */
object CarHomeTiles {

    /** A tile's identity: stable id + label + icon. */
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
        Entry("youtube_music", "YouTube Music", R.drawable.ic_tile_youtube_music),
        Entry("contacts", ui.getString(R.string.car_tile_contacts), R.drawable.ic_tile_contacts),
        Entry("radio", ui.getString(R.string.car_tile_radio), R.drawable.ic_tile_radio),
        Entry("iptv", ui.getString(R.string.car_tile_iptv), R.drawable.ic_tile_iptv),
        Entry("podcast", ui.getString(R.string.car_tile_podcast), R.drawable.ic_tile_podcast),
        Entry("map", ui.getString(R.string.car_tile_map), R.drawable.ic_tile_map),
        Entry("obd", ui.getString(R.string.car_tile_obd), R.drawable.ic_tile_obd),
        Entry("quran", ui.getString(R.string.car_tile_quran), R.drawable.ic_tile_quran),
    )
}
