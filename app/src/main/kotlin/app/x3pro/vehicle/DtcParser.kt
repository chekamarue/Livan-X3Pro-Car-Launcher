package app.x3pro.vehicle

/**
 * Phase 4 of docs/NEXT_VERSION_ROADMAP.md (v1.3.0): a pure, offline SAE J2012
 * diagnostic trouble code (DTC) parser and explainer. No Android imports, no
 * permissions, no Bluetooth -- deterministic text in, structured result out,
 * exactly like [app.x3pro.voice.CommandParser]. Wiring to a real OBD-II
 * adapter (read-only ELM327 mode 01) happens later, behind explicit opt-in.
 *
 * Design rules:
 * - Only accept well-formed DTCs: a 22-escaped base letter from [PBCUM]
 *   followed by three hex digits, with an optional SAE J2012-DA status digit
 *   ("P0123-4"). Anything else returns [DtcResult.Invalid].
 * - "P0" codes are generic (SAE-defined); "P1".. are manufacturer-specific,
 *   and we say so instead of pretending to know them.
 * - Every description shown here is generic OBD-II knowledge; nothing is
 *   vehicle-specific and nothing is safety-critical advice.
 * - Read-only: the parser only explains codes. It never clears faults, never
 *   writes to the ECU, and never claims to fix anything.
 */
object DtcParser {

    enum class Category { POWERTRAIN, CHASSIS, BODY, NETWORK }

    /** What the first base-letter character of a code means. */
    enum class System { POWERTRAIN, CHASSIS, BODY, NETWORK }

    /** What the second character (0-3) means. */
    enum class Genericity { GENERIC, MANUFACTURER_SPECIFIC }

    sealed class DtcResult {
        data class Invalid(val input: String) : DtcResult()

        data class Code(
            val raw: String,
            val body: String,
            val system: System,
            val genericity: Genericity,
            val area: Category,
            val description: String?,
            val subDescription: String? = null,
        ) : DtcResult()
    }

    fun parse(raw: String): DtcResult {
        val input = raw.trim()
        // Optional SAE J2012-DA status digit suffix ("P0123-4") plus an
        // optional 0x prefix -- both stripped before validation.
        val body = input
            .removePrefix("0x")
            .removePrefix("0X")
            .substringBefore('-')
            .uppercase()
        if (!body.matches(Regex("[PBCU][0-9A-F]{4}"))) return DtcResult.Invalid(input)

        val first = body[0]
        val second = body[1]
        val system = when (first) {
            'P' -> System.POWERTRAIN
            'B' -> System.BODY
            'C' -> System.CHASSIS
            else -> System.NETWORK // U: network
        }
        val area = when (first) {
            'P' -> Category.POWERTRAIN
            'B' -> Category.BODY
            'C' -> Category.CHASSIS
            else -> Category.NETWORK
        }
        val genericity =
            if (first == 'P' && second == '0') Genericity.GENERIC else Genericity.MANUFACTURER_SPECIFIC

        val description = when {
            genericity == Genericity.MANUFACTURER_SPECIFIC -> null
            first == 'P' -> powertrainDescription(body)
            first == 'B' -> bodyDescription(body)
            first == 'C' -> chassisDescription(body)
            else -> networkDescription(body)
        }

        return DtcResult.Code(
            raw = input,
            body = body,
            system = system,
            genericity = genericity,
            area = area,
            description = description,
        )
    }

    // ---- Generic sub-ranges ----
    //
    // SAE J2012 code shape: one base letter (P/C/B/U) + 4 hex digits
    // (d0 d1 d2 d3). For generic (P0) codes the subsystem is d1: P01xx
    // fuel/air, P02xx injectors, P03xx ignition/misfire, P04xx auxiliary
    // emissions, P05xx speed/idle control, P06xx computer output,
    // P07xx/P08xx transmission. B/C/U use d1 the same way.

    private fun powertrainDescription(code: String): String? {
        val digits = code.substring(1) // 4 hex digits
        return when (digits[1]) {
            '1' -> "Fuel and air metering"
            '2' -> "Fuel and air metering (injector circuit)"
            '3' -> "Ignition system or misfire"
            '4' -> "Auxiliary emission controls"
            '5' -> "Vehicle speed control and idle speed control"
            '6' -> "Computer output circuit or output signal circuit"
            '7' -> "Transmission"
            '8' -> "Transmission (specific)"
            '0' -> "Fuel or air metering circuit (generic)"
            else -> null
        }
    }

    private fun bodyDescription(code: String): String? = when (code.substring(1)[1]) {
        '1' -> "Body: seat belt or restraint system"
        '2' -> "Body: lighting circuit"
        '3' -> "Body: vehicle speed-related system"
        '4' -> "Body: accessory vehicle control"
        '5' -> "Body: instrument panel"
        '6' -> "Body: information system"
        '7' -> "Body: communication system"
        '8' -> "Body: vehicle configuration"
        else -> "Body: generic (e.g. airbag, restraint or lighting circuit)"
    }

    private fun chassisDescription(code: String): String? = when (code.substring(1)[1]) {
        '1' -> "Chassis: vehicle speed sensor or wheel speed"
        '2' -> "Chassis: steering system"
        '3' -> "Chassis: brake system (e.g. ABS)"
        else -> "Chassis: generic"
    }

    private fun networkDescription(code: String): String? = when (code.substring(1)[1]) {
        '1' -> "Network: communication bus (CAN) fault"
        '2' -> "Network: communication bus (CAN) fault (specific)"
        else -> "Network: generic communication fault"
    }
}