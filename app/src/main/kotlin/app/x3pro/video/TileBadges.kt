package app.x3pro.video

import app.x3pro.R
import app.x3pro.connection.ConnectionPhase

/**
 * Pure rules for the home tile state badges (v1.4.1): which tiles carry a
 * badge and what state it reports. Rendering lives in CarHomePresentation.
 */
object TileBadges {
    enum class Kind { NONE, RUNNING, CONNECTED, MIRRORING, SIGNED_IN }

    fun kind(
        tileId: String,
        aaRunning: Boolean,
        connectionPhase: ConnectionPhase,
        mirrorActive: Boolean,
        youtubeSignedIn: Boolean,
    ): Kind = when (tileId) {
        "android_auto" -> when {
            aaRunning -> Kind.RUNNING
            connectionPhase == ConnectionPhase.STREAMING -> Kind.CONNECTED
            else -> Kind.NONE
        }
        "phone_screen" -> if (mirrorActive) Kind.MIRRORING else Kind.NONE
        "youtube" -> if (youtubeSignedIn) Kind.SIGNED_IN else Kind.NONE
        else -> Kind.NONE
    }

    fun labelRes(kind: Kind): Int? = when (kind) {
        Kind.RUNNING -> R.string.car_badge_running
        Kind.CONNECTED -> R.string.car_badge_connected
        Kind.MIRRORING -> R.string.car_badge_mirroring
        Kind.SIGNED_IN -> R.string.car_badge_signed_in
        Kind.NONE -> null
    }
}
