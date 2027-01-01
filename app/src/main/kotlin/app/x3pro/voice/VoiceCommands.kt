package app.x3pro.voice

/**
 * Voice commands (v1.18.0). Recognition is Android's SpeechRecognizer; this
 * file is the pure part -- turning recognised text into an action -- so it can
 * be unit-tested without a device.
 *
 * Deliberately a small fixed grammar in English, French and Arabic rather than
 * an NLU dependency: the car only needs navigate / call / open / transport.
 */
object VoiceCommands {

    sealed interface Command {
        data class Navigate(val destination: String) : Command
        data class Call(val name: String) : Command
        data class Open(val app: String) : Command
        data object PlayPause : Command
        data object Next : Command
        data object Previous : Command
        data class Unknown(val text: String) : Command
    }

    private val NAV = listOf("navigate to ", "go to ", "drive to ", "take me to ", "aller à ", "aller a ", "conduire à ", "navigue vers ", "اذهب إلى ", "قُد إلى ")
    private val CALL = listOf("call ", "phone ", "appelle ", "appeler ", "اتصل بـ ", "اتصل ")
    private val OPEN = listOf("open ", "launch ", "start ", "ouvre ", "ouvrir ", "lancer ", "افتح ")

    private val PLAY_PAUSE = setOf("pause", "resume", "play", "stop", "mets pause", "pause musique", "reprends", "joue", "إيقاف", "متابعة", "تشغيل")
    private val NEXT = setOf("next", "next track", "skip", "chanson suivante", "suivant", "piste suivante", "التالي", "الأغنية التالية")
    private val PREVIOUS = setOf("previous", "previous track", "go back", "précédent", "chanson précédente", "السابق", "الأغنية السابقة")

    private fun normalize(raw: String): String = raw.trim().lowercase()
        .replace(Regex("\\s+"), " ")

    /** Parses [raw] recognised speech into a [Command]; never throws. */
    fun parse(raw: String): Command {
        val text = normalize(raw)
        if (text.isEmpty()) return Command.Unknown(raw)

        if (text in NEXT) return Command.Next
        if (text in PREVIOUS) return Command.Previous
        if (text in PLAY_PAUSE) return Command.PlayPause

        fun after(prefixes: List<String>): String? =
            prefixes.firstOrNull { text.startsWith(it) }?.let { text.removePrefix(it).trim() }

        after(NAV)?.takeIf { it.isNotEmpty() }?.let { return Command.Navigate(it) }
        after(CALL)?.takeIf { it.isNotEmpty() }?.let { return Command.Call(it) }
        after(OPEN)?.takeIf { it.isNotEmpty() }?.let { return Command.Open(it) }
        return Command.Unknown(raw)
    }

    /**
     * Best match of a spoken [query] against candidate [labels]: exact first,
     * then contains, then prefix. Null when nothing scores.
     */
    fun bestMatch(query: String, labels: List<String>): String? {
        val q = normalize(query)
        if (q.isEmpty()) return null
        labels.firstOrNull { normalize(it) == q }?.let { return it }
        return labels.firstOrNull { normalize(it).contains(q) || q.contains(normalize(it)) }
            ?: labels.firstOrNull { normalize(it).startsWith(q.take(4)) }
    }
}
