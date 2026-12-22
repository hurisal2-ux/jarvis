package com.jarvis.assistant.router

/** [activity] is the launcher activity, when known: launching it directly works for apps that have no default launch intent. */
data class AppEntry(val label: String, val packageName: String, val activity: String? = null)

/** [app] is the match. If [ambiguous] is not empty, several installed apps fit equally well and none was chosen. */
data class AppMatch(
    val app: AppEntry?,
    val ambiguous: List<AppEntry> = emptyList(),
    val how: String = "",
    /** Set when the name is a well-known app that is not installed on this phone ("WhatsApp"). */
    val notInstalled: String? = null,
)

/**
 * Finds the installed app a user means, from a spoken name. Order: what the user taught Jarvis, well-known apps,
 * exact label, label prefix/contains, small spelling differences, and finally "sounds alike".
 */
object AppMatcher {
    /** Spoken names -> package names, in priority order. Only installed packages are ever used. */
    private val BUILT_IN: List<Pair<List<String>, List<String>>> = listOf(
        listOf("youtube", "you tube", "yutub", "utube", "youtub", "유튜브") to listOf("com.google.android.youtube"),
        listOf("youtube music", "yt music", "유튜브 뮤직", "유튜브뮤직", "유튜브 음악", "youtube 뮤직") to listOf("com.google.android.apps.youtube.music"),
        listOf("whatsapp", "whats app", "watsapp", "whatsap", "whatsup", "vhatsapp", "왓츠앱", "와츠앱") to listOf("com.whatsapp"),
        listOf("whatsapp business") to listOf("com.whatsapp.w4b"),
        listOf("kakaotalk", "kakao talk", "kakao", "카카오톡", "카톡") to listOf("com.kakao.talk"),
        listOf("kakaomap", "kakao map", "kakaonavi", "카카오맵", "카카오지도") to listOf("net.daum.android.map"),
        listOf("kakaot", "kakao t", "kakao taxi", "카카오t", "카카오택시", "카카오 택시") to listOf("com.kakao.taxi"),
        listOf("naver", "네이버") to listOf("com.nhn.android.search"),
        listOf("band", "밴드") to listOf("com.nhn.android.band"),
        listOf("toss", "토스") to listOf("viva.republica.toss"),
        listOf("coupang", "쿠팡") to listOf("com.coupang.mobile"),
        listOf("baemin", "배달의민족", "배민") to listOf("com.baemin"),
        listOf("instagram", "insta", "insta gram", "인스타그램", "인스타") to listOf("com.instagram.android"),
        listOf("facebook", "fb", "face book", "페이스북") to listOf("com.facebook.katana"),
        listOf("messenger", "메신저") to listOf("com.facebook.orca"),
        listOf("chrome", "google chrome", "browser", "crome", "크롬") to listOf("com.android.chrome"),
        listOf("gmail", "mail", "email", "g mail", "지메일", "메일") to listOf("com.google.android.gm"),
        listOf("maps", "google maps", "map", "지도", "구글 지도", "구글지도", "맵", "맵스") to listOf("com.google.android.apps.maps"),
        listOf("photos", "google photos", "사진", "구글 포토", "포토") to listOf("com.google.android.apps.photos"),
        listOf("gallery", "갤러리", "사진첩", "앨범") to listOf("com.coloros.gallery3d", "com.oplus.gallery", "com.google.android.apps.photos", "com.android.gallery3d"),
        listOf("camera", "카메라") to listOf("com.sec.android.app.camera", "com.oplus.camera", "com.android.camera", "com.android.camera2", "com.google.android.GoogleCamera"),
        listOf("settings", "setting", "설정", "세팅") to listOf("com.android.settings"),
        listOf("phone", "dialer", "dial pad", "call", "전화", "다이얼러", "전화앱") to listOf("com.google.android.dialer", "com.android.dialer", "com.oplus.dialer", "com.android.contacts"),
        listOf("contacts", "contact", "연락처", "주소록") to listOf("com.google.android.contacts", "com.android.contacts"),
        listOf("messages", "message", "sms", "texts", "문자", "메시지", "문자메시지") to listOf("com.google.android.apps.messaging", "com.android.mms", "com.oplus.mms"),
        listOf("play store", "playstore", "google play", "app store", "플레이 스토어", "플레이스토어", "구글 플레이", "앱 스토어") to listOf("com.android.vending"),
        listOf("spotify", "스포티파이") to listOf("com.spotify.music"),
        listOf("telegram", "텔레그램") to listOf("org.telegram.messenger"),
        listOf("twitter", "x", "트위터", "엑스") to listOf("com.twitter.android"),
        listOf("snapchat", "snap", "스냅챗") to listOf("com.snapchat.android"),
        listOf("netflix", "넷플릭스") to listOf("com.netflix.mediaclient"),
        listOf("amazon") to listOf("com.amazon.mShop.android.shopping"),
        listOf("paytm") to listOf("net.one97.paytm"),
        listOf("phonepe", "phone pe") to listOf("com.phonepe.app"),
        listOf("google pay", "gpay", "g pay") to listOf("com.google.android.apps.nbu.paisa.user"),
        listOf("calculator", "calc", "계산기") to listOf("com.google.android.calculator", "com.coloros.calculator", "com.oplus.calculator", "com.android.calculator2"),
        listOf("clock", "alarm clock", "시계", "알람 시계", "알람시계") to listOf("com.google.android.deskclock", "com.coloros.alarmclock", "com.oplus.alarmclock", "com.android.deskclock"),
        listOf("files", "file manager", "파일", "내 파일", "파일 관리자") to listOf("com.google.android.apps.nbu.files", "com.coloros.filemanager", "com.oplus.filemanager", "com.android.documentsui"),
        listOf("calendar", "캘린더", "달력", "일정") to listOf("com.google.android.calendar", "com.android.calendar"),
        listOf("google", "google app", "구글") to listOf("com.google.android.googlequicksearchbox"),
        listOf("drive", "google drive", "드라이브", "구글 드라이브") to listOf("com.google.android.apps.docs"),
        listOf("meet", "google meet", "미트", "구글 미트") to listOf("com.google.android.apps.tachyon"),
        listOf("zoom") to listOf("us.zoom.videomeetings"),
        listOf("linkedin", "링크드인") to listOf("com.linkedin.android"),
        listOf("reddit", "레딧") to listOf("com.reddit.frontpage"),
        listOf("melon", "멜론") to listOf("com.iloen.melon"),
        listOf("karrot", "당근", "당근마켓") to listOf("com.towneers.www"),
    )
    private val NOISE = setOf("app", "application", "the", "my", "앱", "어플", "애플리케이션", "apps")

    fun cleanQuery(query: String): String =
        Lexicon.clean(query).split(' ').filter { it.isNotEmpty() && it !in NOISE }.joinToString(" ")

    private fun norm(label: String): String =
        label.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    fun match(query: String, installed: List<AppEntry>, learned: (String) -> String? = { null }): AppMatch {
        val q = cleanQuery(query)
        if (q.isEmpty() || installed.isEmpty()) return AppMatch(null)
        val byPackage = installed.associateBy { it.packageName }

        learned(q)?.let { pkg -> byPackage[pkg]?.let { return AppMatch(it, how = "learned") } }

        var missing: String? = null
        for ((names, packages) in BUILT_IN) {
            if (q in names) {
                packages.firstNotNullOfOrNull { byPackage[it] }?.let { return AppMatch(it, how = "builtin") }
                missing = names.first()
            }
        }

        val qc = q.replace(" ", "")
        val labels = installed.map { it to norm(it.label) }
        pick(labels.filter { (_, l) -> l == q || l.replace(" ", "") == qc }, "exact")?.let { return it }
        if (qc.length >= 3) {
            pick(labels.filter { (_, l) -> l.startsWith(q) }, "prefix")?.let { return it }
        }
        if (qc.length >= 4) {
            pick(labels.filter { (_, l) -> l.contains(q) }, "contains")?.let { return it }
            val maxEdits = if (qc.length >= 8) 2 else 1
            pick(labels.filter { (_, l) -> editDistance(l.replace(" ", ""), qc) <= maxEdits }, "fuzzy")?.let { return it }
            val qs = skeleton(qc)
            if (qs.length >= 3) {
                pick(labels.filter { (_, l) -> skeleton(l.replace(" ", "")) == qs }, "sound")?.let { return it }
            }
        }
        return AppMatch(null, notInstalled = missing)
    }

    private fun pick(hits: List<Pair<AppEntry, String>>, how: String): AppMatch? = when {
        hits.isEmpty() -> null
        hits.size == 1 -> AppMatch(hits[0].first, how = how)
        else -> AppMatch(null, hits.map { it.first }.take(3), how)
    }

    /**
     * True when a spoken phrase that failed earlier is plausibly a mis-hearing of this app's name, so it is safe to
     * learn "phrase -> app" automatically after the user repeated the command with the right name.
     */
    fun similar(phrase: String, appName: String): Boolean {
        val a = cleanQuery(phrase).replace(" ", "")
        val b = norm(appName).replace(" ", "")
        if (a.length < 3 || b.length < 3) return false
        if (a == b) return false
        return editDistance(a, b) <= maxOf(2, b.length / 3) || skeleton(a) == skeleton(b)
    }

    fun editDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            val tmp = prev
            prev = cur
            cur = tmp
        }
        return prev[b.length]
    }

    /** A rough "how it sounds" key: later vowels and 'h' dropped, v/w and c/k/q/z merged, repeats collapsed. */
    fun skeleton(s: String): String {
        val sb = StringBuilder()
        var prev = ' '
        for ((i, original) in s.withIndex()) {
            val ch = when (original) {
                'v' -> 'w'
                'c', 'q' -> 'k'
                'z' -> 's'
                else -> original
            }
            if (i > 0 && ch in "aeiouyh") continue
            if (ch == prev) continue
            sb.append(ch)
            prev = ch
        }
        return sb.toString()
    }
}
