package app.x3pro.settings

import android.content.Context
import app.x3pro.wireless.RememberedCar
import androidx.preference.PreferenceManager

/**
 * Typed reads over the preferences declared in res/xml/root_preferences.xml.
 * Nothing in the capture/protocol pipeline consumes these yet — they're wired
 * up as that code lands (see claude/roadmap.md Phase 2/3). Keys here must
 * stay in sync with root_preferences.xml.
 */
object AppSettings {

    enum class ResolutionMode { AUTO, CUSTOM }
    enum class UsbRoleOverride { AUTO, FORCE_ACCESSORY, FORCE_HOST }
    enum class AaAudioRoute { BT_PREFERRED, DEVICE_ONLY, PHONE_DIRECT }
    enum class CarOrientation { AUTO, LANDSCAPE, PORTRAIT }
    enum class AaFillMode { FIT, FILL }

    private fun prefs(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)

    fun resolutionMode(context: Context): ResolutionMode =
        when (prefs(context).getString("video_resolution_mode", "auto")) {
            "custom" -> ResolutionMode.CUSTOM
            else -> ResolutionMode.AUTO
        }

    /** Only meaningful when [resolutionMode] is CUSTOM; null falls back to AUTO behavior. */
    fun customResolution(context: Context): Pair<Int, Int>? {
        val w = prefs(context).getString("video_resolution_custom_width", null)?.toIntOrNull()
        val h = prefs(context).getString("video_resolution_custom_height", null)?.toIntOrNull()
        return if (w != null && h != null) w to h else null
    }

    /**
     * Shape of the actual head unit panel -- picks which AA resolution set
     * is valid. Defaults to AUTO, which goes by what the car itself reported
     * in its `CONFIG_CAPTURE` ([app.x3pro.link.CarScreenInfo]); the
     * manual landscape/portrait options stay for when that hasn't happened
     * yet (e.g. the on-phone preview before ever connecting to a car) or the
     * car is wrong/unavailable.
     */
    fun carOrientation(context: Context): CarOrientation =
        when (prefs(context).getString("car_orientation", "auto")) {
            "landscape" -> CarOrientation.LANDSCAPE
            "portrait" -> CarOrientation.PORTRAIT
            else -> CarOrientation.AUTO
        }

    fun frameRate(context: Context): Int =
        prefs(context).getString("video_frame_rate", "30")?.toIntOrNull() ?: 30

    fun videoBitrateKbps(context: Context): Int =
        prefs(context).getString("video_bitrate_kbps", "6000")?.toIntOrNull() ?: 6000

    /**
     * Auto-detect replicates the exact formula CarDisplay.attach() already
     * uses for the car's own virtual display -- scaled off the video's own
     * [width]x[height], not the phone's screen density (that sized the car
     * home screen correctly; the phone's own density has nothing to do with
     * how big things render on the car's panel). Manual is a straight AA
     * `density` value.
     */
    fun videoDpi(context: Context, width: Int, height: Int): Int {
        if (videoDpiAuto(context)) {
            return (minOf(width, height) / 720f * 213).toInt().coerceIn(120, 320)
        }
        return manualVideoDpi(context)
    }

    /** True if the auto-DPI formula is in use; false means a manual value was set. */
    fun videoDpiAuto(context: Context): Boolean = prefs(context).getBoolean("video_dpi_auto", true)

    fun manualVideoDpi(context: Context): Int =
        prefs(context).getString("video_dpi_manual", "160")?.toIntOrNull() ?: 160

    fun audioSampleRateHz(context: Context): Int =
        prefs(context).getString("audio_sample_rate", "48000")?.toIntOrNull() ?: 48000

    fun audioStereo(context: Context): Boolean =
        prefs(context).getBoolean("audio_stereo", true)

    /**
     * Read by `CarSession.openAndroidAuto()` when the AA tile is tapped and
     * the head unit server isn't already up: true (default) drives AA's
     * Settings via the accessibility service automatically; false just
     * notifies the owner to start it themselves, no accessibility
     * automation triggered. (This key existed before but was never
     * actually wired to anything -- fixed 2026-11-02.)
     */
    fun autoStartHeadUnitServer(context: Context): Boolean =
        prefs(context).getBoolean("auto_start_head_unit_server", true)

    fun autoReconnectUsb(context: Context): Boolean =
        prefs(context).getBoolean("auto_reconnect_usb", true)

    /** Gates automatic saved-wireless starts (launch + BT), not the manual picker. Default on. */
    fun autoConnectSavedWireless(context: Context): Boolean =
        prefs(context).getBoolean("auto_connect_saved_wireless", true)

    /** Gates wireless mid-session retry/backoff only; initial starts are unaffected. Default on. */
    fun autoReconnectWireless(context: Context): Boolean =
        prefs(context).getBoolean("auto_reconnect_wireless", true)

    /** Per-module Enable switch: gates the car dashboard tile (see CarHomeTiles). */
    fun moduleEnabled(context: Context, id: String): Boolean = when (id) {
        "weather" -> prefs(context).getBoolean("car_weather_enabled", false)
        "dynamic_wallpaper" -> prefs(context).getBoolean("car_dynamic_wallpaper_enabled", false)
        "map" -> prefs(context).getBoolean("map_prototype_enabled", false)
        else -> prefs(context).getBoolean("module_${id}_enabled", true)
    }

    /** Debug-only. USB role is CONFIRMED (phone = accessory) — see claude/roadmap.md. */
    fun usbRoleOverride(context: Context): UsbRoleOverride =
        when (prefs(context).getString("usb_role_override", "auto")) {
            "accessory" -> UsbRoleOverride.FORCE_ACCESSORY
            "host" -> UsbRoleOverride.FORCE_HOST
            else -> UsbRoleOverride.AUTO
        }

    fun verboseLogging(context: Context): Boolean =
        prefs(context).getBoolean("debug_verbose_logging", false)

    fun debugOverlay(context: Context): Boolean =
        prefs(context).getBoolean("debug_overlay", false)

    fun autoSaveCrashLog(context: Context): Boolean =
        prefs(context).getBoolean("auto_save_crash_log", true)

    /**
     * When on (default), `AaServiceDiscovery.configFromSettings()` computes
     * `width_margin`/`height_margin` automatically from the car's real
     * reported screen size (CarScreenInfo) vs. the chosen AA resolution's
     * aspect ratio, instead of leaving it at 0 (plain letterbox/pillarbox)
     * or requiring a manually-typed debug value. The per-side-vs-total
     * semantics of the wire field are still unconfirmed (claude/roadmap.md)
     * -- turn this off if a live test shows the crop going the wrong way.
     */
    fun aaAutoCrop(context: Context): Boolean =
        prefs(context).getBoolean("aa_auto_crop", true)

    /**
     * Experimental "direct video": Android Auto's own H.264 goes to the car
     * as-is (only its SPS crop rewritten, see app.x3pro.aa.H264Sps) instead
     * of being decoded and re-encoded by X3Pro. Off by default.
     */
    fun aaDirectVideo(context: Context): Boolean =
        prefs(context).getBoolean("aa_direct_video", false)

    fun aaAutoLaunch(context: Context): Boolean =
        prefs(context).getBoolean("aa_auto_launch", false)

    /**
     * Separate from Custom resolution (which is an exact owner-typed WxH):
     * force a 720p tier even when the panel-fit Auto policy would otherwise
     * choose 1080p. Auto already chooses 720p for a known 1920x720 ultrawide
     * panel. Custom resolution still wins outright when set.
     */
    fun videoDownscale720p(context: Context): Boolean =
        prefs(context).getBoolean("video_downscale_720p", false)

    /**
     * AA only offers 9 fixed resolutions (see AaServiceDiscovery), none of
     * which matches CarbitLink's own 2.67:1 panel (confirmed: 1920x720) --
     * so AA's video can never exactly fill that screen no matter which of
     * the 9 is picked. FIT (default) letterboxes/pillarboxes so nothing is
     * ever cropped; FILL scales up to cover the whole panel at the cost of
     * clipping some of AA's UI off the top/bottom or sides.
     */
    fun aaFillMode(context: Context): AaFillMode =
        when (prefs(context).getString("aa_fill_mode", "fit")) {
            "fill" -> AaFillMode.FILL
            else -> AaFillMode.FIT
        }

    fun aaAudioRoute(context: Context): AaAudioRoute =
        when (prefs(context).getString("aa_audio_route", "bt_preferred")) {
            "device_only" -> AaAudioRoute.DEVICE_ONLY
            "phone_direct" -> AaAudioRoute.PHONE_DIRECT
            else -> AaAudioRoute.BT_PREFERRED
        }

    fun iptvPlaylistUrl(context: Context): String =
        prefs(context).getString("iptv_playlist_url", "").orEmpty().trim()

    fun stalkerPortalUrl(context: Context): String =
        prefs(context).getString("stalker_portal_url", "").orEmpty().trim()

    fun stalkerMac(context: Context): String =
        prefs(context).getString("stalker_mac", "").orEmpty().trim().uppercase()

    fun iptvUserAgent(context: Context): String =
        prefs(context).getString("iptv_user_agent", "").orEmpty().trim()

    fun iptvReferer(context: Context): String =
        prefs(context).getString("iptv_referer", "").orEmpty().trim()

    fun podcastFeedUrl(context: Context): String =
        prefs(context).getString("podcast_feed_url", "").orEmpty().trim()

    /** Language used for Apple Podcasts discovery in the car catalogue (see PodcastSearchLanguages). */
    fun podcastSearchLanguage(context: Context): String =
        prefs(context).getString("podcast_search_language", "fr").orEmpty().trim().ifBlank { "fr" }

    fun setPodcastSearchLanguage(context: Context, code: String) {
        prefs(context).edit().putString("podcast_search_language", code).apply()
    }

    /** MapLibre prototype (WS-D): off by default; no routing, static map only. */
    fun mapPrototypeEnabled(context: Context): Boolean =
        prefs(context).getBoolean("map_prototype_enabled", false)

    // --- v1.18.0: voice control, media queue, dashboard widgets ---

    fun voiceControlEnabled(context: Context): Boolean =
        prefs(context).getBoolean("voice_control_enabled", true)

    /** "tap" (default) or "always": always adds the wake-word listener. */
    fun voiceAlwaysListening(context: Context): Boolean =
        prefs(context).getString("voice_mode", "tap") == "always"

    fun voiceConfirmations(context: Context): Boolean =
        prefs(context).getBoolean("voice_confirmations", true)

    fun mediaQueueEnabled(context: Context): Boolean =
        prefs(context).getBoolean("media_queue_enabled", true)

    fun mediaQueuePersist(context: Context): Boolean =
        prefs(context).getBoolean("media_queue_persist", true)

    fun dashboardWidgetsEnabled(context: Context): Boolean =
        prefs(context).getBoolean("dashboard_widgets_enabled", true)

    fun dashboardSpeedEnabled(context: Context): Boolean =
        prefs(context).getBoolean("dashboard_speed_enabled", true)

    fun dashboardCompassEnabled(context: Context): Boolean =
        prefs(context).getBoolean("dashboard_compass_enabled", true)

    fun dashboardPrayerEnabled(context: Context): Boolean =
        prefs(context).getBoolean("dashboard_prayer_enabled", true)



    // --- wireless (Wi-Fi Direct) remembered car ---
    fun wirelessCar(context: Context): RememberedCar? {
        val p = prefs(context)
        val address = p.getString("wireless_car_address", null) ?: return null
        return RememberedCar(p.getString("wireless_car_name", null) ?: address, address)
    }

    fun setWirelessCar(context: Context, car: RememberedCar?) {
        val e = prefs(context).edit()
        if (car == null) e.remove("wireless_car_address").remove("wireless_car_name")
        else e.putString("wireless_car_address", car.address).putString("wireless_car_name", car.name)
        e.apply()
    }
}
