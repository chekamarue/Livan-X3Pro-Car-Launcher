package app.x3pro.prayer

/**
 * Named calculation methods: standard published angle tables (MWl,
 * ISNA, Umm al-Qura, Egyptian, Karachi, Tehran, Jafari, Turkey,
 * Morocco, Algeria, Tunisia, UOIF, Indonesia, Singapore, Dubai,
 * Qatar, Kuwait, Makkah). Keyed by stable string so preferences
 * survive renames.
 */
object PrayerMethods {
    data class Method(val key: String, val params: PrayerParams)

    val ALL: List<Method> = listOf(
        Method("makkah", PrayerParams(18.5, 0.0, 90.0, 0.0)),
        Method("mwl", PrayerParams(18.0, 17.0, 0.0, 0.0)),
        Method("isna", PrayerParams(15.0, 15.0, 0.0, 0.0)),
        Method("egypt", PrayerParams(19.5, 17.5, 0.0, 0.0)),
        Method("karachi", PrayerParams(18.0, 18.0, 0.0, 0.0)),
        Method("tehran", PrayerParams(17.7, 14.0, 0.0, 4.5)),
        Method("jafari", PrayerParams(16.0, 14.0, 0.0, 4.0)),
        Method("dubai", PrayerParams(18.5, 18.5, 0.0, 0.0)),
        Method("qatar", PrayerParams(18.0, 0.0, 90.0, 0.0)),
        Method("kuwait", PrayerParams(18.0, 17.5, 0.0, 0.0)),
        Method("turkey", PrayerParams(18.0, 16.93, 0.0, 0.0)),
        Method("morocco", PrayerParams(19.09, 17.0, 0.0, 0.0)),
        Method("algeria", PrayerParams(18.0, 17.0, 0.0, 0.0)),
        Method("tunisia", PrayerParams(18.0, 18.0, 0.0, 0.0)),
        Method("uoif", PrayerParams(12.0, 12.0, 0.0, 0.0)),
        Method("indonesia", PrayerParams(20.0, 18.0, 0.0, 0.0)),
        Method("singapore", PrayerParams(20.0, 18.0, 0.0, 0.0)),
    )

    fun params(key: String): PrayerParams =
        (ALL.firstOrNull { it.key == key } ?: ALL[1]).params
}
