package app.x3pro.vehicle

/**
 * Pure read-only OBD-II logic: SAE J1979 mode-01 PID decoding and ELM327
 * response framing, with no Android or Bluetooth imports. An actual adapter
 * connection (explicit opt-in, no background scanning, no writes) is wired
 * around this in a later step; everything in here is deterministic and unit
 * tested on the JVM.
 *
 * Read-only rules, by design:
 * - Only SAE mode 01 (show current data) requests are modelled.
 * - No fault clearing (mode 04), no ECU writes (modes 02/03/08 etc.), no
 *   control commands -- this file must never gain a request builder that
 *   asks the vehicle to do anything.
 */
object Obd {

    /** A supported PID as a 2-byte request frame (mode 01 + PID). */
    data class Pid(
        val id: Int,
        val name: String,
        val unit: String,
    ) {
        fun requestHex(): String = String.format("01%02X", id)

        /**
         * Decodes the PID's data bytes from a mode-01 response payload.
         * Returns null when the bytes do not cover the PID or the value is
         * outside the decodable range.
         */
        fun decode(data: ByteArray): Int? = when (id) {
            // Speed: single byte, km/h directly.
            0x0D -> data.takeIf { it.size >= 1 }?.let { unsigned(it[0]) }
            // RPM: two bytes, (A*256+B)/4.
            0x0C -> data.takeIf { it.size >= 2 }?.let { ((unsigned(it[0]) * 256) + unsigned(it[1])) / 4 }
            // Coolant: A-40 degrees C.
            0x05 -> data.takeIf { it.size >= 1 }?.let { unsigned(it[0]) - 40 }
            // Engine load: A*100/255 percent.
            0x04 -> data.takeIf { it.size >= 1 }?.let { unsigned(it[0]) * 100 / 255 }
            else -> null
        }
    }

    /** The small, safe, well-defined PID set shipped in v1.3.0. */
    val SUPPORTED_PIDS: List<Pid> = listOf(
        Pid(0x04, "Engine load", "%"),
        Pid(0x05, "Coolant temperature", "°C"),
        Pid(0x0C, "Engine RPM", "rpm"),
        Pid(0x0D, "Vehicle speed", "km/h"),
    )

    private fun unsigned(byte: Byte): Int = byte.toInt() and 0xFF

    /**
     * Splits raw ELM327 stream text into complete responses. Handles the
     * adapter's CRLF (or bare LF) separators, ignores empty lines, drops
     * ">" prompts, and caps at [MAX_LINES] to reject a runaway/garbage feed.
     * Returns the full set plus whether the stream ended cleanly (last line
     * terminated) or was cut off mid-response.
     */
    fun splitResponses(text: String): Pair<List<String>, Boolean> {
        val lines = text.split('\n')
            .map { it.trimEnd('\r') }
            .filter { it.isNotBlank() }
            .filterNot { it.startsWith(">") }
        val complete = lines.isNotEmpty() && !text.trimEnd().endsWith("...") &&
            (text.endsWith("\n") || text.endsWith("\r"))
        return lines.take(MAX_LINES) to complete
    }

    /**
     * Parses one complete mode-01 response payload (e.g. "41 0D 64" or
     * "410D64") into a supported PID's decoded value. Returns null when the
     * response is not a mode-01 reply for a supported PID, or does not carry
     * the data bytes that PID needs (SAE J1979: "41" + PID + N data bytes).
     */
    fun decodeMode01(payload: String): Decoded? {
        val bytes = payload.replace(" ", "").uppercase()
        if (bytes.length < 6 || bytes.length % 2 != 0) return null
        if (bytes.substring(0, 2) != "41") return null
        val pid = bytes.substring(2, 4).toIntOrNull(16) ?: return null
        val supported = SUPPORTED_PIDS.firstOrNull { it.id == pid } ?: return null
        val data = ByteArray((bytes.length - 4) / 2) { i ->
            bytes.substring(4 + i * 2, 6 + i * 2).toInt(16).toByte()
        }
        val value = supported.decode(data) ?: return null
        return Decoded(supported, value)
    }

    data class Decoded(val pid: Pid, val value: Int)

    /**
     * Decodes a mode-03 stored-DTC response ("43" + 2-byte codes, plus a
     * leading count byte in "43 01 ..."). Returns every parseable code
     * handed to [DtcParser]; a count of 0 or a malformed tail yields what
     * decoded so far. Read-only: never mode-04 (clear).
     */
    fun decodeMode03Dtc(payload: String): List<DtcParser.DtcResult.Code> {
        val bytes = payload.replace(" ", "").uppercase()
        if (bytes.length < 4 || bytes.substring(0, 2) != "43") return emptyList()
        var offset = 2
        // SAE J1979: first byte is the DTC count; 0 means none stored.
        val count = bytes.substring(offset, offset + 2).toIntOrNull(16) ?: return emptyList()
        if (count == 0) return emptyList()
        offset += 2
        val codes = mutableListOf<DtcParser.DtcResult.Code>()
        while (offset + 3 < bytes.length && codes.size < count) {
            val hi = bytes.substring(offset, offset + 2).toIntOrNull(16) ?: break
            val lo = bytes.substring(offset + 2, offset + 4).toIntOrNull(16) ?: break
            val letter = when (hi shr 6) { 0 -> 'P'; 1 -> 'C'; 2 -> 'B'; else -> 'U' }
            val code = letter + ((hi and 0x30) shr 4).toString() +
                (hi and 0x0F).toString(16).uppercase().padStart(1, '0') +
                lo.toString(16).uppercase().padStart(2, '0')
            (DtcParser.parse(code) as? DtcParser.DtcResult.Code)?.let { codes += it }
            offset += 4
        }
        return codes
    }

    /**
     * Decodes a mode-09 PID 0x02 VIN response ("49 02 01 <17 ASCII bytes>"
     * -- the 0x01 is the message number of the first fragment; multi-fragment
     * answers are joined by the caller). Returns null for anything else.
     */
    fun decodeVin(payload: String): String? {
        val bytes = payload.replace(" ", "").uppercase()
        if (bytes.length < 4 || bytes.substring(0, 2) != "49") return null
        if (bytes.substring(2, 4) != "02") return null
        val data = bytes.substring(4)
        // The first data byte is the fragment/message number, not VIN text.
        if (data.length < 2 || data.length % 2 != 0 || (data.length - 2) / 2 < 17) return null
        val vin = data.substring(2)
        val chars = CharArray(vin.length / 2) { i ->
            vin.substring(i * 2, i * 2 + 2).toIntOrNull(16)?.toChar() ?: return null
        }
        return String(chars).take(17).takeIf { it.all { c -> c.isLetterOrDigit() } }
    }

    /**
     * Joins multi-fragment mode-09 PID 0x02 replies: each fragment's first
     * data byte is a message number (1, 2, 3…); returns the assembled VIN
     * once 17 characters are collected, or null while more fragments are
     * still expected. Read-only decode only.
     */
    fun decodeVinFragments(payloads: List<String>): String? {
        val chars = StringBuilder()
        val seen = HashSet<Int>()
        for (payload in payloads) {
            val bytes = payload.replace(" ", "").uppercase()
            if (bytes.length < 6 || bytes.substring(0, 2) != "49" || bytes.substring(2, 4) != "02") continue
            val frag = bytes.substring(4, 6).toIntOrNull(16) ?: continue
            if (!seen.add(frag)) continue
            for (i in 6 until bytes.length step 2) {
                if (i + 1 >= bytes.length) break
                bytes.substring(i, i + 2).toIntOrNull(16)?.let { chars.append(it.toChar()) }
            }
        }
        return if (chars.length >= 17) chars.substring(0, 17).takeIf { it.all { c -> c.isLetterOrDigit() } } else null
    }

    private const val MAX_LINES = 200
}