package com.jarvis.assistant.router

import java.text.Normalizer

/**
 * Turns what the speech recognizer heard (English, Hinglish in Roman letters, Devanagari, or Korean) into one plain,
 * lower-case form the command parser can match. Pure logic, no Android classes.
 */
object Lexicon {
    private const val DEVANAGARI_DIGITS = "०१२३४५६७८९"
    private val AM_PM = Regex("""\b([ap])\.\s?m\b\.?""")
    private val PUNCTUATION = Regex("""[^\p{L}\p{M}\p{N}:+\s]""")
    private val LEADING_PHRASES = listOf("can you", "could you", "would you", "will you", "can u")
    private val LEADING = setOf("hey", "hi", "ok", "okay", "jarvis", "please", "plz", "pls", "kindly", "zara", "jara", "mujhe",
        "헤이", "자비스", "제발", "좀")
    private val TRAILING = setOf("please", "plz", "pls", "na", "yaar", "jaldi", "now", "abhi", "제발", "좀")

    /**
     * Devanagari spellings are matched without nukta, so keys and input go through [devKey]. Only text that
     * actually contains Devanagari is decomposed: NFD would split Hangul syllables into Jamo and break Korean words.
     */
    private fun devKey(s: String) = if (s.any { it in '\u0900'..'\u097F' })
        Normalizer.normalize(s, Normalizer.Form.NFD).replace("\u093C", "") else s

    private val WORDS: Map<String, String> = mapOf(
        // verbs and helpers
        "खोलो" to "kholo", "खोल" to "kholo", "खोलिए" to "kholo", "खोलें" to "kholo", "खोलना" to "kholo",
        "चालू" to "chalu", "शुरू" to "shuru", "बंद" to "band", "बन्द" to "band",
        "करो" to "karo", "करें" to "karo", "कीजिए" to "karo", "कीजिये" to "karo", "कर" to "kar",
        "दो" to "do", "दीजिए" to "do", "दीजिये" to "do",
        "चलाओ" to "chalao", "चला" to "chala", "बजाओ" to "bajao", "बजा" to "baja",
        "रोको" to "roko", "रुको" to "roko", "रोक" to "roko",
        "बढ़ाओ" to "badhao", "बढाओ" to "badhao", "बढ़ा" to "badha", "घटाओ" to "ghatao", "घटा" to "ghata", "कम" to "kam",
        "जलाओ" to "jalao", "जला" to "jala", "बुझाओ" to "bujhao", "बुझा" to "bujha",
        "लगाओ" to "lagao", "लगा" to "laga", "जाओ" to "jao", "जा" to "ja", "चलो" to "chalo",
        "दिखाओ" to "dikhao", "दिखा" to "dikha", "बताओ" to "batao", "बता" to "bata",
        "ओपन" to "open", "कॉल" to "call", "डायल" to "dial", "लॉन्च" to "launch", "स्टार्ट" to "start", "ऑन" to "on", "ऑफ" to "off", "बैक" to "back",
        "होम" to "home", "पीछे" to "peeche", "वापस" to "wapas", "ऊपर" to "upar", "उपर" to "upar", "नीचे" to "neeche",
        "स्क्रॉल" to "scroll", "स्क्रीनशॉट" to "screenshot", "सर्च" to "search", "खोजो" to "khojo", "ढूंढो" to "dhundo",
        "को" to "ko", "का" to "ka", "में" to "mein", "पर" to "par", "पे" to "pe", "क्या" to "kya", "है" to "hai", "हैं" to "hain",
        "कितने" to "kitne", "कितनी" to "kitni", "आज" to "aaj", "बजे" to "baje",
        // device words
        "आवाज़" to "awaaz", "आवाज" to "awaaz", "वॉल्यूम" to "volume", "वोल्यूम" to "volume", "म्यूट" to "mute", "अनम्यूट" to "unmute",
        "टॉर्च" to "torch", "टोर्च" to "torch", "फ्लैशलाइट" to "flashlight",
        "म्यूजिक" to "music", "म्यूज़िक" to "music", "गाना" to "gaana", "गाने" to "gaana", "अगला" to "agla", "पिछला" to "pichla",
        "टाइमर" to "timer", "अलार्म" to "alarm", "मिनट" to "minute", "घंटा" to "ghanta", "घंटे" to "ghante", "सेकंड" to "second",
        "सुबह" to "subah", "शाम" to "shaam", "रात" to "raat", "दोपहर" to "dopahar", "टाइम" to "time", "बैटरी" to "battery",
        "वाईफाई" to "wifi", "वाईफ़ाई" to "wifi", "वाई-फाई" to "wifi", "ब्लूटूथ" to "bluetooth", "जार्विस" to "jarvis", "जारविस" to "jarvis",
        // apps
        "यूट्यूब" to "youtube", "व्हाट्सएप" to "whatsapp", "व्हाट्सऐप" to "whatsapp", "वाट्सएप" to "whatsapp", "वॉट्सएप" to "whatsapp",
        "व्हाट्सअप" to "whatsapp", "इंस्टाग्राम" to "instagram", "फेसबुक" to "facebook", "क्रोम" to "chrome", "कैमरा" to "camera",
        "सेटिंग" to "settings", "सेटिंग्स" to "settings", "सेटिंगस" to "settings", "गूगल" to "google", "मैप" to "maps", "मैप्स" to "maps",
        "जीमेल" to "gmail", "टेलीग्राम" to "telegram", "स्पॉटिफाई" to "spotify", "कैलकुलेटर" to "calculator", "गैलरी" to "gallery",
        "फोटो" to "photos", "फोटोज" to "photos", "फोन" to "phone", "मैसेज" to "messages", "मैसेजेस" to "messages", "प्ले" to "play",
        "स्टोर" to "store", "नेटफ्लिक्स" to "netflix", "अमेज़न" to "amazon", "अमेजन" to "amazon", "पेटीएम" to "paytm", "फोनपे" to "phonepe",
        "ट्विटर" to "twitter", "स्नैपचैट" to "snapchat", "घड़ी" to "clock", "घडी" to "clock",
    ).mapKeys { devKey(it.key) }

    /**
     * Korean nouns and names -> the plain English tokens the parser already matches. Order-free words only: Korean
     * verb endings that decide the command ("열어", "틀어", "검색해", "전화 걸어") are matched by FastCommandRouter itself.
     */
    private val KO: Map<String, String> = mapOf(
        // apps and services
        "유튜브" to "youtube", "유튜브에서" to "youtube", "카카오톡" to "kakaotalk", "카톡" to "kakaotalk",
        "왓츠앱" to "whatsapp", "와츠앱" to "whatsapp", "인스타그램" to "instagram", "인스타" to "instagram",
        "페이스북" to "facebook", "크롬" to "chrome", "지메일" to "gmail", "구글" to "google", "네이버" to "naver",
        "카카오맵" to "kakaomap", "카카오지도" to "kakaomap", "카카오t" to "kakaot", "토스" to "toss", "쿠팡" to "coupang",
        "피클" to "pickle", "밴드" to "band",
        // device words
        "손전등" to "flashlight", "플래시" to "flashlight", "플래쉬" to "flashlight", "토치" to "torch",
        "볼륨" to "volume", "음량" to "volume", "소리" to "volume", "음소거" to "mute", "무음" to "mute",
        "음악" to "music", "노래" to "music",
        "스크롤" to "scroll", "스크롤해" to "scroll", "스크롤해줘" to "scroll", "스크린샷" to "screenshot",
        "잠금" to "lock", "잠궈" to "lock", "잠궈줘" to "lock", "화면잠금" to "screen lock",
        "화면" to "screen", "위로" to "up", "아래로" to "down", "밑으로" to "down", "왼쪽" to "left", "오른쪽" to "right",
        "뒤로" to "back", "홈" to "home", "홈으로" to "home", "가" to "jao", "가줘" to "jao", "가세요" to "jao",
        "카메라" to "camera", "설정" to "settings", "와이파이" to "wifi", "블루투스" to "bluetooth",
        "타이머" to "timer", "알람" to "alarm",
        // more Korean nouns and spellings
        "후레쉬" to "flashlight", "후래쉬" to "flashlight", "스피커" to "volume",
        "스샷" to "screenshot", "캡처" to "screenshot", "캡처해" to "screenshot", "캡처해줘" to "screenshot",
        "캡처해주세요" to "screenshot", "캡처해라" to "screenshot", "캡처해봐" to "screenshot", "화면캡처" to "screenshot",
        "위" to "up", "아래" to "down", "밑" to "down", "뒤로가기" to "back",
        "잠가" to "lock", "잠가줘" to "lock", "잠가주세요" to "lock", "잠그기" to "lock", "잠글래" to "lock",
        "잠궈주세요" to "lock", "잠궈주라" to "lock",
        "빠른" to "quick", "유튜브로" to "youtube", "모드로" to "모드",
    )

    /** Korean particles that stick to the end of a noun ("손전등을", "볼륨이"). Stripped only to find the noun in [KO]. */
    private val KO_PARTICLES = listOf("에서는", "에서", "으로", "한테", "에게", "까지", "부터", "을", "를", "은", "는", "이", "가", "에", "도", "만", "로")

    private fun ko(token: String): String? {
        KO[token]?.let { return it }
        for (p in KO_PARTICLES) {
            if (token.length > p.length && token.endsWith(p)) {
                KO[token.removeSuffix(p)]?.let { return it }
            }
        }
        return null
    }

    /** Lower-case, no punctuation, Devanagari and Korean words turned into the tokens the parser matches, single spaces. */
    fun normalize(raw: String): String {
        var t = devKey(raw.lowercase())
        t = buildString(t.length) {
            for (c in t) {
                val d = DEVANAGARI_DIGITS.indexOf(c)
                append(if (d >= 0) '0' + d else c)
            }
        }
        t = AM_PM.replace(t) { "${it.groupValues[1]}m" }
        t = PUNCTUATION.replace(t, " ")
        return t.split(Regex("\\s+")).filter { it.isNotEmpty() }.mapNotNull { w ->
            WORDS[w]?.let { return@mapNotNull it }
            ko(w)?.let { return@mapNotNull it.ifEmpty { null } }
            w
        }.joinToString(" ")
    }

    /** [normalize] plus politeness words dropped from the start and end ("hey jarvis, can you open youtube please"). */
    fun clean(raw: String): String {
        val words = normalize(raw).split(' ').filter { it.isNotEmpty() }.toMutableList()
        var changed = true
        while (changed && words.isNotEmpty()) {
            changed = false
            val head2 = words.take(2).joinToString(" ")
            if (head2 in LEADING_PHRASES) {
                repeat(2) { words.removeAt(0) }
                changed = true
            } else if (words.first() in LEADING) {
                words.removeAt(0)
                changed = true
            }
        }
        while (words.isNotEmpty() && words.last() in TRAILING) words.removeAt(words.lastIndex)
        return words.joinToString(" ")
    }

    /** True if the text contains Devanagari letters. */
    fun hasDevanagari(text: String) = text.any { it in '\u0900'..'\u097F' }

    /** True if the text contains Hangul letters. */
    fun hasHangul(text: String) = text.any { it in '\uAC00'..'\uD7A3' || it in '\u1100'..'\u11FF' || it in '\u3130'..'\u318F' }
}
