package app.x3pro.video

/**
 * Authentic du'as from the Qur'an and Sunnah (as collected in Hisn al-Muslim),
 * plus the morning/evening and travel adhkar that fit the card, rotated on
 * the car home screen one per minute. Travel ones come first since this is
 * shown in a car. Arabic only; [source] is the reference, shown under the du'a.
 */
internal data class SunnahDua(val ar: String, val source: String)

internal val SUNNAH_DUAS = listOf(
    // ===== TRAVEL (car screen: these come first) =====
    SunnahDua(
        "كُنَّا إِذَا صَعَدْنَا كَبَّرْنَا، وَإِذَا نَزَلْنَا سَبَّحْنَا",
        "Bukhari 2993",
    ),
    SunnahDua(
        "يُكَبِّرُ عَلَى كُلِّ شَرَفٍ ثَلَاثَ تَكْبِيرَاتٍ، ثُمَّ يَقُولُ: لَا إِلَهَ إِلَّا اللَّهُ وَحْدَهُ لَا شَرِيكَ لَهُ، لَهُ الْمُلْكُ وَلَهُ الْحَمْدُ، وَهُوَ عَلَى كُلِّ شَيْءٍ قَدِيرٌ، آيِبُونَ، تَائِبُونَ، عَابِدُونَ، لِرَبِّنَا حَامِدُونَ، صَدَقَ اللَّهُ وَعْدَهُ، وَنَصَرَ عَبْدَهُ، وَهَزَمَ الْأَحْزَابَ وَحْدَهُ",
        "Bukhari 1797, Muslim 1342",
    ),
    // ===== MORNING/EVENING ADHKAR =====
    SunnahDua(
        "سُبْحَانَ اللَّهِ وَبِحَمْدِهِ، مِائَةَ مَرَّةٍ",
        "Al-Bukhari 6405, Muslim 2691",
    ),
    SunnahDua(
        "لَا إِلَهَ إِلَّا اللَّهُ وَحْدَهُ لَا شَرِيكَ لَهُ، لَهُ الْمُلْكُ وَلَهُ الْحَمْدُ، وَهُوَ عَلَى كُلِّ شَيْءٍ قَدِيرٌ، مِائَةَ مَرَّةٍ إِذَا أَصْبَحَ",
        "Al-Bukhari 2985, 6403",
    ),
    SunnahDua(
        "سُبْحَانَ اللَّهِ وَبِحَمْدِهِ: عَدَدَ خَلْقِهِ، وَرِضَا نَفْسِهِ، وَزِنَةَ عَرْشِهِ، وَمِدَادَ كَلِمَاتِهِ، ثَلَاثَ مَرَّاتٍ إِذَا أَصْبَحَ",
        "Muslim 2726",
    ),
    SunnahDua(
        "اللَّهُمَّ إِنِّي أَسْأَلُكَ عِلْمًا نَافِعًا، وَرِزْقًا طَيِّبًا، وَعَمَلًا مُتَقَبَّلًا، إِذَا أَصْبَحَ",
        "Ibn Majah 925",
    ),
    SunnahDua(
        "قُلْ هُوَ اللَّهُ أَحَدٌ، وَالْمُعَوِّذَتَيْنِ، ثَلَاثَ مَرَّاتٍ إِذَا أَصْبَحَ وَإِذَا أَمْسَى، تَكْفِيكَ مِنْ كُلِّ شَيْءٍ",
        "Abu Dawud 5082",
    ),
    // ===== GENERAL DUA'S =====
    SunnahDua(
        "بِسْمِ اللَّهِ، تَوَكَّلْتُ عَلَى اللَّهِ، وَلَا حَوْلَ وَلَا قُوَّةَ إِلَّا بِاللَّهِ",
        "Abu Dawud 5095, At-Tirmidhi 3426",
    ),
    SunnahDua(
        "رَبَّنَا آتِنَا فِي الدُّنْيَا حَسَنَةً وَفِي الْآخِرَةِ حَسَنَةً وَقِنَا عَذَابَ النَّارِ",
        "Al-Bukhari 6389, Muslim 2690",
    ),
    SunnahDua(
        "اللَّهُمَّ إِنِّي أَسْأَلُكَ الْهُدَى وَالتُّقَى وَالْعَفَافَ وَالْغِنَى",
        "Muslim 2721",
    ),
    SunnahDua(
        "يَا مُقَلِّبَ الْقُلُوبِ ثَبِّتْ قَلْبِي عَلَى دِينِكَ",
        "At-Tirmidhi 3522",
    ),
    SunnahDua(
        "اللَّهُمَّ إِنَّكَ عَفُوٌّ كَرِيمٌ تُحِبُّ الْعَفْوَ فَاعْفُ عَنِّي",
        "At-Tirmidhi 3513",
    ),
    SunnahDua(
        "اللَّهُمَّ أَعِنِّي عَلَى ذِكْرِكَ وَشُكْرِكَ وَحُسْنِ عِبَادَتِكَ",
        "Abu Dawud 1522, An-Nasa'i 1303",
    ),
    SunnahDua(
        "لَا إِلَهَ إِلَّا أَنْتَ سُبْحَانَكَ إِنِّي كُنْتُ مِنَ الظَّالِمِينَ",
        "At-Tirmidhi 3505",
    ),
    SunnahDua(
        "اللَّهُمَّ اغْفِرْ لِي، وَارْحَمْنِي، وَاهْدِنِي، وَعَافِنِي، وَارْزُقْنِي",
        "Muslim 2697",
    ),
    SunnahDua(
        "رَبِّ اغْفِرْ لِي وَتُبْ عَلَيَّ، إِنَّكَ أَنْتَ التَّوَّابُ الرَّحِيمُ",
        "Abu Dawud 1516",
    ),
    SunnahDua(
        "اللَّهُمَّ إِنِّي أَسْأَلُكَ الْعَافِيَةَ فِي الدُّنْيَا وَالْآخِرَةِ",
        "Abu Dawud 5074, Ibn Majah 3871",
    ),
    SunnahDua(
        "اللَّهُمَّ إِنِّي أَعُوذُ بِكَ مِنَ الْهَمِّ وَالْحَزَنِ، وَالْعَجْزِ وَالْكَسَلِ، وَالْبُخْلِ وَالْجُبْنِ، وَضَلَعِ الدَّيْنِ وَغَلَبَةِ الرِّجَالِ",
        "Al-Bukhari 6369",
    ),
    SunnahDua(
        "بِسْمِ اللَّهِ الَّذِي لَا يَضُرُّ مَعَ اسْمِهِ شَيْءٌ فِي الْأَرْضِ وَلَا فِي السَّمَاءِ وَهُوَ السَّمِيعُ الْعَلِيمُ، ثَلَاثَ مَرَّاتٍ",
        "Abu Dawud 5088, At-Tirmidhi 3388",
    ),
    SunnahDua(
        "أَعُوذُ بِكَلِمَاتِ اللَّهِ التَّامَّاتِ مِنْ شَرِّ مَا خَلَقَ، ثَلَاثَ مَرَّاتٍ",
        "Muslim 2708",
    ),
    SunnahDua(
        "رَضِيتُ بِاللَّهِ رَبًّا، وَبِالْإِسْلَامِ دِينًا، وَبِمُحَمَّدٍ رَسُولًا، ثَلَاثَ مَرَّاتٍ",
        "Abu Dawud 5072, At-Tirmidhi 3389",
    ),
    SunnahDua(
        "سُبْحَانَ اللَّهِ وَبِحَمْدِهِ، سُبْحَانَ اللَّهِ الْعَظِيمِ",
        "Al-Bukhari 6406, Muslim 2694",
    ),
    SunnahDua(
        "سُبْحَانَ اللَّهِ، وَالْحَمْدُ لِلَّهِ، وَلَا إِلَهَ إِلَّا اللَّهُ، وَاللَّهُ أَكْبَرُ",
        "Muslim 2137",
    ),
    SunnahDua(
        "لَا حَوْلَ وَلَا قُوَّةَ إِلَّا بِاللَّهِ",
        "Al-Bukhari 4205, Muslim 2704",
    ),
    SunnahDua(
        "اللَّهُمَّ صَلِّ وَسَلِّمْ عَلَى نَبِيِّنَا مُحَمَّدٍ، عَشْرَ مَرَّاتٍ",
        "Various",
    ),
)

/** How long a du'a stays up before the next one comes on by itself. */
internal const val SUNNAH_DUA_INTERVAL_MS = 60_000L

/** Where to start in [SUNNAH_DUAS]: follows the wall-clock minute, so a rebuilt screen doesn't restart at the first one. */
internal fun initialSunnahDuaIndex(nowMs: Long = System.currentTimeMillis()): Int =
    ((nowMs / SUNNAH_DUA_INTERVAL_MS) % SUNNAH_DUAS.size).toInt()