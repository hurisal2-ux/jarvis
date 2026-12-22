package com.jarvis.assistant.router

/**
 * Tells a request with several actions ("open YouTube, search for a CCNA course and open the first video") from a
 * single command. Such requests go to phone control as a whole, so every step is done in order, instead of the fast
 * path running only the first one.
 */
object MultiStep {
    /** A comma between words; not one inside a number such as 1,000. */
    private val COMMA = Regex(""",(?!\d)""")
    private val CONNECTORS = Regex("""\s+(?:(?:and then|and also|after that|uske baad|and|then|also|aur|phir|fir|그리고\s+나서|그리고|그다음|그러고|다음으로)\s+)+""")

    /** Verbs that start an English step. */
    private val VERBS = setOf(
        "open", "launch", "start", "close", "exit", "search", "find", "look", "google", "play", "watch", "pause", "stop",
        "skip", "tap", "click", "press", "select", "choose", "type", "enter", "send", "text", "message", "call", "dial",
        "set", "turn", "switch", "enable", "disable", "increase", "decrease", "raise", "lower", "reduce", "mute",
        "unmute", "go", "scroll", "swipe", "take", "show", "read", "check", "subscribe", "like", "share", "download",
        "install", "add", "remove", "delete", "copy", "paste", "reply", "navigate", "put", "make", "create", "write",
        "record", "lock", "unlock", "save", "book", "order", "move", "change", "pick",
    )

    /** Verbs that end a Hinglish step ("youtube kholo", "ccna course search karo"). */
    private val HI_VERBS = setOf(
        "kholo", "karo", "chalao", "bajao", "lagao", "dhundo", "dhoondo", "khojo", "bhejo", "dabao", "badhao", "ghatao",
        "band", "dikhao", "likho", "suno", "rakho", "hatao",
    )
    private val HI_ENDINGS = listOf("kar do", "khol do", "chala do", "laga do", "bhej do", "dikha do", "badha do", "kam karo",
        "열어", "열어줘", "열어주세요", "보내", "보내줘", "보내주세요", "켜", "켜줘", "꺼", "꺼줘", "검색해", "검색해줘",
        "틀어", "틀어줘", "실행해", "실행해줘", "잠궈", "잠궈줘", "찍어", "찍어줘", "눌러", "눌러줘", "입력해", "입력해줘", "걸어", "걸어줘",
        "열고", "켜고", "끄고", "틀고", "잠그고", "실행하고", "검색하고", "찾고", "보내고", "누르고", "입력하고", "걸고", "찍고", "하고", "만들고",
        "열어서", "켜서", "검색해서", "찾아서", "보내서", "실행해서", "틀어서")

    /** Korean compound connectors keep the verb with the step before ("손전등을 켜고 카메라를 열어줘"). */
    private val KO_SPLIT = Regex("""^(.+?(?:열고|켜고|끄고|틀고|잠그고|실행하고|검색하고|찾고|보내고|누르고|입력하고|걸고|찍고|하고|만들고|열어서|켜서|검색해서|찾아서|보내서|실행해서|틀어서))\s+(.+)$""")

    private fun splitKorean(text: String): List<String> {
        val out = mutableListOf<String>()
        var rest = text.trim()
        while (rest.isNotEmpty()) {
            val m = KO_SPLIT.matchEntire(rest) ?: break
            out += m.groupValues[1].trim()
            rest = m.groupValues[2].trim()
        }
        if (rest.isNotEmpty()) out += rest
        return out
    }

    /** The steps in what the user said, or a single step when it is one command. A comma separates steps like "and". */
    fun steps(raw: String): List<String> {
        val cleaned = Lexicon.clean(raw.replace(COMMA, " and ")).removePrefix("and ")
        val parts = cleaned.split(CONNECTORS).flatMap { splitKorean(it.trim()) }.map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) return listOf(cleaned)
        // "turn on wifi and bluetooth", "search for tom and jerry": a part with no verb belongs to the one before.
        val steps = mutableListOf<String>()
        for (part in parts) {
            if (steps.isEmpty() || isAction(part)) steps += part else steps[steps.lastIndex] = steps.last() + " and " + part
        }
        return steps
    }

    fun count(raw: String): Int = steps(raw).size

    private fun isAction(part: String): Boolean {
        val words = part.split(' ')
        return words.first() in VERBS || words.last() in HI_VERBS || HI_ENDINGS.any { part.endsWith(it) }
    }
}
