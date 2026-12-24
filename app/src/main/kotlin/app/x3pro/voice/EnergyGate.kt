package app.x3pro.voice

/**
 * Pure wake-word energy gate: tracks the ambient noise floor from recent
 * frames and decides whether a frame is "loud enough to listen to".
 * No Android imports -- unit-testable. Adapted from LUN-Gx3pro's
 * EnergyGate (GPL-3.0, credits in docs/LUN_GX3PRO_COMPARATIVE_AUDIT.md).
 */
object EnergyGate {
    /** Mean-square energy of a PCM frame; 0.0 for empty frames. */
    fun frameEnergy(samples: ShortArray): Double {
        if (samples.isEmpty()) return 0.0
        var sum = 0.0
        for (s in samples) sum += s.toDouble() * s
        return sum / samples.size
    }

    /**
     * Wake when [energy] exceeds the running noise floor by [multiplier],
     * and the absolute energy clears [absoluteFloor] (keeps a silent car
     * from waking on a dead-quiet frame). [floor] is the median of the
     * last [window] ambient energies.
     */
    fun shouldWake(
        energy: Double,
        ambient: List<Double>,
        multiplier: Double = 4.0,
        absoluteFloor: Double = 50.0,
        window: Int = 20,
    ): Boolean {
        if (energy < absoluteFloor) return false
        val recent = ambient.takeLast(window).sorted()
        if (recent.isEmpty()) return energy > absoluteFloor
        val median = recent[recent.size / 2]
        return energy > median * multiplier
    }
}
