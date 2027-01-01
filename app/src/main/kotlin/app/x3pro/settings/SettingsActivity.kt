package app.x3pro.settings

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import app.x3pro.R
import app.x3pro.ui.theme.AppTheme
import app.x3pro.ui.theme.ThemeColors
import app.x3pro.video.CarHomePresentation
import app.x3pro.video.DynamicWallpaper
import app.x3pro.video.WeatherCard
import java.io.File

class SettingsActivity : AppCompatActivity(), PreferenceFragmentCompat.OnPreferenceStartScreenCallback {
    companion object {
        /** Advanced settings stay hidden until unlocked by tapping the home status 30 times. */
        private const val PREF_ADVANCED_UNLOCKED = "advanced_unlocked"
        fun isAdvancedUnlocked(context: android.content.Context) =
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF_ADVANCED_UNLOCKED, false)
        fun setAdvancedUnlocked(context: android.content.Context) =
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(PREF_ADVANCED_UNLOCKED, true).apply()
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(app.x3pro.i18n.AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Apply the user's phone palette to the View-based settings chrome
        // (Compose home reads the same pref). After super.onCreate but before
        // the fragment commit so theme attrs resolve against the picked colors.
        applyPalette(ThemeColors.forTheme(this, AppTheme.current(this)))
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(android.R.id.content, RootPreferenceFragment())
                .commit()
        }
    }

    private var _palette: ThemeColors? = null

    override fun onResume() {
        super.onResume()
        // Re-apply if the theme changed (e.g. picked in a nested section).
        val c = ThemeColors.forTheme(this, AppTheme.current(this))
        if (_palette != c) applyPalette(c)
    }

    /** Paints the settings window with the selected palette. */
    private fun applyPalette(c: ThemeColors) {
        // Theme attrs are static XML; keep runtime palette to values Android lets us set directly.
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(c.bg))
        window.navigationBarColor = c.bg
        window.statusBarColor = c.bg
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = c.isLight
        _palette = c
    }

    /** Opens a nested <PreferenceScreen> (e.g. "Advanced") as its own page, with Back returning to the main list. */
    override fun onPreferenceStartScreen(caller: PreferenceFragmentCompat, pref: androidx.preference.PreferenceScreen): Boolean {
        val fragment = RootPreferenceFragment().apply {
            arguments = Bundle().apply { putString(PreferenceFragmentCompat.ARG_PREFERENCE_ROOT, pref.key) }
        }
        supportFragmentManager.beginTransaction()
            .replace(android.R.id.content, fragment)
            .addToBackStack(pref.key)
            .commit()
        return true
    }

    class RootPreferenceFragment : PreferenceFragmentCompat() {

        // AA has no mid-session resolution/DPI renegotiation (confirmed --
        // see claude/roadmap.md): the only way a changed setting here takes
        // effect on an already-running AA session is a full reconnect,
        // which CarSession arms app.x3pro.aa.AaReconnectBus to do.
        private val videoSettingKeys = setOf(
            "car_orientation", "video_resolution_mode", "video_resolution_custom_width",
            "video_resolution_custom_height", "video_frame_rate", "video_dpi_auto", "video_dpi_manual",
            "aa_auto_crop", "video_downscale_720p", "aa_direct_video",
        )
        private val prefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key in videoSettingKeys) {
                updateDpiSummary()
                val reconnect = app.x3pro.aa.AaReconnectBus.onVideoSettingsChanged
                if (reconnect != null) {
                    Toast.makeText(requireContext(), R.string.set_toast_reconnecting, Toast.LENGTH_SHORT).show()
                    reconnect()
                }
            }
        }

        override fun onResume() {
            super.onResume()
            updateYouTubeSummary()
            preferenceManager.sharedPreferences?.registerOnSharedPreferenceChangeListener(prefsListener)
        }

        override fun onPause() {
            preferenceManager.sharedPreferences?.unregisterOnSharedPreferenceChangeListener(prefsListener)
            super.onPause()
        }

        private val pickBackground = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            val ctx = requireContext().applicationContext
            Thread {
                // Downscale so a 50 MP photo doesn't blow up memory on every car connect.
                val ok = runCatching {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                    var sample = 1
                    while (bounds.outWidth / sample > 2560 || bounds.outHeight / sample > 2560) sample *= 2
                    val bmp = ctx.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                    } ?: error("decode failed")
                    val dest = CarHomePresentation.backgroundFile(ctx)
                    val tmp = File(dest.parentFile, dest.name + ".tmp")
                    tmp.outputStream().use { out ->
                        check(bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)) { "compress failed" }
                    }
                    check(tmp.renameTo(dest)) { "background replace failed" }
                }.isSuccess
                if (ok) CarHomePresentation.notifyBackgroundChanged()
                activity?.runOnUiThread {
                    Toast.makeText(ctx, if (ok) R.string.set_toast_background_set else R.string.set_toast_background_failed, Toast.LENGTH_SHORT).show()
                    updateBackgroundSummary()
                }
            }.start()
        }

        override fun onViewCreated(view: android.view.View, savedInstanceState: Bundle?) {
            super.onViewCreated(view, savedInstanceState)
            // Rows are rounded cards (see X3Pro.PreferenceTheme); give them the
            // checklist's 24dp page margins and drop the default dividers.
            setDivider(null)
            val d = resources.displayMetrics.density
            listView.setPadding((24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt(), (16 * d).toInt())
            listView.clipToPadding = false
            // Back button in the page header (NoActionBar theme). Only on
            // nested screens; the root index has no parent to go back to.
            val back = view.findViewById<android.widget.ImageButton>(R.id.pref_back)
            if (back != null) {
                back.visibility = if (arguments?.getString(PreferenceFragmentCompat.ARG_PREFERENCE_ROOT).isNullOrEmpty()) {
                    android.view.View.GONE
                } else {
                    android.view.View.VISIBLE
                }
                back.setOnClickListener { activity?.onBackPressedDispatcher?.onBackPressed() }
            }
        }

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(app.x3pro.R.xml.root_preferences, rootKey)
            // Only the root index carries the hidden Advanced entry; nested
            // section screens render exactly their own subtree.
            if (rootKey == null) {
                findPreference<Preference>("advanced_group")?.isVisible = isAdvancedUnlocked(requireContext())
            }
            // The DPI rows live in the Video section; touch them only there.
            if (rootKey == "sec_video") updateDpiSummary()

            findPreference<androidx.preference.ListPreference>(app.x3pro.i18n.AppLanguage.PREF_KEY)?.apply {
                value = app.x3pro.i18n.AppLanguage.current(requireContext())
                setOnPreferenceChangeListener { _, newValue ->
                    app.x3pro.i18n.AppLanguage.set(requireActivity(), newValue as String)
                    true
                }
            }

            // Theme picker: manual pick or auto day/night. Writing the value
            // here is enough for the phone UI (rebuilt on resume), and the car
            // home is rebuilt live through notifyBackgroundChanged() below.
            findPreference<androidx.preference.ListPreference>(app.x3pro.ui.theme.AppTheme.PREF_KEY)?.apply {
                value = app.x3pro.ui.theme.AppTheme.current(requireContext()).value
                setOnPreferenceChangeListener { _, newValue ->
                    val theme = app.x3pro.ui.theme.AppTheme.entries.firstOrNull { it.value == newValue }
                        ?: app.x3pro.ui.theme.AppTheme.AUTO
                    app.x3pro.ui.theme.AppTheme.set(requireContext(), theme)
                    CarHomePresentation.notifyBackgroundChanged()
                    Toast.makeText(
                        requireContext(),
                        R.string.set_theme_applied,
                        Toast.LENGTH_SHORT,
                    ).show()
                    true
                }
            }

            // Tools that used to live on the home screen.
            findPreference<Preference>("tool_start_server")?.setOnPreferenceClickListener {
                app.x3pro.accessibility.HeadUnitServerLauncher.start(requireContext())
                true
            }
            findPreference<Preference>("tool_setup")?.setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), app.x3pro.onboarding.OnboardingActivity::class.java))
                true
            }
            findPreference<Preference>("tool_check_updates")?.setOnPreferenceClickListener {
                checkForUpdates()
                true
            }
            findPreference<Preference>("tool_diagnostics")?.setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), app.x3pro.diagnostics.ConnectionDiagnosticsActivity::class.java))
                true
            }

            findPreference<Preference>("accessibility_service_shortcut")?.setOnPreferenceClickListener {
                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                startActivity(intent)
                true
            }

            findPreference<Preference>("car_background")?.setOnPreferenceClickListener {
                pickBackground.launch(arrayOf("image/*"))
                true
            }
            findPreference<Preference>("car_background_reset")?.setOnPreferenceClickListener {
                CarHomePresentation.backgroundFile(requireContext()).delete()
                CarHomePresentation.notifyBackgroundChanged()
                updateBackgroundSummary()
                true
            }
            // Dynamic wallpapers (v1.3.3).
            findPreference<Preference>(DynamicWallpaper.ENABLE_KEY)?.setOnPreferenceChangeListener { _, newValue ->
                // Rebuild the car home when the feature is switched; stop the
                // rotation tick when it is switched off.
                if (newValue == true) DynamicWallpaper.startLifecycle(requireContext())
                else DynamicWallpaper.stopLifecycle()
                CarHomePresentation.notifyBackgroundChanged()
                true
            }
            findPreference<Preference>("car_dynamic_wallpaper_prev")?.setOnPreferenceClickListener {
                DynamicWallpaper.showPrevious(requireContext())
                true
            }
            findPreference<Preference>("car_dynamic_wallpaper_next")?.setOnPreferenceClickListener {
                DynamicWallpaper.showNext(requireContext())
                true
            }
            findPreference<Preference>("car_dynamic_wallpaper_refresh")?.setOnPreferenceClickListener {
                refreshDynamicWallpapers()
                true
            }
            findPreference<Preference>("pixabay_api_key")?.setOnPreferenceClickListener {
                showPixabayApiKeyDialog()
                true
            }
            findPreference<Preference>("pixabay_licence")?.setOnPreferenceClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://pixabay.com/service/terms/")))
                true
            }
            // Weather card (v1.1.0): rebuild the car home when the feature is
            // switched on/off, and drop the cache whenever city or units change
            // so the next refresh fetches the right place in the right units.
            findPreference<Preference>(WeatherCard.ENABLE_KEY)?.setOnPreferenceChangeListener { _, _ ->
                app.x3pro.video.CarHomePresentation.notifyTilesChanged()
                true
            }
            findPreference<Preference>(WeatherCard.CITY_KEY)?.setOnPreferenceChangeListener { _, _ ->
                WeatherCard.clearCache(requireContext())
                app.x3pro.video.CarHomePresentation.notifyTilesChanged()
                true
            }
            findPreference<Preference>(WeatherCard.UNITS_KEY)?.setOnPreferenceChangeListener { _, _ ->
                WeatherCard.clearCache(requireContext())
                app.x3pro.video.CarHomePresentation.notifyTilesChanged()
                true
            }
            // Per-module Enable switches (v1.17): rebuild the car home live
            // when a tile is switched on/off while the car is connected.
            listOf(
                "module_android_auto_enabled", "module_phone_screen_enabled",
                "module_youtube_enabled", "module_youtube_music_enabled",
                "module_contacts_enabled", "module_radio_enabled",
                "module_iptv_enabled", "module_podcast_enabled",
                "module_quran_enabled", "map_prototype_enabled",
                // v1.18: voice, media queue and dashboard widgets
                "voice_control_enabled", "voice_mode", "voice_confirmations",
                "media_queue_enabled", "media_queue_persist",
                "dashboard_widgets_enabled", "dashboard_speed_enabled",
                "dashboard_compass_enabled", "dashboard_prayer_enabled",
                "prayer_method",
            ).forEach { key ->
                findPreference<Preference>(key)?.setOnPreferenceChangeListener { _, _ ->
                    app.x3pro.video.CarHomePresentation.notifyTilesChanged()
                    true
                }
            }
            findPreference<Preference>("developer_tools")?.setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), app.x3pro.diagnostics.DeveloperToolsActivity::class.java))
                true
            }
            // Open-Meteo data is CC-BY 4.0: credit on the card plus a licence
            // link in settings satisfies the attribution requirement.
            findPreference<Preference>("weather_licence")?.setOnPreferenceClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://open-meteo.com/en/licence")))
                true
            }
            findPreference<Preference>("car_profiles")?.setOnPreferenceClickListener {
                showCarProfilesDialog()
                true
            }
            findPreference<Preference>("car_compat")?.setOnPreferenceClickListener {
                showCarCompatDialog()
                true
            }
            findPreference<Preference>("youtube_sign_in")?.setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), YouTubeAccountActivity::class.java))
                true
            }
            findPreference<Preference>("youtube_sign_out")?.setOnPreferenceClickListener {
                YouTubeAccountActivity.signOut {
                    app.x3pro.video.CarHomePresentation.notifyTilesChanged()
                    if (!isAdded) return@signOut
                    Toast.makeText(requireContext(), R.string.set_toast_youtube_signed_out, Toast.LENGTH_SHORT).show()
                    updateYouTubeSummary()
                }
                true
            }
            listOf("iptv_playlist_url", "stalker_portal_url", "stalker_mac", "iptv_user_agent", "iptv_referer").forEach { key ->
                findPreference<Preference>(key)?.setOnPreferenceChangeListener { _, _ ->
                    app.x3pro.iptv.IptvRepository.clear()
                    true
                }
            }
            findPreference<Preference>("podcast_discovery")?.setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), app.x3pro.podcast.PodcastDiscoveryActivity::class.java))
                true
            }
            findPreference<Preference>("podcast_feed_url")?.setOnPreferenceChangeListener { _, _ ->
                app.x3pro.podcast.PodcastRepository.clear()
                true
            }
            // car_background* rows live in Appearance; the wallpaper detail
            // rows live in Wallpapers. findPreference returns null for absent
            // keys, so calling in both sections is safe.
            if (rootKey == "sec_appearance" || rootKey == "sec_wallpapers") updateBackgroundSummary()
        }

        private fun checkForUpdates() {
            val context = requireContext()
            val pref = findPreference<Preference>("tool_check_updates") ?: return
            pref.summary = getString(R.string.set_update_checking)
            Thread {
                val info = app.x3pro.update.UpdateChecker.check()
                if (!isAdded) return@Thread
                activity?.runOnUiThread {
                    if (info == null) {
                        pref.summary = getString(R.string.set_update_up_to_date)
                    } else {
                        pref.summary = getString(R.string.set_update_available_summary, info.version)
                        android.app.AlertDialog.Builder(context)
                            .setTitle(R.string.set_update_available_title)
                            .setMessage(context.getString(R.string.set_update_available_message, info.version))
                            .setPositiveButton(R.string.set_update_download) { _, _ ->
                                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(info.url)))
                            }
                            .setNegativeButton(R.string.set_cancel, null)
                            .show()
                    }
                }
            }.start()
        }

        private fun showCarProfilesDialog() {
            val context = requireContext()
            val profiles = CarProfiles.listProfiles(context)
            val items = (profiles + getString(R.string.set_profiles_save_current)).toTypedArray()
            android.app.AlertDialog.Builder(context)
                .setTitle(R.string.set_car_profiles_title)
                .setItems(items) { _, index ->
                    if (index == profiles.size) {
                        promptSaveProfile()
                    } else {
                        showProfileActionsDialog(profiles[index])
                    }
                }
                .setNegativeButton(R.string.set_close, null)
                .show()
        }

        /**
         * Suggest-only compatibility notes (Phase 0.5): shows known quirks and
         * suggested settings for the connected car's identity. Suggestions are
         * listed with an explicit Apply button -- nothing is auto-applied.
         */
        private fun showCarCompatDialog() {
            val context = requireContext()
            val identity = CarProfiles.currentIdentity()
            val entries = CarCompat.suggestFor(context, identity)
            if (entries.isEmpty()) {
                android.app.AlertDialog.Builder(context)
                    .setTitle(R.string.set_car_compat_title)
                    .setMessage(R.string.set_car_compat_none)
                    .setPositiveButton(R.string.set_car_compat_report) { _, _ -> reportMyCar() }
                    .setNegativeButton(R.string.set_close, null)
                    .show()
                return
            }
            val entry = entries.first()
            val body = buildString {
                entry.quirks.forEach { appendLine(getString(R.string.set_car_compat_quirks) + ": $it") }
                entry.suggestions.forEach { (key, value) ->
                    appendLine(getString(R.string.set_car_compat_suggestions) + ": $key=$value")
                }
            }.trimEnd()
            android.app.AlertDialog.Builder(context)
                .setTitle(R.string.set_car_compat_title)
                .setMessage(body)
                .setPositiveButton(R.string.set_car_compat_apply) { _, _ ->
                    applyCompatSuggestions(context, entry)
                    Toast.makeText(context, R.string.set_car_compat_applied, Toast.LENGTH_LONG).show()
                }
                .setNeutralButton(R.string.set_car_compat_report) { _, _ -> reportMyCar() }
                .setNegativeButton(R.string.set_close, null)
                .show()
        }

        /**
         * Applies the asset's suggested settings values to the live prefs (user-confirmed in the dialog).
         * Note: keys here overlap `videoSettingKeys`, so on an open settings screen the prefs
         * listener reconnects AA right away (the reconnect toast says so); the toast here covers
         * the cases where the listener isn't registered.
         */
        private fun applyCompatSuggestions(context: android.content.Context, entry: CarCompat.Entry) {
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).edit()
                .apply {
                    entry.suggestions.forEach { (key, value) -> putString(key, value) }
                }.apply()
        }

        /** Builds + shares a diagnostics bundle pre-filled with this car's identity for the compat DB. */
        private fun reportMyCar() {
            val context = requireContext()
            val dir = java.io.File(context.getExternalFilesDir(null), "bundles")
            val (snap, trip) = app.x3pro.diagnostics.DiagnosticBundle.liveText()
            val identity = CarProfiles.currentIdentity() ?: "unknown"
            val text = app.x3pro.diagnostics.DiagnosticBundle.reportText(
                snap,
                app.x3pro.diagnostics.PerfStats.summary(),
                app.x3pro.diagnostics.CrashMarker.peekLastCrashTrace(context),
                trip,
            ) + "\n== Report my car ==\nCar identity: $identity\n"
            val file = app.x3pro.diagnostics.DiagnosticBundle.write(context, dir, text)
            val name = app.x3pro.diagnostics.DiagnosticLogger(context, "app").saveToDownloads(file)
            Toast.makeText(
                context,
                if (name != null) context.getString(R.string.ui_dev_saved, name) else context.getString(R.string.ui_dev_bundle_failed),
                Toast.LENGTH_LONG,
            ).show()
        }

        private fun promptSaveProfile() {
            val context = requireContext()
            val input = android.widget.EditText(context).apply { setHint(R.string.set_profiles_name_hint) }
            android.app.AlertDialog.Builder(context)
                .setTitle(R.string.set_profiles_save_title)
                .setView(input)
                .setPositiveButton(R.string.set_save) { _, _ ->
                    val name = input.text.toString().trim()
                    if (name.isNotEmpty()) {
                        CarProfiles.saveProfile(context, name, CarProfiles.currentIdentity())
                        Toast.makeText(context, context.getString(R.string.set_profile_saved, name), Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton(R.string.set_cancel, null)
                .show()
        }

        private fun showProfileActionsDialog(name: String) {
            val context = requireContext()
            android.app.AlertDialog.Builder(context)
                .setTitle(name)
                .setItems(arrayOf(
                    getString(R.string.set_profile_load),
                    getString(R.string.set_profile_delete),
                    getString(R.string.set_profile_reconnect_policy),
                )) { _, which ->
                    when (which) {
                        0 -> {
                            CarProfiles.loadProfile(context, name)
                            Toast.makeText(context, context.getString(R.string.set_profile_loaded, name), Toast.LENGTH_SHORT).show()
                        }
                        1 -> {
                            CarProfiles.deleteProfile(context, name)
                            Toast.makeText(context, context.getString(R.string.set_profile_deleted, name), Toast.LENGTH_SHORT).show()
                        }
                        2 -> promptReconnectPolicy(context, name)
                    }
                }
                .setNegativeButton(R.string.set_cancel, null)
                .show()
        }

        /** Per-profile reconnect policy: retry count + base delay (exponential backoff from there). */
        private fun promptReconnectPolicy(context: android.content.Context, name: String) {
            val existing = CarProfiles.reconnectPolicy(context, name)
            val attemptsInput = android.widget.EditText(context).apply {
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                setHint(R.string.set_profile_reconnect_attempts_hint)
                existing?.let { setText(it.first.toString()) }
            }
            val delayInput = android.widget.EditText(context).apply {
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                setHint(R.string.set_profile_reconnect_delay_hint)
                existing?.let { setText(it.second.toString()) }
            }
            val layout = android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                val pad = (resources.displayMetrics.density * 16).toInt()
                setPadding(pad, pad, pad, pad)
                addView(attemptsInput)
                addView(delayInput)
            }
            android.app.AlertDialog.Builder(context)
                .setTitle(getString(R.string.set_profile_reconnect_policy))
                .setView(layout)
                .setMessage(R.string.set_profile_reconnect_policy_info)
                .setPositiveButton(R.string.set_save) { _, _ ->
                    val max = attemptsInput.text.toString().toIntOrNull() ?: 4
                    val base = delayInput.text.toString().toLongOrNull() ?: 2000L
                    CarProfiles.setReconnectPolicy(context, name, max, base)
                    Toast.makeText(context, context.getString(R.string.set_profile_reconnect_saved, name), Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton(R.string.set_cancel, null)
                .show()
        }


        private fun updateYouTubeSummary() {
            val signedIn = YouTubeAccountActivity.isSignedIn()
            findPreference<Preference>("youtube_sign_in")?.apply {
                title = getString(if (signedIn) R.string.set_youtube_signed_in_title else R.string.set_youtube_sign_in_title)
                summary = getString(if (signedIn) R.string.set_youtube_signed_in_summary
                    else R.string.set_youtube_sign_in_summary)
            }
            findPreference<Preference>("youtube_sign_out")?.isVisible = signedIn
        }

        private fun updateBackgroundSummary() {
            val set = CarHomePresentation.backgroundFile(requireContext()).exists()
            findPreference<Preference>("car_background")?.summary =
                getString(if (set) R.string.set_background_summary_set else R.string.set_background_summary)
            findPreference<Preference>("car_background_reset")?.isVisible = set
            // Detail rows (rotation, Pixabay, ...) only make sense once the
            // feature is on. The enable switch itself is always visible, and
            // this only runs when the Wallpapers section is on screen.
            val dynOn = DynamicWallpaper.enabled(requireContext())
            val detailKeys = listOf(
                DynamicWallpaper.ROTATE_KEY,
                DynamicWallpaper.INTERVAL_MIN_KEY,
                DynamicWallpaper.CATEGORY_KEY,
                DynamicWallpaper.OVERLAY_KEY,
                "car_dynamic_wallpaper_prev",
                "car_dynamic_wallpaper_next",
                "car_dynamic_wallpaper_refresh",
                DynamicWallpaper.STATUS_KEY,
                "pixabay_api_key",
                "pixabay_licence",
            )
            detailKeys.forEach { findPreference<Preference>(it)?.isVisible = dynOn }
            findPreference<Preference>("car_dynamic_wallpaper_status")?.summary =
                DynamicWallpaper.lastStatus(requireContext()) ?: getString(R.string.set_dyn_status_never)
            findPreference<Preference>("pixabay_api_key")?.summary =
                getString(if (DynamicWallpaper.apiKey(requireContext()).isNotBlank()) R.string.set_dyn_api_key_saved
                    else R.string.set_dyn_api_key_summary)
        }

        /**
         * Pixabay API key row: masked input with show/hide, Test, Save and
         * Remove. The key is stored only in local prefs and never committed.
         */
        private fun showPixabayApiKeyDialog() {
            val context = requireContext()
            val input = android.widget.EditText(context).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                setText(DynamicWallpaper.apiKey(context))
                hint = getString(R.string.set_dyn_api_key_summary)
                setSelection(text.length)
            }
            var revealed = false
            val toggle = android.widget.Button(context).apply {
                text = getString(R.string.set_dyn_show_key)
                setOnClickListener {
                    revealed = !revealed
                    input.inputType = if (revealed) InputType.TYPE_CLASS_TEXT
                    else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                    text = getString(if (revealed) R.string.set_dyn_hide_key else R.string.set_dyn_show_key)
                }
            }
            val row = android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                addView(input, android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(android.widget.Button(context).apply {
                    text = getString(R.string.set_dyn_paste_key)
                    setOnClickListener {
                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        val pasted = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                        if (pasted.isBlank()) {
                            Toast.makeText(context, R.string.set_dyn_key_paste_empty, Toast.LENGTH_SHORT).show()
                            return@setOnClickListener
                        }
                        input.setText(pasted)
                        input.setSelection(input.text.length)
                        Toast.makeText(context, R.string.set_dyn_key_pasted, Toast.LENGTH_SHORT).show()
                    }
                })
                addView(toggle)
            }
            fun saveKey(): String {
                val key = input.text.toString().trim()
                DynamicWallpaper.setApiKey(context, key)
                updateBackgroundSummary()
                return key
            }
            android.app.AlertDialog.Builder(context)
                .setTitle(R.string.set_dyn_api_key_title)
                .setView(row)
                .setPositiveButton(R.string.set_dyn_save_key_title) { _, _ ->
                    saveKey()
                    Toast.makeText(context, R.string.set_dyn_api_key_saved, Toast.LENGTH_SHORT).show()
                }
                .setNeutralButton(R.string.set_dyn_test_key_title) { _, _ ->
                    // Android dismisses the dialog on any button press, so
                    // testing must also persist the typed key -- otherwise the
                    // user sees "key works" and then "API key required".
                    testPixabayKey(context, saveKey())
                }
                .setNegativeButton(R.string.set_dyn_remove_key_title) { _, _ ->
                    DynamicWallpaper.clearApiKey(context)
                    updateBackgroundSummary()
                    Toast.makeText(context, R.string.set_dyn_api_key_removed, Toast.LENGTH_SHORT).show()
                }
                .show()
        }

        /** One capped API call to verify the key; result is a toast, never logged. */
        private fun testPixabayKey(context: android.content.Context, key: String) {
            if (key.isBlank()) {
                Toast.makeText(context, R.string.set_dyn_test_key_fail, Toast.LENGTH_SHORT).show()
                return
            }
            Thread {
                val ok = runCatching {
                    app.x3pro.net.HttpGet.text(
                        "https://pixabay.com/api/?key=" + java.net.URLEncoder.encode(key.trim(), "UTF-8") +
                            "&image_type=photo&per_page=3",
                        8_000, 15_000, 64 * 1024, followRedirects = true,
                    ).contains("\"total\"")
                }.isSuccess
                if (!isAdded) return@Thread
                activity?.runOnUiThread {
                    Toast.makeText(context, if (ok) R.string.set_dyn_test_key_ok else R.string.set_dyn_test_key_fail, Toast.LENGTH_SHORT).show()
                }
            }.start()
        }

        /**
         * Manual refresh: the owner explicitly tapped, so allow cellular too
         * (the automatic path stays Wi-Fi-only). The status row is refreshed
         * after the callback so the actual failure reason is visible even if
         * the toast is too short to read.
         */
        private fun refreshDynamicWallpapers() {
            val context = requireContext()
            Toast.makeText(context, R.string.set_dyn_toast_refreshing, Toast.LENGTH_SHORT).show()
            DynamicWallpaper.refresh(context, force = true, allowMobile = true) { ok ->
                if (!isAdded) return@refresh
                updateBackgroundSummary()
                val message = if (ok) {
                    getString(R.string.set_dyn_toast_refresh_done)
                } else {
                    // Show the real reason from the status row so failures
                    // like a missing key or rejected key are self-explaining.
                    val reason = DynamicWallpaper.lastStatus(context)
                    if (reason.isNullOrBlank()) getString(R.string.set_dyn_toast_refresh_failed)
                    else getString(R.string.set_dyn_toast_refresh_failed_reason, reason)
                }
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }

        /**
         * Shows the actual computed density value so the owner can see what's
         * really being sent while calibrating manually -- empirically (not
         * the simple dp=px*density/160 model originally assumed), a HIGHER
         * declared density makes AA's UI look SMALLER on a real car screen,
         * confirmed from live testing. No confirmed correct target value
         * yet, so this doesn't change the formula, just makes the current
         * number visible instead of hidden.
         */
        private fun updateDpiSummary() {
            val context = requireContext()
            val config = app.x3pro.aa.AaServiceDiscovery.configFromSettings(context)
            findPreference<androidx.preference.SwitchPreferenceCompat>("video_dpi_auto")?.summary =
                getString(R.string.set_dpi_auto_summary_current, config.density)
            findPreference<Preference>("video_dpi_manual")?.summary =
                getString(R.string.set_dpi_manual_summary_current, config.density)
        }
    }
}
