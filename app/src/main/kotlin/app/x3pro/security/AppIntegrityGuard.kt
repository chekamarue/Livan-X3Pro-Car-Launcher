package app.x3pro.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import app.x3pro.BuildConfig
import java.security.MessageDigest
import java.util.Locale

/**
 * Runtime integrity check for release builds: verifies the package name,
 * non-debuggable flag, and that the signing certificate matches the
 * fingerprint baked into the build. Debug builds always pass.
 *
 * Unlike LUN-Gx3pro's guard (which kills the process), a mismatch only
 * logs -- a wrong fingerprint constant must never brick a user's install.
 * Set RELEASE_SIG_SHA256 in build.gradle.kts to the real release key
 * fingerprint; while it is empty the check stays inert. Currently
 * DORMANT BY DESIGN (see bugs.md BUG-025): the release signing cert's
 * SHA-256 is deliberately not hardcoded, because a wrong-but-present
 * value would falsely flag every legit install. Activate it by putting
 * the real fingerprint into the build file (or a CI-injected secret).
 *
 * Adapted from LUN-Gx3pro's AppIntegrityGuard (GPL-3.0, credits in
 * docs/LUN_GX3PRO_COMPARATIVE_AUDIT.md).
 */
object AppIntegrityGuard {

    private const val EXPECTED_PACKAGE = "app.x3pro"

    fun isIntact(context: Context): Boolean {
        if (BuildConfig.DEBUG) return true
        if (context.packageName != EXPECTED_PACKAGE) return false
        if ((context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) return false
        val expected = BuildConfig.RELEASE_SIG_SHA256.replace(":", "").trim().lowercase(Locale.ROOT)
        if (expected.isEmpty()) return true // not configured yet; inert
        val certs = currentSigningSha256(context)
        return certs.any { it == expected }
    }

    @Suppress("DEPRECATION")
    private fun currentSigningSha256(context: Context): List<String> {
        val signingInfo = try {
            context.packageManager.getPackageInfo(
                context.packageName, PackageManager.GET_SIGNING_CERTIFICATES,
            ).signingInfo
        } catch (_: Exception) {
            return emptyList()
        } ?: return emptyList()
        return try {
            val signatures = if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            } ?: return emptyList()
            val digest = MessageDigest.getInstance("SHA-256")
            signatures.map { sig ->
                digest.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
