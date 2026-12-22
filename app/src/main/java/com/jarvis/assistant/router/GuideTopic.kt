package com.jarvis.assistant.router

enum class GuideTopic {
    DARK_THEME, FONT_SIZE, NOTIFICATIONS;

    companion object {
        private val prefix = Regex("""^(show me how|walk me through|how do i|how can i)(?: |$)""")
        private val appAfter = Regex("""\bnotifications? (?:for|from|in|on) (.+)$""")
        private val size = Regex("""\b(?:text|font) (?:size|bigger|larger|smaller)|\b(?:bigger|larger|smaller) (?:text|font)""")

        // Korean guide requests: "다크 모드 켜는 방법 알려줘", "글씨 크기 바꿔줘", "카톡 알림 설정 방법 알려줘".
        // Each topic has its own cues so ordinary commands ("알림 보여줘", "알림 설정") are not taken as a guide.
        private val koDark = Regex("""다크\s*모드|다크\s*테마|어두운\s*모드|어두운\s*테마|야간\s*모드""")
        private val koDarkCue = Regex("""방법|어떻게|가이드|알려줘|알려주세요|가르쳐줘|바꿔|바꾸|켜는|끄는|켜줘|꺼줘|켜\s*줘|꺼\s*줘|끄|전환|설정|settings|하고\s*싶어""")
        private val koSize = Regex("""글\s*[자씨]\s*크기|텍스트\s*크기|폰트\s*크기|글\s*[자씨]가?\s*(?:더\s*)?(?:크게|작게|커지게|작아지게)|글\s*[자씨]\s*(?:를|을)?\s*(?:크게|작게)""")
        private val koSizeCue = Regex("""방법|어떻게|가이드|알려줘|알려주세요|가르쳐줘|바꿔|바꾸|키워|줄여|크게|작게|설정|settings|하고\s*싶어""")
        private val koNotif = Regex("""알림""")
        private val koNotifPanel = Regex("""^(?:내\s*)?알림(?:창|패널|바|목록|센터)?\s*(?:을|를|좀)?\s*(?:열어|열어줘|열어주세요|열어라|보여줘|보여주세요|보여줘요|내려줘|내려주세요|내려|확인해|확인해줘|확인해주세요|봐|봐줘|열기)?$""")
        private val koNotifCue = Regex("""방법|어떻게|가이드|알려줘|알려주세요|가르쳐줘|바꿔\s*줘|바꿔줘|바꾸는|바꾸고\s*싶어|켜는|끄는|켜줘|꺼줘|끄줘|켜고\s*싶어|끄고\s*싶어|차단|허용|설정해줘|설정해\s*줘|설정해\s*주세요|설정하는|설정하고\s*싶어""")
        private val koAppBefore = Regex("""^(?:내\s+)?(.*?)\s*(?:앱|어플)?\s*(?:의\s*)?알림""")
        private val koThisApp = Regex("""이\s*앱|현재\s*앱""")
        private val koGenericApps = setOf("내", "이", "그", "저", "전체", "모든", "폰", "휴대폰", "핸드폰", "기기", "다른", "새", "앱", "어플", "현재", "일부")

        fun parse(text: String): FastCommand.Guide? {
            val start = prefix.find(text)
            if (start != null) {
                val topic = when {
                    "dark mode" in text || "dark theme" in text -> DARK_THEME
                    size.containsMatchIn(text) -> FONT_SIZE
                    "notification" in text -> NOTIFICATIONS
                    start.groupValues[1] in listOf("show me how", "walk me through") -> null
                    else -> return null
                }
                val app = if ("this app" in text) "this app" else appAfter.find(text)?.groupValues?.get(1)?.removePrefix("the ")?.removeSuffix(" app")
                return FastCommand.Guide(topic, app)
            }
            val topic = when {
                koDark.containsMatchIn(text) && koDarkCue.containsMatchIn(text) -> DARK_THEME
                koSize.containsMatchIn(text) && koSizeCue.containsMatchIn(text) -> FONT_SIZE
                koNotif.containsMatchIn(text) && !koNotifPanel.matches(text) && koNotifCue.containsMatchIn(text) -> NOTIFICATIONS
                else -> return null
            }
            var app: String? = null
            if (topic == NOTIFICATIONS) {
                app = if (koThisApp.containsMatchIn(text)) "this app" else {
                    val candidate = koAppBefore.find(text)?.groupValues?.get(1)?.trim().orEmpty()
                    if (candidate.isNotEmpty() && candidate !in koGenericApps && !koSize.containsMatchIn(candidate) && !koDark.containsMatchIn(candidate)) candidate else null
                }
            }
            return FastCommand.Guide(topic, app)
        }
    }
}
