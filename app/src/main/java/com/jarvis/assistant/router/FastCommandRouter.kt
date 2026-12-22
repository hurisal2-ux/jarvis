package com.jarvis.assistant.router

import com.jarvis.assistant.ai.AiMode

/**
 * The fast path: recognises simple phone commands in English, Hinglish and Devanagari Hindi so they run in
 * milliseconds without a language model. Anything it does not recognise returns null and goes to the model as before.
 */
object FastCommandRouter {
    private const val MAX_WORDS = 12

    private val MODE = Regex("""^(?:go |switch to |switch |use |set |turn on )?(offline|online|auto|automatic)(?: mode)?(?: on| karo| kar do| kar de| chalu karo)?$""")
    private val MODE_KO = Regex("""^(?:오프라인|온라인|자동|오토)\s*(?:모드)?\s*(?:로|으로|모드로)?\s*(?:해|해줘|해주세요|해요|바꿔|바꿔줘|바꿔주세요|변경|변경해|변경해줘|설정|설정해|설정해줘|전환|전환해|전환해줘|켜|켜줘)?$""")
    private val LANG_VERBS = setOf("speak", "listen", "talk", "understand", "reply", "bolo", "suno", "samjho")
    private val LANG = Regex("""^(?:please )?(?:(?:speak|listen|talk|understand|reply|bolo|suno|samjho)(?: to me)?(?: in| me| mein)? )?(hindi|hinglish|english|korean)(?: mode)?(?: me| mein| on| karo| kar do| suno| samjho| bolo)*$""")
    private val LANG_KO = Regex("""^(한국어|한글|한국말|영어|영문|힌디어|힌디)\s*(?:로|으로)?\s*(?:말해|말해줘|말해주세요|말하세요|말해요|(?:모드|모드로)\s*(?:해|해줘|해주세요|바꿔줘|바꿔|변경해줘|변경해|변경해|설정해줘|설정|켜줘)?|해|해줘|해주세요|변경해|변경해줘|바꿔|바꿔줘|설정|설정해줘|켜줘|해봐|해봐요)?$""")

    private val BACK = Regex("""^(?:go |press |navigate |take me )?back(?: button| karo| kar do| jao| chalo| ja| 가기| 가| 가줘| 가세요| 돌아가| 돌아가줘| 돌아가주세요| 돌아가세요| 돌아가라| 돌아가기)?$|^(?:peeche|piche|wapas|vapas)(?: jao| ja| chalo| karo| kar do)?$""")
    private val BACK_KO = Regex("""^(?:이전\s*(?:화면|screen)|전\s*(?:화면|screen)|뒤로가기)(?:\s*(?:으로|로)?\s*(?:가|가줘|가주세요|가세요|돌아가|돌아가줘|돌아가주세요|돌아가세요|이동|이동해|이동해줘|보여줘|열어|열어줘))?$""")
    private val HOME = Regex("""^(?:go |press |take me |navigate |show )?(?:to )?(?:the )?home(?: screen| button| page)?(?: par| pe)?(?: jao| ja| chalo| karo| kar do| dikhao| 가기| 가| 가줘| 가세요| 돌아가| 돌아가줘| 돌아가주세요| 돌아가세요| 보여줘| 보여주세요| 열어| 열어줘)?$""")
    private val HOME_KO = Regex("""^(?:바탕\s*화면|바탕화면)(?:\s*(?:으로|로)?\s*(?:가|가줘|가주세요|가세요|돌아가|돌아가줘|돌아가주세요|돌아가세요|이동|이동해|보여줘|열어|열어줘))?$""")
    private val RECENTS = Regex("""^(?:open |show |go to )?(?:the )?(?:recent apps?|recents?|app switcher)(?: kholo| dikhao| karo| 열어| 열어줘| 열어주세요| 보여줘| 보여주세요| 켜줘| 열기)?$""")
    private val RECENTS_KO = Regex("""^(?:(?:최근|최근에\s*사용한|최근\s*사용한|실행\s*중인|켜져\s*있는)\s*앱(?:들)?(?:\s*목록|\s*화면)?|앱\s*전환(?:기)?|앱\s*목록|앱\s*스위처|최근\s*목록)\s*(?:을|를|좀)?\s*(?:열어|열어줘|열어주세요|열어라|보여줘|보여주세요|켜줘|켜주세요|봐|봐줘|열기|이동)?$""")
    private val NOTIFICATIONS = Regex("""^(?:open |show |pull down |check )?(?:the )?(?:my )?notifications?(?: panel| shade| bar| drawer)?(?: kholo| dikhao| dikha do| karo| 열어| 열어줘| 열어주세요| 보여줘| 보여주세요| 내려줘| 내려주세요| 확인해| 확인해줘| 확인해주세요| 봐| 봐줘| 열기)?$""")
    private val NOTIFICATIONS_KO = Regex("""^(?:내\s*)?알림(?:창|패널|바|목록|센터)?\s*(?:을|를|좀)?\s*(?:내려줘|내려주세요|내려|열어|열어줘|열어주세요|열어라|보여줘|보여주세요|보여줘요|확인해|확인해줘|확인해주세요|봐|봐줘|열기)?$""")
    private val QUICK_SETTINGS = Regex("""^(?:open |show |pull down )?(?:the )?quick settings?(?: panel)?(?: kholo| dikhao| 열어| 열어줘| 열어주세요| 보여줘| 보여주세요| 내려줘| 내려주세요| 열기)?$""")
    private val QUICK_SETTINGS_KO = Regex("""^(?:빠른|퀵)\s*설정(?:창|패널)?\s*(?:을|를|좀)?\s*(?:내려줘|내려주세요|열어|열어줘|열어주세요|보여줘|보여주세요|켜줘|열기)?$""")
    private val SCREENSHOT = Regex("""^(?:take |capture |grab )?(?:a )?(?:screen )?(?:screenshot|screen shot|screen capture)(?: lo| le| karo| kar do| lena| 찍어| 찍어줘| 찍어주세요| 찍어라| 찍어\s*줘| 찍어\s*주세요| 찍기| 촬영| 촬영해| 촬영해줘| 촬영해주세요| 떠| 떠줘| 떠주세요| 해| 해줘| 해주세요)?$""")
    private val LOCK = Regex("""^lock(?: the)?(?: phone| screen| device| mobile)?(?: karo| kar do)?$|^(?:phone|screen) lock(?: karo| kar do)?$""")
    private val LOCK_KO = Regex("""^(?:(?:잠금|잠가|잠가줘|잠가주세요|잠가라|잠가요|잠궈|잠궈줘|잠궈주세요|잠궈라|잠그기|잠글래|잠글게)|(?:휴대폰|핸드폰|폰|기기|화면)\s*lock)(?:\s*(?:해|해줘|해주세요|해라|해봐|줘|주세요|요))?$""")

    private val SCROLL_OK = setOf("scroll", "swipe", "down", "up", "left", "right", "neeche", "niche", "upar", "oopar", "karo", "kar", "do", "the", "page", "screen", "a", "little", "bit", "thoda", "aur", "more", "ko",
        "내려", "내려줘", "내려주세요", "내려라", "올려", "올려줘", "올려주세요", "올려라", "위", "아래", "밑", "좀", "해", "해줘", "해주세요")

    private val VOLUME_WORDS = setOf("volume", "awaaz", "sound", "aawaz", "awaz")
    private val UP_WORDS = setOf("up", "increase", "raise", "louder", "higher", "badhao", "badha", "zyada", "jyada", "full", "max", "maximum",
        "올려", "올려줘", "올려주세요", "올려라", "올려요", "높여", "높여줘", "높여주세요", "높여라", "키워", "키워줘", "키워주세요", "키워라", "키워요", "크게", "높게", "올리기")
    private val DOWN_WORDS = setOf("down", "decrease", "lower", "reduce", "quieter", "softer", "kam", "ghatao", "ghata", "low", "min", "minimum",
        "줄여", "줄여줘", "줄여주세요", "줄여라", "줄이기", "낮춰", "낮춰줘", "낮춰주세요", "낮춰라", "내려줘", "내려", "내려주세요", "내려라", "작게", "낮게")
    private val MAX_KO = setOf("최대", "최대로", "맥스", "최고", "최고로", "제일크게", "가장크게", "가득", "풀", "꽉")
    private val UNMUTE_WORDS = setOf("unmute", "해제", "해제해", "해제해줘", "해제해주세요", "해제해라", "풀어", "풀어줘", "풀어주세요", "풀어주라", "풀어라", "풀기", "푸세요", "켜", "켜줘", "켜주세요", "켜기", "켜라", "켜줘요", "켜세요", "켜줄래", "켜봐", "취소")

    private val TORCH_WORDS = setOf("flashlight", "torch", "flash", "tourch", "tarch", "flashlite")
    private val ON_WORDS = setOf("on", "enable", "jalao", "jala", "chalu", "start", "shuru", "laga", "lagao", "activate",
        "켜", "켜줘", "켜주세요", "켜기", "켜라", "켜봐", "켜줄래", "켜주라", "켜세요", "켜줘요")
    private val OFF_WORDS = setOf("off", "disable", "band", "bujhao", "bujha", "stop", "shut", "deactivate",
        "꺼", "꺼줘", "꺼주세요", "끄기", "꺼라", "꺼봐", "꺼줄래", "꺼주라", "꺼세요", "꺼줘요", "끄세요", "꺼버려", "꺼버려줘")

    private val MUSIC_WORDS = setOf("music", "song", "songs", "gaana", "gana", "gaane", "audio", "track", "tune", "곡", "곡으로", "트랙", "뮤직")
    private val MEDIA_FILLER = setOf("the", "some", "my", "karo", "kar", "do", "de", "ek", "ko", "좀", "하나", "하나만", "한곡", "한곡만")
    private val PLAY_WORDS = setOf("play", "resume", "start", "bajao", "baja", "chalao", "chala", "laga", "lagao", "shuru",
        "틀어", "틀어줘", "틀어주세요", "틀어라", "틀어봐", "재생", "재생해", "재생해줘", "재생해주세요", "재생해라", "시작해", "시작해줘", "플레이", "플레이해", "플레이해줘", "켜", "켜줘", "켜주세요")
    private val PAUSE_WORDS = setOf("pause", "stop", "roko", "ruko", "band", "rok", "일시정지", "일시정지해", "일시정지해줘", "멈춰", "멈춰줘", "멈춰주세요", "멈춰라", "정지", "정지해", "정지해줘", "정지해주세요", "꺼", "꺼줘", "꺼주세요", "꺼라", "그만", "그만해", "그만해줘", "그만둬", "스톱")
    private val NEXT_WORDS = setOf("next", "skip", "agla", "agle", "aage", "다음", "다음곡", "다음곡으로", "다음으로", "넘겨", "넘겨줘", "넘겨주세요", "스킵", "스킵해", "스킵해줘")
    private val PREV_WORDS = setOf("previous", "prev", "pichla", "pichle", "pichhla", "last", "이전", "이전곡", "이전곡으로", "이전으로", "돌아가", "돌아가줘")

    private val TIME = Regex("""^(?:what(?: s|s| is)? the time(?: now| right now)?|what time is it(?: now| right now)?|tell me the time|current time|time kya hai|time kya hua hai|time kitna hua hai|kitne baje hain?|time batao|time bata do)$""")
    private val DATE = Regex("""^(?:what(?: s|s| is)? (?:the )?(?:date|day)(?: today| is it)?|what day is it(?: today)?|today s date|todays date|aaj (?:ki )?date(?: kya hai)?|aaj kya date hai|aaj kaun sa din hai|aaj konsa din hai|date kya hai|which day is it)$""")
    private val BATTERY = Regex("""^(?:what(?: s|s| is)? (?:the )?battery(?: level| percentage| percent)?|how much battery(?: is left| do i have| left)?|battery (?:level|percentage|percent|status)|battery kitni (?:hai|hain|bachi hai)|battery kitna hai|battery kitne percent hai)$""")

    // Korean questions ("지금 몇 시야", "오늘 무슨 요일이야", "배터리 얼마야")
    private val TIME_KO = Regex("""^(?:지금\s*)?(?:몇\s*시(?:예요|야|인가요|인가|죠|나요|지)?|몇시(?:예요|야|인가요|인가|죠|나요|지)?|시간(?:이)?\s*(?:뭐야|뭐지|몇\s*시(?:야|예요|지)?|알려줘|알려주세요|알려줘요|어때)|(?:지금|현재)\s*시간(?:\s*(?:알려줘|알려주세요|뭐야|몇\s*시(?:야|예요|지)?))?)$""")
    private val DATE_KO = Regex("""^(?:(?:오늘|지금)\s*)?(?:무슨\s*(?:요일|날짜)(?:이야|이에요|인가요|예요|인가|야)?|며칠(?:이야|이에요|인가요|이죠|이야)?|몇\s*일(?:이야|이에요|인가요)?|날짜(?:가)?\s*(?:뭐야|뭐지|알려줘|알려주세요|어때|몇\s*일이야)|오늘\s*날짜(?:\s*(?:알려줘|알려주세요|뭐야|몇\s*일이야))?|오늘이\s*무슨\s*요일(?:이야|이에요)?)$""")
    private val BATTERY_KO = Regex("""^(?:배터리|배터리\s*잔량)(?:\s*(?:이|가|은|는)?\s*(?:얼마(?:야|예요|나|남았어|남았나요|인가요|죠)?|몇\s*(?:퍼센트|%|프로)(?:야|예요|남았어|남았나요|인가요)?|상태(?:\s*(?:알려줘|알려주세요|어때|뭐야))?|어때|알려줘|알려주세요|보여줘))?$|^(?:배터리\s*)?(?:몇\s*퍼센트|얼마나)\s*(?:남았(?:어|어요|나요|니))?$""")

    private val DURATION = Regex("""(\d+)\s*(seconds?|secs?|minutes?|mins?|minat|hours?|hrs?|ghanta|ghante|ghantey|초|분|시간)""")
    private val CLOCK = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm|baje|bje|시)?(?:에)?(?=\s|$)""")
    private val DIAL_A = Regex("""^(?:call|dial|phone)\s+(\+?[\d\s]{6,18})(?: karo| kar do)?$""")
    private val DIAL_B = Regex("""^(\+?[\d\s]{6,18}) ko (?:call|phone|dial)(?: karo| kar do)?$""")
    // Korean: "010 1234 5678로 전화해줘", "전화 010-1234-5678"
    private val DIAL_KO_A = Regex("""^(\+?\d[\d\s]{5,19})\s*(?:번|번호)?\s*(?:으로|로|에|한테|에게|께)?\s*(?:전화|통화|콜)\s*(?:좀\s*)?(?:걸어|걸어줘|걸어주세요|걸어\s*줘|걸어\s*주세요|해|해줘|해주세요|해\s*줘|해\s*주세요|해요|해라|걸어라|연결해|연결해줘|연결해주세요|시켜|시켜줘|켜줘|켜)?$""")
    private val DIAL_KO_B = Regex("""^(?:전화|통화|콜)\s*(?:걸어|걸어줘|걸어주세요|걸어\s*줘)?\s*(\+?\d[\d\s]{5,19})\s*(?:번|번호)?\s*(?:으로|로|에|한테|에게)?\s*$""")

    private val CALL_A = Regex("""^(?:make a call to|place a call to|give a call to|call|phone|ring|dial) (.+)$""")
    private val CALL_B = Regex("""^(.+?) ko (?:call|phone|dial)(?: karo| kar do| lagao| laga do| kijiye| kar de)?$|^(.+?) ko (?:phone|call) (?:lagao|laga do|karo|kar do)$""")
    // Korean: "홍길동한테 전화 걸어", "홍길동에게 전화해", "홍길동 번호로 전화해줘", "전화 홍길동"
    private val KO_CALL_TAIL = "(?:\\s*(?:걸어|해|하|연결해|연결|시켜|켜|걸)\\s*(?:줘|주세요|요|라|봐|주라)?|\\s*(?:줘|주세요|요|라|봐|주라))?"
    private val CALL_KO_A = Regex("""^(.+?)\s*(?:의\s*)?(?:(?:전화번호|폰번호|휴대폰\s*번호|핸드폰\s*번호|연락처|번호)\s*)?(?:한테|에게|께|한테는|에게는|으로|로|에)\s*(?:전화|통화|콜)\s*(?:좀\s*)?$KO_CALL_TAIL""")
    private val CALL_KO_B = Regex("""^(.+?)\s+(?:전화|통화|콜)\s*(?:좀\s*)?$KO_CALL_TAIL""")
    private val CALL_KO_C = Regex("""^(?:전화|통화|콜)\s*(?:걸어줘|걸어주세요|걸어\s*줘|걸어\s*주세요|걸어|해줘|해주세요|해\s*줘|해\s*주세요|해)?\s*(?:좀\s*)?(.+?)\s*(?:한테|에게|께|로|으로|에)?\s*$KO_CALL_TAIL""")
    private val KO_NOT_A_NAME = setOf("걸어", "걸어줘", "걸어주세요", "해", "해줘", "해주세요", "번호", "전화", "통화", "앱", "거", "것")
    private val KO_CALL_BLOCK = setOf("번호", "전화번호", "폰번호", "전번", "연락처", "주소록", "알려줘", "알려주세요", "찾아줘", "찾아주세요", "검색", "검색해", "설정", "켜줘", "꺼줘", "목록", "메시지", "문자", "비밀번호", "인증번호", "앱", "어플", "열어", "열어줘", "열어주세요", "실행해", "실행해줘", "틀어", "틀어줘", "켜", "보여줘", "보여주세요", "줘")
    private val NOT_A_NAME = setOf("me", "him", "her", "them", "us", "back", "again", "it", "someone", "somebody", "anyone", "a", "the", "number", "now", "later")

    // Korean contact search: "연락처에서 ○○ 찾아줘", "○○ 번호 알려줘", "○○ 전화번호 찾아줘", "연락처 검색"
    private val CONTACT_KO_LIST = Regex("""^(?:연락처|주소록)(?:\s*(?:목록|앱|화면))?(?:\s*(?:에서|에|으로|로))?\s*(?:검색|검색해|검색해줘|검색해주세요|검색해봐|찾아|찾아줘|찾아주세요|찾아봐|열어|열어줘|열어주세요|열어봐|보여줘|보여주세요|보기|조회|조회해|조회해줘)?$""")
    private val CONTACT_KO_FROM = Regex("""^(?:연락처|주소록)(?:에서|에|으로|로)\s+(.+?)\s*(?:의\s*)?(?:(?:전화번호|폰번호|번호)\s*)?(?:을|를)?\s*(?:찾아|찾아줘|찾아주세요|찾아봐|찾아\s*줘|찾아\s*주세요|검색해|검색해줘|검색해주세요|검색|조회해|조회해줘|조회|알려줘|알려주세요|알려\s*줘|보여줘|보여주세요|불러줘|불러주세요|있어|있어요|있나요|있습니까)$""")
    private val CONTACT_KO_ABOUT = Regex("""^(.+?)\s*(?:의\s*)?(?:전화번호|폰번호|핸드폰\s*번호|휴대폰\s*번호|전번|연락처|주소록|번호)\s*(?:을|를|이|가|은|는)?\s*(?:찾아|찾아줘|찾아주세요|찾아봐|찾아\s*줘|찾아\s*주세요|검색해|검색해줘|검색해주세요|검색|조회해|조회해줘|조회|알려줘|알려주세요|알려\s*줘|보여줘|보여주세요|불러줘|불러주세요|있어|있어요|있나요|뭐야|뭐지|뭐예요|뭔가요|줘|요)?$""")
    private val CONTACT_EN_A = Regex("""^(?:find|search|look\s*up|lookup|show|check)\s+(?:me\s+)?(.+?)\s+(?:in|from|on)\s+(?:my\s+)?contacts?$""")
    private val CONTACT_EN_B = Regex("""^(?:what(?:'s|s|\s+is)?|tell\s+me)\s+(?:the\s+)?(.+?)(?:\s+s)?\s+(?:phone\s+|mobile\s+|cell\s+)?number$""")
    private val CONTACT_EN_C = Regex("""^(.+?)(?:\s+s)?\s+(?:phone\s+|mobile\s+|cell\s+)?number$""")
    private val CONTACT_EN_LIST = Regex("""^(?:contact|contacts)\s+(?:search|list|lookup)$""")
    private val CONTACT_BLOCK_KO = setOf("비밀", "비밀번호", "비번", "인증", "인증번호", "와이파이", "wifi", "카드", "계좌", "송금", "택배", "운송장", "사업자", "주민", "차량", "전화", "연락처", "번호", "주소록", "검색", "저장", "메시지", "문자", "phone", "mobile", "contact", "contacts", "wifi", "password", "card", "account", "tracking", "serial")
    private val CONTACT_NAMES_NOT = setOf("그", "이", "저", "내", "나", "너", "누구", "누군가", "아무나", "사람", "저기", "여기", "거기", "뭐", "뭔가")

    private val PAGES = linkedMapOf(
        "wifi" to "wifi", "wi fi" to "wifi", "bluetooth" to "bluetooth", "battery" to "battery", "display" to "display",
        "brightness" to "display", "sound" to "sound", "location" to "location", "gps" to "location", "airplane" to "airplane",
        "flight" to "airplane", "hotspot" to "hotspot", "mobile data" to "data", "data" to "data", "apps" to "apps",
        "storage" to "storage", "accessibility" to "accessibility", "developer" to "developer", "notification" to "notification",
        "date" to "date", "language" to "language",
        // Korean names for the same settings pages (Lexicon leaves these words in Korean)
        "배터리" to "battery", "밝기" to "display", "디스플레이" to "display", "screen" to "display", "volume" to "sound",
        "위치" to "location", "비행기 모드" to "airplane", "비행기" to "airplane", "항공기" to "airplane",
        "핫스팟" to "hotspot", "테더링" to "hotspot", "모바일 데이터" to "data", "모바일데이터" to "data", "데이터" to "data",
        "저장공간" to "storage", "저장소" to "storage", "접근성" to "accessibility", "개발자 옵션" to "developer", "개발자" to "developer",
        "알림" to "notification", "날짜" to "date", "언어" to "language", "앱" to "apps",
    )
    private val TOGGLE_PAGES = setOf("wifi", "bluetooth", "airplane", "hotspot", "data", "location")
    private val TOGGLE_OK = setOf("turn", "switch", "on", "off", "enable", "disable", "the", "wifi", "wi", "fi", "bluetooth", "airplane", "flight", "mode", "hotspot", "mobile", "data", "location", "gps", "karo", "kar", "do", "chalu", "band", "shuru", "kholo",
        "켜", "켜줘", "켜주세요", "켜기", "켜라", "켜봐", "켜줄래", "켜주라", "켜세요", "켜줘요",
        "꺼", "꺼줘", "꺼주세요", "끄기", "꺼라", "꺼봐", "꺼줄래", "꺼주라", "꺼세요", "꺼줘요", "끄세요", "꺼버려", "꺼버려줘",
        "모드", "로", "으로", "좀", "해", "해줘", "해주세요", "해봐")

    private val RUNTIME_DOWNLOAD = Regex("""^(?:download|install|get|set up|setup) (?:the )?(?:offline|local|on device|ondevice) (?:model|ai|brain)$""")
    private val RUNTIME_STATUS = Regex("""^(?:is )?(?:the )?(?:offline|local|on device|ondevice) (?:model|ai|brain) (?:status|running|ready|working)$|^(?:offline|local|on device|ondevice) (?:model|ai|brain) status$""")
    private val RUNTIME_DOWNLOAD_KO = Regex("""^(?:오프라인|로컬|온디바이스|휴대폰|폰)\s*(?:모델|ai|인공지능)?\s*(?:을|를|좀)?\s*(?:다운로드|다운로드해|다운로드해줘|다운로드해주세요|다운로드해라|다운로드해\s*줘|내려받기|내려받아|내려받아줘|설치|설치해|설치해줘|설치해주세요)$""")
    private val RUNTIME_STATUS_KO = Regex("""^(?:오프라인|로컬|온디바이스)\s*(?:모델|ai)?\s*(?:이|가|은|는)?\s*(?:상태(?:\s*(?:가\s*)?(?:어때|알려줘|알려주세요|뭐야))?|실행\s*중(?:이야|이에요|인가요)?|돌아가(?:고\s*있어|요|나요)?|준비\s*됐(?:어|어요|나요)?|작동해|작동해요|켜져\s*있어|켜져\s*있어요)$""")

    // Korean: "카메라", "카메라 열어", "카메라 켜", "카메라 실행" (after Lexicon: "camera", "camera 열어", ...)
    private val CAMERA = Regex("""^(?:open |launch |start )?(?:the )?camera(?: app| 앱| 어플)?(?: kholo| open karo| chalao| chalu karo| 열어| 열어줘| 열어주세요| 열어라| 열어봐| 켜| 켜줘| 켜주세요| 켜기| 실행| 실행해| 실행해줘| 실행해주세요| 실행시켜| 실행시켜줘| 시작| 시작해| 시작해줘| 보여줘| 보여주세요)?$""")
    // Korean: "사진 찍어줘", "셀카 찍어줘", "카메라로 사진 찍어"
    private val CAMERA_KO = Regex("""^(?:(?:카메라|camera)(?:로|으로)?\s+)?(?:사진|셀카|셀피)\s*(?:을|를|좀)?\s*(?:찍어|찍어줘|찍어주세요|찍어라|찍어\s*줘|찍어\s*주세요|찍어봐|찍기|촬영해|촬영해줘|촬영해주세요|촬영)$""")

    private val YT_A = Regex("""^(?:open |launch |start )?youtube(?: app)? (?:and |then |aur )?(?:play|watch|chalao|bajao) (.+)$""")
    private val YT_B = Regex("""^(?:play|watch) (.+?) (?:on|in|from) youtube$""")
    private val YT_C = Regex("""^youtube (?:par|pe|me|mein) (.+?) (?:chalao|bajao|play karo|laga do|chala do|baja do|lagao|dikhao)$""")
    private val YT_D = Regex("""^(.+?) youtube (?:par|pe|me|mein) (?:chalao|bajao|play karo|laga do|chala do|baja do|lagao)$|^(.+?) (?:chalao|bajao) youtube (?:par|pe|me|mein)$""")
    private val YT_KO = Regex("""^(?:youtube|유튜브)\s+(.+?)\s*(?:을|를)?\s*(?:틀어|틀어줘|틀어주세요|틀어요|틀어라|틀어\s*줘|틀어\s*주세요|재생해|재생해줘|재생해주세요|재생|보여줘|보여주세요)$""")

    private val SEARCH_PREFIX_SITE = Regex("""^(youtube|google) (?:par|pe|me|mein|on|in) (?:search )?(.+?)(?: search karo| search kar do| dhundo| dhoondo)?$""")
    private val SEARCH_A = Regex("""^(?:search|google|look up|dhundo|dhoondo|khojo)(?: for)? (.+)$""")
    private val SEARCH_B = Regex("""^(.+?) (?:search karo|search kar do|search kar|dhundo|dhoondo|khojo|google karo|google kar do)$""")
    private val SEARCH_SITE = Regex("""^(.+?) (?:on|in|par|pe|me|mein) (google|youtube)(?: search)?$""")
    // Korean: "고양이 검색해줘", "유튜브 고양이 검색해", "구글에서 고양이 찾아줘"
    private val SEARCH_KO = Regex("""^(?:(youtube|google|naver)\s+)?(.+?)\s*(?:을|를)?\s*(?:검색\s*해|검색\s*해줘|검색\s*해요|검색\s*해주세요|검색\s*해\s*줘|검색\s*해\s*주세요|검색|찾아|찾아줘|찾아봐|찾아주세요|찾아\s*줘|찾아\s*주세요|찾아줘요|찾기)$""")
    private val IN_APP_WORDS = setOf("spotify", "amazon", "flipkart", "zomato", "swiggy", "instagram", "whatsapp", "telegram", "facebook", "twitter", "netflix", "hotstar", "gmail", "maps", "paytm", "phonepe", "uber", "ola")

    private val TYPE_RAW = Regex("""^\W*(?:(?:hey|ok|okay)\s+jarvis\W*)?(?:please\s+)?type\s+(.+?)[\s.]*$""", RegexOption.IGNORE_CASE)
    private val TYPE_KO_LEAD = Regex("""^\W*(?:입력해|입력해줘|입력해주세요|입력해봐|입력|타이핑해|타이핑해줘|타이핑해주세요|타이핑)\s+(.+?)[\s.]*$""")
    private val TYPE_KO_TAIL = Regex("""^(.+?)\s*(?:이라고|라고)?\s*(?:입력해|입력해줘|입력해주세요|입력해라|입력해\s*줘|타이핑해|타이핑해줘|타이핑해주세요|타이핑)\s*$""")
    private val TAP_A = Regex("""^(?:tap|click|press|touch|select|dabao|dabana)(?: on)?(?: the)? (.{1,30}?)(?: button| option| icon| tab)?$""")
    private val TAP_B = Regex("""^(.{1,30}?) (?:dabao|dabana|dabaiye|click karo|tap karo|press karo)$""")
    private val TAP_KO = Regex("""^(.{1,30}?)\s*(?:버튼|탭|아이콘|옵션|메뉴)?\s*(?:을|를|이|가|은|는)?\s*(?:눌러|눌러줘|눌러주세요|눌러요|눌러라|눌러봐|누르기|누르세요|눌러\s*줘|눌러\s*주세요|클릭해|클릭해줘|클릭해주세요|클릭|탭해|탭해줘|탭해주세요|탭)$""")
    private val TAP_GENERIC = setOf("it", "this", "that", "screen", "anywhere", "here", "there", "something",
        "이거", "그거", "저거", "이것", "그것", "저것", "아무데나", "여기", "저기", "거기", "뭔가", "화면")

    private val OPEN_A = Regex("""^(?:open|launch|start|run|go to|switch to|kholo)(?: karo| up)?(?: the)? (.+?)(?: app| application| ko)?$""")
    private val OPEN_B = Regex("""^(.+?)(?: app| application)? (?:kholo|khol do|khol de|kholna|khol dena|chalao|chala do|chalu karo|chalu kar do|open karo|open kar do|launch karo|start karo|dikhao|dikha do)$""")
    // Korean: "카톡 열어줘", "피클 열어" (after Lexicon: "kakaotalk 열어줘", "pickle 열어")
    private val OPEN_KO = Regex("""^(.+?)\s*(?:앱|어플|애플리케이션)?\s*(?:을|를|은|는)?\s*(?:열어|열어줘|열어요|열어라|열어봐|열어주세요|열어주라|열어\s*줘|열어\s*주세요|실행해|실행해줘|실행해요|실행해주세요|실행시켜|실행시켜줘|실행\s*해|실행\s*해줘|시작해|시작해줘|시작해요|시작해\s*줘|틀어|틀어줘|틀어주세요|틀어\s*줘|켜|켜줘|켜주세요|켜\s*줘|켜라|켜봐|보여줘|보여주세요|보여\s*줘|띄워|띄워줘|띄워주세요)$""")
    private val ON_SCREEN = setOf("first", "second", "third", "fourth", "fifth", "last", "next", "previous", "top",
        "video", "videos", "result", "results", "link", "links", "song", "post", "message", "chat", "email", "article", "pehla", "pehli")
    private val OPEN_BLOCKED = setOf("it", "this", "that", "something", "anything", "a", "an", "one", "up",
        "거", "것", "이거", "그거", "저거", "이것", "그것", "저것", "앱", "어플", "뭐", "뭔가", "아무거나")

    /** Returns the command if [raw] is a complete simple command, otherwise null. */
    fun parse(raw: String): FastCommand? {
        val t = Lexicon.clean(raw)
        if (t.isEmpty()) return null
        GuideTopic.parse(t)?.let { return it }
        val words = t.split(' ')
        if (words.size > MAX_WORDS) return null
        // Several actions in one request go to phone control as a whole. "Open YouTube and play X" is the one two-step
        // request done directly.
        when (MultiStep.count(raw)) {
            1 -> Unit
            2 -> return playYouTube(t)
            else -> return null
        }
        return mode(t) ?: language(t, words) ?: runtime(t)
            ?: press(t) ?: screenshotOrLock(t) ?: scroll(words)
            ?: volume(t, words) ?: flashlight(words) ?: media(words)
            ?: query(t) ?: timerOrAlarm(t, words) ?: dial(t) ?: callContact(t)
            ?: findContact(t)
            ?: settingsPage(t, words) ?: camera(t)
            ?: playYouTube(t)
            ?: open(t)
            ?: search(t)
            ?: typeText(raw) ?: tap(t)
    }

    private fun mode(t: String): FastCommand? {
        MODE_KO.matchEntire(t)?.let {
            val explicit = "모드" in t || "해" in t || "바꿔" in t || "변경" in t || "설정" in t || "전환" in t || "켜" in t
            if (!explicit) return null
            val mode = when {
                t.startsWith("오프라인") -> AiMode.OFFLINE
                t.startsWith("온라인") -> AiMode.ONLINE
                else -> AiMode.AUTO
            }
            return FastCommand.SetMode(mode)
        }
        val m = MODE.matchEntire(t) ?: return null
        val explicit = "mode" in t || t.startsWith("go ") || t.startsWith("switch") || t.startsWith("use ") ||
            t.startsWith("set ") || "karo" in t || "kar do" in t
        if (!explicit) return null
        return FastCommand.SetMode(if (m.groupValues[1].startsWith("auto")) AiMode.AUTO else AiMode.parse(m.groupValues[1]))
    }

    private fun runtime(t: String): FastCommand? = when {
        RUNTIME_DOWNLOAD.matches(t) || RUNTIME_DOWNLOAD_KO.matches(t) -> FastCommand.RuntimeControl(RuntimeAction.DOWNLOAD)
        RUNTIME_STATUS.matches(t) || RUNTIME_STATUS_KO.matches(t) -> FastCommand.RuntimeControl(RuntimeAction.STATUS)
        else -> null
    }

    private fun language(t: String, words: List<String>): FastCommand? {
        LANG_KO.matchEntire(t)?.let { m ->
            return FastCommand.SetLanguage(
                when (m.groupValues[1]) {
                    "영어", "영문" -> "en"
                    "힌디어", "힌디" -> "hi"
                    else -> "ko"
                }
            )
        }
        val m = LANG.matchEntire(t) ?: return null
        if (words.size == 1) return null
        // Only an explicit request switches: "hindi mode", "speak in english", "hindi mein bolo". A bare "hindi mein"
        // heard inside other speech must not change how Jarvis listens.
        val explicit = "mode" in words || words.first() in LANG_VERBS || words.drop(1).any { it in LANG_VERBS || it == "karo" }
        if (!explicit) return null
        return FastCommand.SetLanguage(
            when (m.groupValues[1]) {
                "english" -> "en"
                "korean" -> "ko"
                else -> "hi"
            }
        )
    }

    private fun press(t: String): FastCommand? = when {
        BACK.matches(t) || BACK_KO.matches(t) -> FastCommand.Press("back")
        HOME.matches(t) || HOME_KO.matches(t) -> FastCommand.Press("home")
        RECENTS.matches(t) || RECENTS_KO.matches(t) -> FastCommand.Press("recents")
        NOTIFICATIONS.matches(t) || NOTIFICATIONS_KO.matches(t) -> FastCommand.Press("notifications")
        QUICK_SETTINGS.matches(t) || QUICK_SETTINGS_KO.matches(t) -> FastCommand.Press("quick_settings")
        else -> null
    }

    private fun screenshotOrLock(t: String): FastCommand? = when {
        SCREENSHOT.matches(t) -> FastCommand.Screenshot
        LOCK.matches(t) || LOCK_KO.matches(t) -> FastCommand.LockScreen
        else -> null
    }

    private fun scroll(words: List<String>): FastCommand? {
        val hasVerb = "scroll" in words || "swipe" in words || "내려줘" in words || "올려줘" in words || "내려주세요" in words || "올려주세요" in words
        if (words.size > 6 || !hasVerb) return null
        if (words.any { it !in SCROLL_OK }) return null
        val dir = when {
            "up" in words || "upar" in words || "oopar" in words || "올려" in words || "올려줘" in words || "올려주세요" in words || "위" in words -> "up"
            "left" in words -> "left"
            "right" in words -> "right"
            else -> "down"
        }
        return FastCommand.Scroll(dir)
    }

    private fun volume(t: String, words: List<String>): FastCommand? {
        when (t) {
            "mute", "mute karo", "mute kar do", "silent", "silent karo", "silent kar do", "mute phone", "mute the phone" ->
                return FastCommand.Volume(VolumeChange.MUTE)
            "unmute", "unmute karo", "unmute kar do" -> return FastCommand.Volume(VolumeChange.UNMUTE)
            "louder" -> return FastCommand.Volume(VolumeChange.UP)
            "quieter" -> return FastCommand.Volume(VolumeChange.DOWN)
        }
        if ("unmute" in words) return FastCommand.Volume(VolumeChange.UNMUTE)
        if ("mute" in words) return FastCommand.Volume(if (words.any { it in UNMUTE_WORDS }) VolumeChange.UNMUTE else VolumeChange.MUTE)
        if (t in setOf("조용히", "조용히 해", "조용히해", "조용히 해줘", "조용히해줘", "조용히 해주세요", "조용히해주세요")) return FastCommand.Volume(VolumeChange.MUTE)
        if (words.none { it in VOLUME_WORDS }) return null
        val number = Regex("""(?<!\d)(\d{1,3})(?!\d)""").find(t)?.groupValues?.get(1)?.toIntOrNull()
        if (number != null) return FastCommand.Volume(VolumeChange.SET, number.coerceIn(0, 100))
        if (words.any { it in MAX_KO }) return FastCommand.Volume(VolumeChange.SET, 100)
        if (words.any { it in UNMUTE_WORDS || it in ON_WORDS }) return FastCommand.Volume(VolumeChange.UNMUTE)
        if (words.any { it in OFF_WORDS }) return FastCommand.Volume(VolumeChange.MUTE)
        return when {
            words.any { it in UP_WORDS } -> FastCommand.Volume(VolumeChange.UP)
            words.any { it in DOWN_WORDS } -> FastCommand.Volume(VolumeChange.DOWN)
            else -> null
        }
    }

    private fun flashlight(words: List<String>): FastCommand? {
        if (words.size > 6 || words.none { it in TORCH_WORDS }) return null
        val on = words.any { it in ON_WORDS }
        val off = words.any { it in OFF_WORDS }
        return when {
            on && !off -> FastCommand.Flashlight(true)
            off && !on -> FastCommand.Flashlight(false)
            !on && !off -> FastCommand.Flashlight(null)
            else -> null
        }
    }

    private fun media(words: List<String>): FastCommand? {
        if (words.size > 5) return null
        val hasMusic = words.any { it in MUSIC_WORDS }
        val rest = words.filterNot { it in MUSIC_WORDS || it in MEDIA_FILLER }
        if (rest.isEmpty()) return null
        if (rest.all { it in NEXT_WORDS } && (hasMusic || words.size <= 2)) return FastCommand.Media(MediaAction.NEXT)
        if (rest.all { it in PREV_WORDS } && (hasMusic || words.size <= 2)) return FastCommand.Media(MediaAction.PREVIOUS)
        if (!hasMusic) {
            // Bare Korean media commands: "재생해줘", "일시정지", "다음 곡"
            if (words.size <= 2 && rest.all { it in PAUSE_WORDS }) return FastCommand.Media(MediaAction.PAUSE)
            if (words.size <= 2 && rest.all { it in PLAY_WORDS }) return FastCommand.Media(MediaAction.PLAY)
            return null
        }
        if (rest.all { it in PAUSE_WORDS }) return FastCommand.Media(MediaAction.PAUSE)
        if (rest.all { it in PLAY_WORDS }) return FastCommand.Media(MediaAction.PLAY)
        return null
    }

    private fun query(t: String): FastCommand? = when {
        TIME.matches(t) || TIME_KO.matches(t) -> FastCommand.Ask(QueryKind.TIME)
        DATE.matches(t) || DATE_KO.matches(t) -> FastCommand.Ask(QueryKind.DATE)
        BATTERY.matches(t) || BATTERY_KO.matches(t) -> FastCommand.Ask(QueryKind.BATTERY)
        else -> null
    }

    private fun durationSeconds(t: String): Int {
        var total = 0L
        for (m in DURATION.findAll(t)) {
            val n = m.groupValues[1].toLongOrNull() ?: continue
            val unit = m.groupValues[2]
            total += n * when {
                unit.startsWith("sec") || unit == "초" -> 1
                unit.startsWith("min") || unit == "분" -> 60
                else -> 3600
            }
        }
        return total.coerceAtMost(24L * 3600).toInt()
    }

    private fun timerOrAlarm(t: String, words: List<String>): FastCommand? {
        val isTimer = "timer" in words || "타이머" in words || "타이머를" in words
        val isAlarm = "alarm" in words || "알람" in words || "알람을" in words || ("wake" in words && "me" in words) || words.any { it.startsWith("jaga") }
        if (!isTimer && !isAlarm) return null
        // An alarm with a clock time ("set alarm for 7:30", "오후 7시 30분 알람") is an alarm even if minutes are mentioned.
        val m = if (isAlarm) CLOCK.find(t) else null
        // "set alarm in 10 minutes": the number is followed by a duration unit, so it is a timer.
        val clockIsDuration = m != null && Regex("""^\s*(?:seconds?|secs?|minutes?|mins?|minat|hours?|hrs?|ghanta|ghante|시간|분|초)""")
            .containsMatchIn(t.substring(m.range.last + 1))
        if (m != null && !clockIsDuration) {
            var hour = m.groupValues[1].toIntOrNull() ?: return null
            val koMinute = Regex("""(\d{1,2})\s*분""").find(t)?.groupValues?.get(1)?.toIntOrNull()
            val minute = m.groupValues[2].toIntOrNull() ?: koMinute ?: 0
            if (minute !in 0..59 || hour !in 0..23) return null
            val explicit = m.groupValues[3]
            val afternoon = words.any { it in setOf("shaam", "evening", "dopahar", "afternoon", "sham", "오후", "저녁", "점심") }
            val night = words.any { it in setOf("raat", "night", "밤") }
            val morning = words.any { it in setOf("subah", "morning", "오전", "아침", "새벽") }
            val pm = explicit == "pm" || (explicit != "am" && (afternoon || night))
            if (hour <= 12) {
                if (pm && hour < 12) hour += 12
                if (!pm && hour == 12 && (explicit == "am" || night || morning)) hour = 0
                if (night && !pm && hour == 12) hour = 0
            }
            return FastCommand.SetAlarm(hour, minute)
        }
        val seconds = durationSeconds(t)
        if (seconds > 0) return FastCommand.SetTimer(seconds)
        return null
    }

    private fun dial(t: String): FastCommand? {
        val m = DIAL_A.matchEntire(t) ?: DIAL_B.matchEntire(t) ?: DIAL_KO_A.matchEntire(t) ?: DIAL_KO_B.matchEntire(t) ?: return null
        val number = m.groupValues[1].filter { it.isDigit() || it == '+' }
        return if (number.count { it.isDigit() } >= 6) FastCommand.Dial(number) else null
    }

    private fun callContact(t: String): FastCommand? {
        val m = CALL_A.matchEntire(t) ?: CALL_B.matchEntire(t)
        if (m != null) {
            val name = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.trim().orEmpty()
            val nw = name.split(' ')
            if (name.isEmpty() || nw.size > 3 || nw.first() in NOT_A_NAME || nw.first() == "me") return null
            if (name.any { it.isDigit() }) return null
            return FastCommand.CallContact(name)
        }
        // Korean: "홍길동한테 전화 걸어", "홍길동에게 전화해", "홍길동 번호로 전화해줘", "전화 홍길동"
        val km = CALL_KO_A.matchEntire(t) ?: CALL_KO_B.matchEntire(t) ?: CALL_KO_C.matchEntire(t) ?: return null
        val kname = km.groupValues[1].trim().trimEnd('을', '를', '은', '는').trim()
        val kw = kname.split(' ')
        if (kname.isEmpty() || kw.size > 3 || kname in KO_NOT_A_NAME || kname in NOT_A_NAME) return null
        if (kw.any { it in KO_CALL_BLOCK || it in NOT_A_NAME }) return null
        if (kname.any { it.isDigit() }) return null
        return FastCommand.CallContact(kname)
    }

    /** Korean and English contact lookup: "연락처에서 ○○ 찾아줘", "○○ 번호 알려줘", "○○ 전화번호 찾아줘". */
    private fun findContact(t: String): FastCommand? {
        if (CONTACT_KO_LIST.matches(t) || CONTACT_EN_LIST.matches(t)) return FastCommand.FindContact("")
        val raw = CONTACT_KO_FROM.matchEntire(t)?.groupValues?.get(1)
            ?: CONTACT_KO_ABOUT.matchEntire(t)?.groupValues?.get(1)
            ?: CONTACT_EN_A.matchEntire(t)?.groupValues?.get(1)
            ?: CONTACT_EN_B.matchEntire(t)?.groupValues?.get(1)
            ?: CONTACT_EN_C.matchEntire(t)?.groupValues?.get(1)
            ?: return null
        val name = raw.trim('"', '\'', '“', '”', ' ', ',', '?', '？').trimEnd('의').trim().trimEnd('을', '를', '은', '는').trim()
        val tokens = name.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty() || tokens.size > 5) return null
        if (tokens.any { it in CONTACT_BLOCK_KO || it in CONTACT_NAMES_NOT }) return null
        if (tokens.any { w -> w.any(Char::isDigit) }) return null
        if (name in KO_NOT_A_NAME || name in NOT_A_NAME) return null
        return FastCommand.FindContact(name)
    }

    private fun settingsPage(t: String, words: List<String>): FastCommand? {
        if (words.size > 6) return null
        val entry = PAGES.entries.firstOrNull { (k, _) -> " $t ".contains(" $k ") || " $t ".contains(" ${k}s ") } ?: return null
        val page = entry.value
        val mentionsSettings = "settings" in words || "setting" in words || "세팅" in words
        if (mentionsSettings) return FastCommand.OpenSettings(page)
        if (page !in TOGGLE_PAGES) return null
        val keyWords = entry.key.split(' ').toSet()
        val rest = words.filterNot { it in keyWords }
        if (rest.isEmpty() || !rest.all { it in TOGGLE_OK }) return null
        if (!rest.any { it in ON_WORDS || it in OFF_WORDS || it == "enable" || it == "disable" }) return null
        return FastCommand.OpenSettings(page, toggleRequested = true)
    }

    private fun camera(t: String): FastCommand? = if (CAMERA.matches(t) || CAMERA_KO.matches(t)) FastCommand.OpenCamera else null

    private fun playYouTube(t: String): FastCommand? {
        YT_KO.matchEntire(t)?.let { m ->
            val q = m.groupValues[1].trim().trimEnd('을', '를').trim()
            if (q.isNotEmpty() && q.split(' ').size <= 8) return FastCommand.PlayYouTube(q)
        }
        val m = YT_A.matchEntire(t) ?: YT_B.matchEntire(t) ?: YT_C.matchEntire(t) ?: YT_D.matchEntire(t) ?: return null
        val q = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.trim().orEmpty()
        if (q.isEmpty() || q.split(' ').size > 8) return null
        return FastCommand.PlayYouTube(q)
    }

    private fun open(t: String): FastCommand? {
        val target = (OPEN_A.matchEntire(t) ?: OPEN_B.matchEntire(t) ?: OPEN_KO.matchEntire(t))?.groupValues?.get(1)?.trim() ?: return null
        val cleaned = target.trimEnd('을', '를', '은', '는', '이', '가').trim()
        val tw = cleaned.split(' ')
        if (cleaned.isEmpty() || tw.size > 4 || cleaned in OPEN_BLOCKED) return null
        if (tw.any { it.all(Char::isDigit) }) return null
        if (" and " in " $cleaned " || " aur " in " $cleaned ") return null
        // "open the first video", "open that link": something on the screen, not an app.
        if (tw.any { it in ON_SCREEN }) return null
        return FastCommand.OpenApp(cleaned)
    }

    private fun search(t: String): FastCommand? {
        SEARCH_PREFIX_SITE.matchEntire(t)?.let { m ->
            return searchOf(m.groupValues[2], m.groupValues[1])
        }
        SEARCH_KO.matchEntire(t)?.let { m ->
            val site = when (m.groupValues[1]) {
                "youtube" -> "youtube"
                "naver" -> "naver"
                else -> "google"
            }
            val q = m.groupValues[2].trim().trimEnd('을', '를').trim()
            if (q.isNotEmpty()) return searchOf(q, site)
        }
        val q = (SEARCH_A.matchEntire(t) ?: SEARCH_B.matchEntire(t))?.groupValues?.get(1)?.trim() ?: return null
        SEARCH_SITE.matchEntire(q)?.let { m -> return searchOf(m.groupValues[1], m.groupValues[2]) }
        val lastWord = q.substringAfterLast(' ')
        if (lastWord in IN_APP_WORDS && q.contains(' ')) return null
        return searchOf(q, "google")
    }

    private fun searchOf(query: String, site: String): FastCommand? {
        val q = query.trim()
        if (q.isEmpty() || q.split(' ').size > 8) return null
        return FastCommand.WebSearch(q, site)
    }

    private fun typeText(raw: String): FastCommand? {
        val text = TYPE_RAW.matchEntire(raw.trim())?.groupValues?.get(1)?.trim()
            ?: TYPE_KO_LEAD.matchEntire(raw.trim())?.groupValues?.get(1)?.trim()
            ?: TYPE_KO_TAIL.matchEntire(raw.trim())?.groupValues?.get(1)?.trim()
            ?: return null
        return if (text.isNotEmpty() && text.length <= 300) FastCommand.TypeText(text) else null
    }

    private fun tap(t: String): FastCommand? {
        val label = (TAP_A.matchEntire(t) ?: TAP_B.matchEntire(t) ?: TAP_KO.matchEntire(t))?.groupValues?.get(1)?.trim() ?: return null
        if (label.isEmpty() || label in TAP_GENERIC) return null
        return FastCommand.TapText(label)
    }
}
