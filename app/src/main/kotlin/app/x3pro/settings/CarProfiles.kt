package app.x3pro.settings

import android.content.Context
import org.json.JSONObject

/**
 * Named snapshots of the video/AA settings that actually vary per car
 * (screen shape, resolution, DPI, fill mode, bitrate, audio routing) --
 * multi-car management from claude/roadmap.md's feasibility check, scoped
 * down to "save/load a settings snapshot by name" rather than a full
 * per-car device/connection registry, which this app has no concept of
 * (CarbitLink doesn't identify *which* car is connected, just that one is).
 */
object CarProfiles {
    private const val PREFS_FILE = "car_profiles"

    /** Maps a car identity ("Carbit/CarbitDriverOversea" or car name) to the profile name to auto-load. */
    private const val IDENTITY_PREFIX = "identity::"

    /** Keys worth remembering per car; everything else in Settings is phone-wide, not car-specific. */
    private val PROFILE_KEYS = listOf(
        "car_orientation",
        "video_resolution_mode",
        "video_resolution_custom_width",
        "video_resolution_custom_height",
        "video_frame_rate",
        "video_bitrate_kbps",
        "video_dpi_auto",
        "video_dpi_manual",
        "aa_fill_mode",
        "aa_audio_route",
    )

    /** Per-car reconnect policy keys, stored inside the profile snapshot. */
    const val KEY_RECONNECT_MAX_ATTEMPTS = "profile_reconnect_max_attempts"
    const val KEY_RECONNECT_BASE_DELAY_MS = "profile_reconnect_base_delay_ms"

    private fun store(context: Context) = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
    private fun logger(context: Context) = app.x3pro.diagnostics.DiagnosticLogger(context, "car-profiles")

    fun listProfiles(context: Context): List<String> =
        store(context).all.keys
            .filterNot { it.startsWith(IDENTITY_PREFIX) }
            .sorted()

    fun saveProfile(context: Context, name: String) {
        if (name.isBlank()) return
        saveProfile(context, name, null)
    }

    /** Saves the snapshot, remembering the connected car's identity so it auto-loads next time ([identity]). */
    fun saveProfile(context: Context, name: String, identity: String?) {
        store(context).edit()
            .putString(name.trim(), snapshotJson(context).toString())
            .apply()
        if (!identity.isNullOrBlank()) store(context).edit().putString(IDENTITY_PREFIX + identity, name.trim()).apply()
        logger(context).log("saved profile '${name.trim()}' for '$identity': ${snapshotJson(context)}")
    }

    private fun snapshotJson(context: Context): JSONObject {
        val defaults = PreferenceManagerCompat.default(context)
        val snapshot = JSONObject()
        for (key in PROFILE_KEYS) {
            when (val value = defaults.all[key]) {
                is Boolean -> snapshot.put(key, value)
                is String -> snapshot.put(key, value)
                null -> {}
                else -> snapshot.put(key, value.toString())
            }
        }
        return snapshot
    }

    /**
     * Auto-loads the profile whose saved identity equals [identity] (USB
     * manufacturer/model or wireless car name). Returns the profile name, or
     * null when no saved profile matches -- callers treat null as "nothing
     * to do", not an error.
     */
    fun autoLoadFor(context: Context, identity: String?): String? {
        val key = normalizeIdentity(identity) ?: return null
        val profile = store(context).getString(IDENTITY_PREFIX + key, null) ?: return null
        return if (loadProfile(context, profile)) profile else null
    }

    /**
     * Identity string for the currently connected car: USB accessory
     * manufacturer/model ("Carbit/CarbitDriverOversea") or the wireless
     * remembered-car name, from the live [app.x3pro.connection.ConnectionSnapshot].
     */
    fun currentIdentity(): String? {
        val s = app.x3pro.connection.ConnectionStateHolder.snapshot
        val accessory = listOfNotNull(s.accessoryManufacturer, s.accessoryModel)
            .joinToString("/")
            .takeIf { it.isNotBlank() }
        return normalizeIdentity(accessory) ?: normalizeIdentity(s.carName)
    }

    /** "Carbit/CarbitDriverOversea" stays as-is; blank/missing halves collapse to what's left. */
    internal fun normalizeIdentity(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split('/', limit = 2)
        val joined = parts.map { it.trim() }.filter { it.isNotBlank() }.joinToString("/")
        return joined.ifBlank { null }
    }

    /** Returns false if [name] isn't a saved profile. */
    fun loadProfile(context: Context, name: String): Boolean {
        val json = store(context).getString(name, null) ?: return false
        val snapshot = runCatching { JSONObject(json) }.getOrNull() ?: return false
        val defaults = PreferenceManagerCompat.default(context)
        val editor = defaults.edit()
        for (key in PROFILE_KEYS) {
            if (!snapshot.has(key)) continue
            when (val value = snapshot.get(key)) {
                is Boolean -> editor.putBoolean(key, value)
                else -> editor.putString(key, value.toString())
            }
        }
        editor.apply()
        logger(context).log("loaded profile '$name': $snapshot")
        return true
    }

    fun deleteProfile(context: Context, name: String) {
        val e = store(context).edit().remove(name)
        store(context).all.keys
            .filter { it.startsWith(IDENTITY_PREFIX) && store(context).getString(it, null) == name }
            .forEach { e.remove(it) }
        e.apply()
        logger(context).log("deleted profile '$name'")
    }

    /**
     * Reconnect policy saved inside profile [name]'s snapshot: (max attempts,
     * base delay ms). Returns null when the profile has no policy (service
     * falls back to its defaults). Values are clamped to sane ranges so a
     * hand-edited prefs file can't wedge the retry loop.
     */
    fun reconnectPolicy(context: Context, name: String): Pair<Int, Long>? {
        val json = store(context).getString(name, null) ?: return null
        val snapshot = runCatching { JSONObject(json) }.getOrNull() ?: return null
        return parseReconnectPolicy(snapshot)
    }

    /** Parses (and clamps) a policy from a profile snapshot JSON; null when absent or malformed. */
    internal fun parseReconnectPolicy(snapshot: JSONObject): Pair<Int, Long>? {
        if (!snapshot.has(KEY_RECONNECT_MAX_ATTEMPTS)) return null
        val max = snapshot.optInt(KEY_RECONNECT_MAX_ATTEMPTS, 0)
        val base = snapshot.optLong(KEY_RECONNECT_BASE_DELAY_MS, 0L)
        if (max !in 1..20) return null
        return max to base.coerceIn(0L, 30_000L)
    }

    /** Saves a reconnect policy into profile [name]'s snapshot. */
    fun setReconnectPolicy(context: Context, name: String, maxAttempts: Int, baseDelayMs: Long) {
        val key = name.trim()
        val json = store(context).getString(key, null) ?: return
        val snapshot = runCatching { JSONObject(json) }.getOrNull() ?: return
        snapshot.put(KEY_RECONNECT_MAX_ATTEMPTS, maxAttempts.coerceIn(1, 20))
        snapshot.put(KEY_RECONNECT_BASE_DELAY_MS, baseDelayMs.coerceIn(0L, 30_000L))
        store(context).edit().putString(key, snapshot.toString()).apply()
        logger(context).log("reconnect policy for '$key': max=$maxAttempts base=${baseDelayMs}ms")
    }
}

/** Thin wrapper so CarProfiles doesn't need an androidx.preference import for one call. */
private object PreferenceManagerCompat {
    fun default(context: Context) = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
}
