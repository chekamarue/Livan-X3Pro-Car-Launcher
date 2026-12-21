package app.x3pro.voice

/**
 * Phase 3 of docs/NEXT_VERSION_ROADMAP.md (v1.2.0): a pure, offline text
 * command parser. No Android imports, no microphone, no permissions -- just
 * deterministic text in, structured intent out. Wiring to real actions
 * (tile taps, media transport, trip summary) happens in a later phase once
 * the phrase sets have been reviewed.
 *
 * Design rules:
 * - Match on normalized text (lowercase, punctuation stripped, whitespace
 *   collapsed) so "Open  YouTube!" and "open youtube" behave the same.
 * - Never guess: ambiguous or unknown phrases return [Parsed.Unclear] or
 *   [Parsed.Unknown], never a best-effort action. Accidental actions while
 *   driving are the main risk this phase must avoid.
 * - Phrase tables are pure data here; localization of the phrase sets is a
 *   later step (the parser takes the table as input, so any language can be
 *   supplied without touching this code).
 */
object CommandParser {

    /** What the caller asked for, in stable ids the app already acts on. */
    sealed class Intent {
        data class OpenApp(val appId: String) : Intent()
        data class Media(val action: MediaAction) : Intent()
        data object TripSummary : Intent()
        data class Dial(val query: String) : Intent()
    }

    enum class MediaAction { Play, Pause, Toggle, Next, Previous }

    /** Result of [parse]: the matched intent plus what was consumed. */
    sealed class Parsed {
        data class Match(val intent: Intent, val matchedText: String) : Parsed()
        data class Unclear(val candidates: List<Intent>) : Parsed()
        data class Unknown(val text: String) : Parsed()
    }

    /**
     * Phrase tables: stable app ids and media/trip/dial phrases per locale.
     * Kept as pure data so tests can assert parity and callers can extend
     * languages without changing parsing logic.
     */
    data class Phrases(
        val openPrefixes: List<String>,
        val appNames: Map<String, List<String>>,
        val mediaPhrases: Map<MediaAction, List<String>>,
        val tripPhrases: List<String>,
        val dialPrefixes: List<String>,
    )

    /** English tables (the shipped default). */
    val ENGLISH = Phrases(
        openPrefixes = listOf("open", "launch", "start"),
        appNames = linkedMapOf(
            "android_auto" to listOf("android auto"),
            "phone_screen" to listOf("phone screen", "phone"),
            "youtube" to listOf("youtube"),
            "contacts" to listOf("contacts", "contact list"),
            "radio" to listOf("radio"),
            "quran" to listOf("quran", "koran"),
        ),
        mediaPhrases = mapOf(
            MediaAction.Play to listOf("play", "play music"),
            MediaAction.Pause to listOf("pause", "pause music"),
            MediaAction.Toggle to listOf("toggle play", "play pause"),
            MediaAction.Next to listOf("next track", "next song", "skip"),
            MediaAction.Previous to listOf("previous track", "previous song", "go back"),
        ),
        tripPhrases = listOf("trip summary", "show trip", "trip stats"),
        dialPrefixes = listOf("call", "dial"),
    )

    fun normalize(text: String): String = text
        .lowercase()
        .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    /**
     * Parses [text] against [phrases]. Returns [Parsed.Unknown] when nothing
     * matches, [Parsed.Unclear] when several distinct intents match (the
     * caller must then ask, never act), and [Parsed.Match] otherwise.
     */
    fun parse(text: String, phrases: Phrases = ENGLISH): Parsed {
        val normalized = normalize(text)
        if (normalized.isEmpty()) return Parsed.Unknown(text)

        // Collect (intent, matchedText) pairs; several phrase strings may map
        // to the *same* intent (e.g. "radio" and "the radio" both -> the radio
        // tile), which is still a match. Only genuinely different intents make
        // the input ambiguous.
        val matches = mutableListOf<Pair<Intent, String>>()

        // Open <app>
        for (prefix in phrases.openPrefixes) {
            if (normalized.startsWith("$prefix ")) {
                val rest = normalized.removePrefix("$prefix ").trim()
                val appId = phrases.appNames.entries
                    .firstOrNull { (_, names) -> names.any { it == rest } }?.key
                if (appId != null) {
                    matches += Intent.OpenApp(appId) to "$prefix $rest"
                }
            }
        }

        // Media commands (exact phrase match only -- no fuzzy media actions,
        // since a wrong skip while driving is worse than no action).
        for ((action, list) in phrases.mediaPhrases) {
            if (list.any { it == normalized }) {
                matches += Intent.Media(action) to normalized
            }
        }

        // Trip summary
        if (phrases.tripPhrases.any { it == normalized }) {
            matches += Intent.TripSummary to normalized
        }

        // Call/dial <query>: everything after the prefix is the query.
        for (prefix in phrases.dialPrefixes) {
            if (normalized.startsWith("$prefix ")) {
                val query = normalized.removePrefix("$prefix ").trim()
                if (query.isNotEmpty()) {
                    matches += Intent.Dial(query) to "$prefix $query"
                }
            }
        }

        if (matches.isEmpty()) return Parsed.Unknown(text)
        val distinctIntents = matches.map { it.first }.distinct()
        if (distinctIntents.size > 1) return Parsed.Unclear(distinctIntents)
        // Longest matched phrase wins when several spellings of one intent hit.
        val best = matches.maxByOrNull { it.second.length }
        return Parsed.Match(best!!.first, best.second)
    }
}