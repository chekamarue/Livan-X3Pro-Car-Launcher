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
import app.x3pro.video.CarHomePresentation
import app.x3pro.video.CarHomeTiles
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
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(android.R.id.content, RootPreferenceFragment())
                .commit()
        }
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
        }

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(app.x3pro.R.xml.root_preferences, rootKey)
            findPreference<Preference>("advanced_group")?.isVisible = isAdvancedUnlocked(requireContext())
            updateDpiSummary()

            findPreference<androidx.preference.ListPreference>(app.x3pro.i18n.AppLanguage.PREF_KEY)?.apply {
                value = app.x3pro.i18n.AppLanguage.current(requireContext())
                setOnPreferenceChangeListener { _, newValue ->
                    app.x3pro.i18n.AppLanguage.set(requireActivity(), newValue as String)
                    true
                }
            }

            // Theme picker (Phase 1.3): manual pick or auto day/night. Writing
            // the value here is enough -- both the car home (rebuilt per
            // session) and the Compose screens read AppTheme.current() at
            // (re)composition, so no extra plumbing is needed.
            findPreference<androidx.preference.ListPreference>(app.x3pro.ui.theme.AppTheme.PREF_KEY)?.apply {
                value = app.x3pro.ui.theme.AppTheme.current(requireContext()).value
                setOnPreferenceChangeListener { _, newValue ->
                    val theme = app.x3pro.ui.theme.AppTheme.entries.firstOrNull { it.value == newValue }
                        ?: app.x3pro.ui.theme.AppTheme.AUTO
                    app.x3pro.ui.theme.AppTheme.set(requireContext(), theme)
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
            findPreference<Preference>(DynamicWallpaper.ENABLE_KEY)?.setOnPreferenceChangeListener { _, _ ->
                // Rebuild the car home when the feature is switched (no-op if off).
                DynamicWallpaper.startLifecycle(requireContext())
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
            findPreference<Preference>("car_tiles_edit")?.setOnPreferenceClickListener {
                showTileEditorDialog()
                true
            }
            findPreference<Preference>("car_app_shortcuts")?.setOnPreferenceClickListener {
                showAppShortcutEditorDialog()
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
            // Notification + mode-aware widgets: rebuild the car home when the
            // feature is switched, so cards appear/disappear at once.
            findPreference<Preference>("car_notifications")?.setOnPreferenceChangeListener { _, _ ->
                app.x3pro.video.CarHomePresentation.notifyTilesChanged()
                true
            }
            findPreference<Preference>("car_mode_aware")?.setOnPreferenceChangeListener { _, _ ->
                app.x3pro.video.CarHomePresentation.notifyTilesChanged()
                true
            }
            findPreference<Preference>("car_nav_card")?.setOnPreferenceChangeListener { _, _ ->
                app.x3pro.video.CarHomePresentation.notifyTilesChanged()
                true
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
            findPreference<Preference>("notification_access")?.setOnPreferenceClickListener {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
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
            updateBackgroundSummary()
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
         * Phase 2.1 tile editor: reorder and show/hide the car home tiles.
         * Edits the CSV of ids in pref car_home_tiles and rebuilds the car
         * home live (CarHomePresentation.notifyTilesChanged).
         */
        private fun showTileEditorDialog() {
            val context = requireContext()
            val uiCtx = app.x3pro.i18n.AppLanguage.uiContext(context)
            val catalog = CarHomeTiles.catalog(uiCtx)
            val stored = CarHomeTiles.storedOrder(context)
            // Hidden ids: everything in the catalog that the stored order omits.
            val catalogIds = catalog.map { it.id }
            val hiddenIds = catalogIds.filterNot { stored.contains(it) }.toMutableList()

            // Current order of VISIBLE tiles (stored order first, catalog order after).
            val visible = mutableListOf<String>()
            visible += stored.filter { id -> catalog.any { it.id == id } && !hiddenIds.contains(id) }
            visible += catalog.map { it.id }.filterNot { id -> visible.contains(id) || hiddenIds.contains(id) }

            val pad = (resources.displayMetrics.density * 12).toInt()
            class Editor {
                val listLayout = android.widget.LinearLayout(context).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                    setPadding(pad, pad / 2, pad, pad)
                }
                val hiddenLayout = android.widget.LinearLayout(context).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                    setPadding(pad, pad / 2, pad, pad)
                }

                /** Rebuilds both lists from `visible`/`hiddenIds` after each edit. */
                fun rebuildRows() {
                    listLayout.removeAllViews()
                    hiddenLayout.removeAllViews()
                    visible.forEach { moveRow(listLayout, it, true) }
                    hiddenIds.forEach { moveRow(hiddenLayout, it, false) }
                }

                private fun moveRow(list: android.widget.LinearLayout, id: String, visibleMode: Boolean) {
                    val row = android.widget.LinearLayout(context).apply {
                        orientation = android.widget.LinearLayout.HORIZONTAL
                        gravity = android.view.Gravity.CENTER_VERTICAL
                        setPadding(0, pad / 2, 0, pad / 2)
                    }
                    val icon = android.widget.ImageView(context).apply {
                        setImageResource(catalog.first { it.id == id }.iconRes)
                    }
                    val name = android.widget.TextView(context).apply {
                        text = catalog.first { it.id == id }.label
                        setPadding(pad / 2, 0, pad / 2, 0)
                    }
                    val up = android.widget.Button(context).apply {
                        text = context.getString(R.string.set_tiles_up)
                        isEnabled = !visibleMode && visible.firstOrNull() != id
                    }
                    val down = android.widget.Button(context).apply {
                        text = context.getString(R.string.set_tiles_down)
                        isEnabled = !visibleMode && visible.lastOrNull() != id
                    }
                    val toggle = android.widget.Button(context).apply {
                        text = context.getString(if (visibleMode) R.string.set_tiles_hide else R.string.set_tiles_show)
                    }
                    row.addView(icon); row.addView(name); row.addView(up); row.addView(down); row.addView(toggle)
                    list.addView(row)
                    if (visibleMode) {
                        up.setOnClickListener {
                            val i = visible.indexOf(id); if (i > 0) { visible.removeAt(i); visible.add(i - 1, id); rebuildRows() }
                        }
                        down.setOnClickListener {
                            val i = visible.indexOf(id); if (i >= 0 && i < visible.lastIndex) { visible.removeAt(i); visible.add(i + 1, id); rebuildRows() }
                        }
                    }
                    toggle.setOnClickListener {
                        if (visibleMode) {
                            visible.remove(id); hiddenIds.add(id)
                        } else {
                            hiddenIds.remove(id); visible.add(id)
                        }
                        rebuildRows()
                    }
                }
            }
            val editor = Editor()
            editor.rebuildRows()

            val scroll = android.widget.ScrollView(context).apply {
                addView(editor.listLayout)
                if (hiddenIds.isNotEmpty()) {
                    addView(android.widget.TextView(context).apply {
                        text = context.getString(R.string.set_tiles_hide)
                        setPadding(pad, pad / 2, pad, 0)
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                    })
                    addView(editor.hiddenLayout)
                }
            }

            android.app.AlertDialog.Builder(context)
                .setTitle(R.string.set_tiles_title)
                .setView(scroll)
                .setNeutralButton(R.string.set_tiles_reset) { _, _ ->
                    CarHomeTiles.saveOrder(context, CarHomeTiles.defaultIds)
                    CarHomePresentation.notifyTilesChanged()
                    Toast.makeText(context, R.string.set_tiles_done, Toast.LENGTH_SHORT).show()
                }
                .setPositiveButton(R.string.set_tiles_done) { _, _ ->
                    CarHomeTiles.saveOrder(context, visible + hiddenIds)
                    CarHomePresentation.notifyTilesChanged()
                    Toast.makeText(context, R.string.set_tiles_done, Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton(R.string.set_close, null)
                .show()
        }

        /**
         * App shortcuts (v1.6.0): add/remove/reorder installed apps shown on
         * the car home after the built-in tiles. Edits the CSV of package
         * names in pref car_app_shortcuts and rebuilds the car home live.
         */
        private fun showAppShortcutEditorDialog() {
            val context = requireContext()
            val pad = (resources.displayMetrics.density * 12).toInt()
            val dp6 = (resources.displayMetrics.density * 6).toInt()
            val selected = app.x3pro.video.AppShortcuts.storedPackages(context).toMutableList()

            class Editor {
                val listLayout = android.widget.LinearLayout(context).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                }

                fun rebuildRows() {
                    listLayout.removeAllViews()
                    if (selected.isEmpty()) {
                        listLayout.addView(android.widget.TextView(context).apply {
                            setText(R.string.set_app_shortcuts_empty)
                            setPadding(pad, pad / 2, pad, pad / 2)
                        })
                        return
                    }
                    selected.forEachIndexed { i, pkg ->
                        val row = android.widget.LinearLayout(context).apply {
                            orientation = android.widget.LinearLayout.HORIZONTAL
                            gravity = android.view.Gravity.CENTER_VERTICAL
                            setPadding(0, pad / 2, 0, pad / 2)
                        }
                        row.addView(android.widget.ImageView(context).apply {
                            app.x3pro.video.AppShortcuts.loadIcon(context, pkg)?.let { setImageDrawable(it) }
                        }, android.widget.LinearLayout.LayoutParams(pad + dp6, pad + dp6))
                        row.addView(android.widget.TextView(context).apply {
                            text = app.x3pro.video.AppShortcuts.loadLabel(context, pkg)
                            maxLines = 1
                            setPadding(pad / 2, 0, pad / 2, 0)
                        }, android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                        val up = android.widget.Button(context).apply {
                            setText(R.string.set_tiles_up)
                            isEnabled = i > 0
                            contentDescription = getString(R.string.set_tiles_up)
                        }
                        val down = android.widget.Button(context).apply {
                            setText(R.string.set_tiles_down)
                            isEnabled = i < selected.lastIndex
                            contentDescription = getString(R.string.set_tiles_down)
                        }
                        val remove = android.widget.Button(context).apply {
                            setText(R.string.set_app_shortcuts_remove)
                        }
                        row.addView(up); row.addView(down); row.addView(remove)
                        listLayout.addView(row)
                        up.setOnClickListener {
                            if (i > 0) { selected.removeAt(i); selected.add(i - 1, pkg); rebuildRows() }
                        }
                        down.setOnClickListener {
                            if (i < selected.lastIndex) { selected.removeAt(i); selected.add(i + 1, pkg); rebuildRows() }
                        }
                        remove.setOnClickListener {
                            selected.remove(pkg)
                            app.x3pro.video.AppShortcuts.savePackages(context, selected)
                            rebuildRows()
                        }
                    }
                }
            }

            val editor = Editor()
            editor.rebuildRows()
            val scroll = android.widget.ScrollView(context).apply { addView(editor.listLayout) }

            fun save() {
                app.x3pro.video.AppShortcuts.savePackages(context, selected)
                app.x3pro.video.CarHomePresentation.notifyTilesChanged()
                Toast.makeText(context, R.string.set_app_shortcuts_done, Toast.LENGTH_SHORT).show()
            }

            android.app.AlertDialog.Builder(context)
                .setTitle(R.string.set_app_shortcuts_title)
                .setView(scroll)
                .setNeutralButton(R.string.set_app_shortcuts_add) { _, _ ->
                    if (selected.size >= app.x3pro.video.AppShortcuts.MAX_SHORTCUTS) {
                        Toast.makeText(context, R.string.set_app_shortcuts_full, Toast.LENGTH_LONG).show()
                        return@setNeutralButton
                    }
                    showAppPickerDialog(selected, editor::rebuildRows)
                }
                .setPositiveButton(R.string.set_app_shortcuts_done) { _, _ -> save() }
                .setNegativeButton(R.string.set_close, null)
                .show()
        }

        /** Second-level picker: installed launchable apps not already chosen. */
        private fun showAppPickerDialog(selected: MutableList<String>, onChanged: () -> Unit) {
            val context = requireContext()
            val apps = app.x3pro.video.AppShortcuts.launchableApps(context)
                .filter { (pkg, _) -> pkg !in selected }
            if (apps.isEmpty()) {
                Toast.makeText(context, R.string.set_app_shortcuts_full, Toast.LENGTH_LONG).show()
                return
            }
            android.app.AlertDialog.Builder(context)
                .setTitle(R.string.set_app_shortcuts_add)
                .setItems(apps.map { (_, name) -> name }.toTypedArray()) { _, which ->
                    val pkg = apps[which].first
                    selected.add(pkg)
                    app.x3pro.video.AppShortcuts.savePackages(context, selected)
                    app.x3pro.video.CarHomePresentation.notifyTilesChanged()
                    Toast.makeText(
                        context,
                        getString(R.string.set_app_shortcuts_added, apps[which].second),
                        Toast.LENGTH_SHORT,
                    ).show()
                    onChanged()
                }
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
            // Keep the category visible so users can find the enable switch;
            // detailed Pixabay controls only make sense once it is on.
            val dynOn = DynamicWallpaper.enabled(requireContext())
            findPreference<PreferenceCategory>("dynamic_wallpaper_group")?.isVisible = true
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
