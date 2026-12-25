package app.x3pro.video

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import androidx.preference.PreferenceManager

/**
 * App shortcuts on the car home (v1.6.0): the owner picks installed,
 * launchable apps in Settings; they render as regular home tiles with the
 * app's real icon and name and launch it via its Android launch intent.
 *
 * Shortcuts are stored as an ordered CSV of package names (pref
 * `car_app_shortcuts`), capped at [MAX_SHORTCUTS]. A shortcut whose package
 * is gone, no longer launchable, or is our own app is silently skipped at
 * render time -- never crash the dashboard.
 */
object AppShortcuts {

    /** Hard cap on home-screen app shortcuts. */
    const val MAX_SHORTCUTS = 8

    /** Pref key for the stored package order (CSV). */
    const val PREF_KEY = "car_app_shortcuts"

    /** Tile id prefix so app shortcuts can't collide with catalog tiles. */
    const val ID_PREFIX = "app:"

    fun storedPackages(context: Context): List<String> {
        val raw = PreferenceManager.getDefaultSharedPreferences(context)
            .getString(PREF_KEY, null) ?: return emptyList()
        return raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(MAX_SHORTCUTS)
    }

    fun savePackages(context: Context, packages: List<String>) {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putString(PREF_KEY, packages.take(MAX_SHORTCUTS).joinToString(",")).apply()
    }

    fun tileId(pkg: String) = ID_PREFIX + pkg

    /** True when [pkg] is launchable on this device (and isn't X3Pro itself). */
    fun isLaunchable(context: Context, pkg: String): Boolean =
        launchIntent(context, pkg) != null

    /**
     * The app's launch intent, or null when the package is uninstalled, has
     * no launcher activity, or is X3Pro itself (a launcher launching itself
     * would just bounce to our own screen).
     */
    fun launchIntent(context: Context, pkg: String): Intent? {
        if (pkg == context.packageName) return null
        return runCatching {
            context.packageManager.getLaunchIntentForPackage(pkg)
                ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        }.getOrNull()
    }

    /** The app's launcher icon; falls back to the generic app icon. */
    fun loadIcon(context: Context, pkg: String): Drawable? = runCatching {
        val pm = context.packageManager
        pm.getApplicationIcon(pkg) ?: pm.getDefaultActivityIcon()
    }.getOrNull()

    /** The app's display name, falling back to the package name. */
    fun loadLabel(context: Context, pkg: String): String = runCatching {
        context.packageManager.getApplicationLabel(
            context.packageManager.getApplicationInfo(pkg, 0),
        ).toString()
    }.getOrDefault(pkg)

    /**
     * Installed launchable apps, sorted by display name (locale-aware),
     * excluding X3Pro itself. Used by the app drawer (v1.6.1) and the
     * Settings shortcut picker.
     */
    fun launchableApps(context: Context): List<Pair<String, String>> {
        val pm = context.packageManager
        val flag = PackageManager.MATCH_ALL
        return runCatching {
            pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), flag,
            )
        }.getOrDefault(emptyList()).mapNotNull { resolve ->
            val pkg = resolve.activityInfo?.packageName ?: return@mapNotNull null
            if (pkg == context.packageName) return@mapNotNull null
            val name = resolve.loadLabel(pm).toString().ifBlank { pkg }
            pkg to name
        }.distinctBy { it.first }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.second })
    }

    /**
     * Pure: the stored packages that are still launchable, in order. A
     * shortcut that disappears (uninstalled, disabled) is dropped instead
     * of crashing the home screen. Kept pure so it is unit-testable with
     * an injectable liveness check.
     */
    fun availablePackages(stored: List<String>, launchable: (String) -> Boolean): List<String> =
        stored.filter { launchable(it) }.take(MAX_SHORTCUTS)
}