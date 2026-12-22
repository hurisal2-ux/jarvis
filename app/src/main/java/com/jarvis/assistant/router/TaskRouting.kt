package com.jarvis.assistant.router

/**
 * Decides whether a request is only a question or small talk (answered by the chat model, which streams its reply) or
 * something to do on the phone. In the first versions every request went to phone control, which can also answer
 * questions; later only requests starting with a known verb did, so "find a CCNA course on YouTube", "message mum" or
 * "check my notifications" went to a chat model that cannot touch the phone. Now phone control is the default again,
 * and only a plain question that mentions nothing on the phone goes to chat.
 */
object TaskRouting {
    private val OPENERS = setOf(
        "what", "whats", "who", "whos", "why", "how", "when", "where", "which", "whose", "is", "are", "was", "were",
        "do", "does", "did", "can", "could", "should", "would", "will", "tell", "explain", "define", "describe",
        "calculate", "translate", "summarize", "summarise", "write", "hello", "hi", "thanks", "thank", "good",
        "kya", "kaun", "kyun", "kyon", "kaise", "kab", "kahan", "kitna", "kitne", "kitni", "batao", "samjhao",
        // Korean questions and small talk
        "뭐", "뭐야", "뭐지", "무엇", "왜", "어떻게", "어떤", "어때", "언제", "어디", "누구", "누가", "몇", "얼마",
        "알려줘", "알려주세요", "설명해", "설명해줘", "번역해줘", "요약해줘", "계산해줘", "추천해줘", "써줘",
        "안녕", "안녕하세요", "고마워", "고마워요", "감사합니다", "너는", "넌", "오늘", "지금",
    )

    /** Words that point at something on the phone: such a request needs phone control even when phrased as a question. */
    private val PHONE_WORDS = setOf(
        "screen", "notification", "notifications", "message", "messages", "whatsapp", "telegram", "instagram", "facebook",
        "app", "apps", "settings", "setting", "youtube", "call", "calls", "contact", "contacts", "email", "emails", "mail",
        "gmail", "inbox", "photo", "photos", "picture", "pictures", "gallery", "camera", "alarm", "reminder", "calendar",
        "wifi", "bluetooth", "open", "play", "send", "text", "chat", "chats", "spotify", "maps", "chrome", "video",
        "videos", "song", "songs", "music", "download", "downloads", "install", "tap", "click", "scroll", "type",
        "phone", "volume", "brightness", "flashlight", "torch", "battery", "storage",
        // Current information is looked up on the phone (a search), not guessed by the chat model.
        "weather", "news", "score", "traffic", "price", "stock",
        // Korean words that point at the phone
        "kakaotalk", "카톡", "카카오톡", "화면", "알림", "메시지", "문자", "전화", "통화", "사진", "앱", "열어", "보내",
        "검색", "검색해", "소리", "지도", "마이크", "연락처", "주소록", "이메일", "일정", "음성", "카메라", "설정", "와이파이",
        "블루투스", "손전등", "배터리", "알람", "타이머", "음악", "노래", "영상", "사진첩",
        "번호", "전화번호", "휴대폰", "핸드폰", "폰", "찾아", "찾아줘", "불러줘", "켜줘", "꺼줘", "켜", "꺼", "잠금", "잠궈",
        "잠궈줘", "최근", "알림창", "볼륨", "음량", "밝기", "루틴", "날씨", "일시정지", "재생", "다음곡", "이전곡", "타이핑", "입력",
        "눌러", "눌러줘", "열려", "보여줘", "실행해"
    )

    /** "messaged", "called", "playing": a phone word in any of its common forms. */
    private fun mentionsPhone(w: String) = w in PHONE_WORDS ||
        listOf("s", "d", "ed", "ing", "er").any { end -> w.endsWith(end) && w.dropLast(end.length) in PHONE_WORDS }

    /** True when [text] is a question or chat that needs nothing done on the phone. */
    fun isConversation(text: String): Boolean {
        val words = Lexicon.clean(text).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return false
        if (words.any(::mentionsPhone)) return false
        return words.first() in OPENERS
    }
}
