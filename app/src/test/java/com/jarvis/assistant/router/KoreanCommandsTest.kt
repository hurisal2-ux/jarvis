package com.jarvis.assistant.router

import com.jarvis.assistant.ai.AiMode
import com.jarvis.assistant.contacts.ContactEntry
import com.jarvis.assistant.contacts.ContactMatcher
import com.jarvis.assistant.contacts.PhoneNumber
import com.jarvis.assistant.routines.RoutineVoice
import com.jarvis.assistant.tasks.TaskControl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Korean coverage for every fast command: natural spoken triggers still take the instant path. */
class KoreanCommandsTest {
    private fun p(s: String) = FastCommandRouter.parse(s)

    @Test fun koreanNavigationAndScreenCommands() {
        assertEquals(FastCommand.Press("back"), p("뒤로 가"))
        assertEquals(FastCommand.Press("back"), p("뒤로 돌아가줘"))
        assertEquals(FastCommand.Press("back"), p("뒤로 가기"))
        assertEquals(FastCommand.Press("back"), p("이전 화면"))
        assertEquals(FastCommand.Press("home"), p("홈 화면"))
        assertEquals(FastCommand.Press("home"), p("홈으로 돌아가줘"))
        assertEquals(FastCommand.Press("home"), p("바탕화면"))
        assertEquals(FastCommand.Press("recents"), p("최근 앱"))
        assertEquals(FastCommand.Press("recents"), p("최근 앱 열어줘"))
        assertEquals(FastCommand.Press("recents"), p("앱 전환"))
        assertEquals(FastCommand.Press("notifications"), p("알림"))
        assertEquals(FastCommand.Press("notifications"), p("알림창 열어줘"))
        assertEquals(FastCommand.Press("notifications"), p("알림 보여줘"))
        assertEquals(FastCommand.Press("notifications"), p("알림창 내려줘"))
        assertEquals(FastCommand.Press("quick_settings"), p("빠른 설정"))
        assertEquals(FastCommand.Press("quick_settings"), p("빠른 설정 열어줘"))
        assertEquals(FastCommand.Screenshot, p("스크린샷 찍어"))
        assertEquals(FastCommand.Screenshot, p("스샷 찍어줘"))
        assertEquals(FastCommand.Screenshot, p("화면 캡처해줘"))
        assertEquals(FastCommand.Screenshot, p("화면 캡처"))
        assertEquals(FastCommand.Screenshot, p("화면 스크린샷"))
        assertEquals(FastCommand.Screenshot, p("캡처해줘"))
        assertEquals(FastCommand.LockScreen, p("화면 잠궈줘"))
        assertEquals(FastCommand.LockScreen, p("잠가줘"))
        assertEquals(FastCommand.LockScreen, p("휴대폰 잠금"))
    }

    @Test fun koreanScrollVolumeFlashlightAndMedia() {
        assertEquals(FastCommand.Scroll("down"), p("스크롤 내려줘"))
        assertEquals(FastCommand.Scroll("up"), p("스크롤 올려줘"))
        assertEquals(FastCommand.Scroll("down"), p("아래로 내려줘"))
        assertEquals(FastCommand.Scroll("up"), p("위로 올려줘"))
        assertEquals(FastCommand.Scroll("down"), p("아래로 스크롤해줘"))
        assertEquals(FastCommand.Scroll("down"), p("화면 내려줘"))

        assertEquals(FastCommand.Volume(VolumeChange.SET, 50), p("소리 50으로"))
        assertEquals(FastCommand.Volume(VolumeChange.SET, 50), p("소리 50으로 해줘"))
        assertEquals(FastCommand.Volume(VolumeChange.SET, 50), p("볼륨을 50으로 맞춰줘"))
        assertEquals(FastCommand.Volume(VolumeChange.UP), p("소리 키워줘"))
        assertEquals(FastCommand.Volume(VolumeChange.UP), p("소리 크게"))
        assertEquals(FastCommand.Volume(VolumeChange.DOWN), p("볼륨 내려줘"))
        assertEquals(FastCommand.Volume(VolumeChange.SET, 100), p("볼륨 최대로"))
        assertEquals(FastCommand.Volume(VolumeChange.MUTE), p("음소거"))
        assertEquals(FastCommand.Volume(VolumeChange.MUTE), p("음소거 해줘"))
        assertEquals(FastCommand.Volume(VolumeChange.MUTE), p("소리 꺼줘"))
        assertEquals(FastCommand.Volume(VolumeChange.UNMUTE), p("음소거 해제"))
        assertEquals(FastCommand.Volume(VolumeChange.UNMUTE), p("음소거 해제해줘"))
        assertEquals(FastCommand.Volume(VolumeChange.UNMUTE), p("소리 켜줘"))

        assertEquals(FastCommand.Flashlight(true), p("손전등 켜 줘"))
        assertEquals(FastCommand.Flashlight(false), p("손전등 꺼 줘"))
        assertEquals(FastCommand.Flashlight(true), p("후레쉬 켜줘"))
        assertEquals(FastCommand.Flashlight(null), p("손전등"))

        assertEquals(FastCommand.Media(MediaAction.NEXT), p("다음 곡"))
        assertEquals(FastCommand.Media(MediaAction.NEXT), p("다음 곡으로 넘겨줘"))
        assertEquals(FastCommand.Media(MediaAction.PREVIOUS), p("이전 곡"))
        assertEquals(FastCommand.Media(MediaAction.PLAY), p("노래 재생해줘"))
        assertEquals(FastCommand.Media(MediaAction.PLAY), p("음악 틀어"))
        assertEquals(FastCommand.Media(MediaAction.PLAY), p("재생해줘"))
        assertEquals(FastCommand.Media(MediaAction.PAUSE), p("노래 꺼줘"))
        assertEquals(FastCommand.Media(MediaAction.PAUSE), p("노래 멈춰줘"))
        assertEquals(FastCommand.Media(MediaAction.PAUSE), p("음악 그만해줘"))
        assertEquals(FastCommand.Media(MediaAction.PAUSE), p("일시정지해줘"))
    }

    @Test fun koreanQuestionsTimersAndAlarms() {
        assertEquals(FastCommand.Ask(QueryKind.TIME), p("지금 몇 시예요"))
        assertEquals(FastCommand.Ask(QueryKind.TIME), p("시간 알려줘"))
        assertEquals(FastCommand.Ask(QueryKind.DATE), p("오늘 날짜 알려줘"))
        assertEquals(FastCommand.Ask(QueryKind.DATE), p("오늘 며칠이야"))
        assertEquals(FastCommand.Ask(QueryKind.BATTERY), p("배터리 몇 퍼센트야"))
        assertEquals(FastCommand.Ask(QueryKind.BATTERY), p("배터리 상태 알려줘"))
        assertEquals(FastCommand.Ask(QueryKind.BATTERY), p("배터리 얼마나 남았어"))

        assertEquals(FastCommand.SetTimer(300), p("5분 타이머"))
        assertEquals(FastCommand.SetTimer(300), p("타이머 5분 시작해줘"))
        assertEquals(FastCommand.SetTimer(10), p("10초 타이머"))
        assertEquals(FastCommand.SetTimer(1800), p("30분 알람"))
        assertEquals(FastCommand.SetAlarm(7, 30), p("알람 7시 30분"))
        assertEquals(FastCommand.SetAlarm(7, 0), p("7시에 알람 맞춰줘"))
        assertEquals(FastCommand.SetAlarm(7, 0), p("아침 7시 알람"))
        assertEquals(FastCommand.SetAlarm(22, 0), p("밤 10시 알람"))
    }

    @Test fun koreanCallsAndDialing() {
        assertEquals(FastCommand.CallContact("홍길동"), p("홍길동한테 전화 걸어줘"))
        assertEquals(FastCommand.CallContact("홍길동"), p("홍길동한테 전화해 줘"))
        assertEquals(FastCommand.CallContact("홍길동"), p("홍길동 번호로 전화해줘"))
        assertEquals(FastCommand.CallContact("홍길동"), p("홍길동 전화번호로 전화해줘"))
        assertEquals(FastCommand.CallContact("홍길동"), p("홍길동 전화해줘"))
        assertEquals(FastCommand.CallContact("홍길동"), p("전화 홍길동"))
        assertEquals(FastCommand.CallContact("홍길동"), p("전화 걸어줘 홍길동"))
        assertEquals(FastCommand.CallContact("홍길동"), p("전화해줘 홍길동"))
        assertEquals(FastCommand.CallContact("홍길동"), p("홍길동한테 통화해"))

        assertEquals(FastCommand.Dial("01012345678"), p("010-1234-5678로 전화해줘"))
        assertEquals(FastCommand.Dial("01012345678"), p("전화 010-1234-5678"))
        assertEquals(FastCommand.Dial("01012345678"), p("010 1234 5678 전화해"))
        assertNull(p("전화번호 알려줘"))
    }

    @Test fun koreanContactLookup() {
        assertEquals(FastCommand.FindContact("홍길동"), p("홍길동 번호 알려줘"))
        assertEquals(FastCommand.FindContact("홍길동"), p("홍길동 전화번호 찾아줘"))
        assertEquals(FastCommand.FindContact("홍길동"), p("홍길동 전화번호 알려줘"))
        assertEquals(FastCommand.FindContact("홍길동"), p("홍길동 연락처 찾아줘"))
        assertEquals(FastCommand.FindContact("홍길동"), p("연락처에서 홍길동 찾아줘"))
        assertEquals(FastCommand.FindContact("홍길동"), p("연락처에서 홍길동 번호 찾아줘"))
        assertEquals(FastCommand.FindContact("홍길동"), p("연락처에서 홍길동 전화번호 찾아줘"))
        assertEquals(FastCommand.FindContact("홍길동"), p("연락처에 홍길동 있어"))
        assertEquals(FastCommand.FindContact(""), p("연락처 검색"))
        assertEquals(FastCommand.FindContact(""), p("연락처"))
        assertEquals(FastCommand.FindContact(""), p("연락처 열어줘"))
        assertEquals(FastCommand.FindContact(""), p("연락처 앱 열어줘"))
        // Passwords and verification numbers are not contacts.
        assertNull(p("와이파이 비밀번호 알려줘"))
        assertNull(p("인증번호 알려줘"))
    }

    @Test fun koreanSettingsPagesAndToggles() {
        assertEquals(FastCommand.OpenSettings("wifi", true), p("와이파이 켜줘"))
        assertEquals(FastCommand.OpenSettings("wifi", true), p("와이파이 꺼줘"))
        assertEquals(FastCommand.OpenSettings("bluetooth", true), p("블루투스 켜줘"))
        assertEquals(FastCommand.OpenSettings("airplane", true), p("비행기 모드 켜줘"))
        assertEquals(FastCommand.OpenSettings("airplane", true), p("비행기 모드 꺼줘"))
        assertEquals(FastCommand.OpenSettings("data", true), p("모바일 데이터 켜줘"))
        assertEquals(FastCommand.OpenSettings("hotspot", true), p("핫스팟 켜줘"))
        assertEquals(FastCommand.OpenSettings("location"), p("위치 설정"))
        assertEquals(FastCommand.OpenSettings("battery"), p("배터리 설정"))
        assertEquals(FastCommand.OpenSettings("display"), p("디스플레이 설정"))
        assertEquals(FastCommand.OpenSettings("display"), p("화면 밝기 설정"))
        assertEquals(FastCommand.OpenSettings("sound"), p("소리 설정"))
        assertEquals(FastCommand.OpenSettings("notification"), p("알림 설정"))
        assertEquals(FastCommand.OpenSettings("date"), p("날짜 설정"))
        assertEquals(FastCommand.OpenSettings("language"), p("언어 설정"))
        assertEquals(FastCommand.OpenSettings("storage"), p("저장공간 설정"))
        assertEquals(FastCommand.OpenSettings("accessibility"), p("접근성 설정"))
        assertEquals(FastCommand.OpenSettings("developer"), p("개발자 옵션 설정"))
        assertEquals(FastCommand.OpenSettings("apps"), p("앱 설정"))
    }

    @Test fun koreanModeLanguageRuntimeAndCamera() {
        assertEquals(FastCommand.SetMode(AiMode.OFFLINE), p("오프라인 모드"))
        assertEquals(FastCommand.SetMode(AiMode.ONLINE), p("온라인 모드로 해줘"))
        assertEquals(FastCommand.SetMode(AiMode.AUTO), p("자동 모드"))
        assertNull(p("오프라인"))
        assertEquals(FastCommand.SetLanguage("ko"), p("한국어 모드"))
        assertEquals(FastCommand.SetLanguage("ko"), p("한국어 모드로 해줘"))
        assertEquals(FastCommand.SetLanguage("en"), p("영어로 말해줘"))
        assertEquals(FastCommand.SetLanguage("hi"), p("힌디어로 말해줘"))
        assertEquals(FastCommand.RuntimeControl(RuntimeAction.DOWNLOAD), p("오프라인 모델 다운로드해줘"))
        assertEquals(FastCommand.RuntimeControl(RuntimeAction.STATUS), p("로컬 모델 상태 알려줘"))

        assertEquals(FastCommand.OpenCamera, p("사진 찍어줘"))
        assertEquals(FastCommand.OpenCamera, p("셀카 찍어줘"))
        assertEquals(FastCommand.OpenCamera, p("카메라로 사진 찍어줘"))
    }

    @Test fun koreanAppsYouTubeSearchAndInput() {
        assertEquals(FastCommand.OpenApp("kakaotalk"), p("카톡 켜줘"))
        assertEquals(FastCommand.OpenApp("youtube"), p("유튜브 앱 실행해줘"))
        assertEquals(FastCommand.OpenApp("youtube"), p("유튜브 틀어줘"))
        assertEquals(FastCommand.OpenApp("settings"), p("설정 켜줘"))
        assertEquals(FastCommand.OpenApp("전화"), p("전화 앱 열어줘"))
        assertEquals(FastCommand.PlayYouTube("고양이"), p("유튜브 고양이 틀어 줘"))
        assertEquals(FastCommand.PlayYouTube("고양이"), p("유튜브로 고양이 틀어줘"))
        assertEquals(FastCommand.PlayYouTube("고양이"), p("유튜브에서 고양이 재생해줘"))
        assertEquals(FastCommand.WebSearch("고양이", "google"), p("구글에서 고양이 검색해줘"))
        assertEquals(FastCommand.WebSearch("고양이", "naver"), p("네이버에서 고양이 검색해줘"))
        assertEquals(FastCommand.WebSearch("고양이", "google"), p("고양이 찾아줘"))
        assertEquals(FastCommand.TypeText("안녕하세요"), p("입력해줘 안녕하세요"))
        assertEquals(FastCommand.TypeText("안녕하세요"), p("안녕하세요 입력해줘"))
        assertEquals(FastCommand.TapText("검색"), p("검색 버튼 눌러줘"))
        assertEquals(FastCommand.TapText("전송"), p("전송 눌러줘"))
        assertNull(p("이거 눌러줘"))
    }

    @Test fun koreanMultiStepRequestsGoToPhoneControl() {
        assertNull(p("손전등 켜고 카메라 열어줘"))
        assertNull(p("카톡 열어서 홍길동이한테 안녕 보내"))
        assertNull(p("와이파이 켜고 블루투스 켜줘"))
    }

    @Test fun koreanTaskControl() {
        assertEquals(TaskControl.Cancel(null), TaskControl.parse("취소"))
        assertEquals(TaskControl.Cancel(null), TaskControl.parse("취소해줘"))
        assertEquals(TaskControl.Cancel(null), TaskControl.parse("그만"))
        assertEquals(TaskControl.Cancel(null), TaskControl.parse("그만해줘"))
        assertEquals(TaskControl.Cancel(null), TaskControl.parse("멈춰"))
        assertEquals(TaskControl.Cancel(null), TaskControl.parse("작업 취소"))
        assertEquals(TaskControl.Cancel("유튜브 열어줘"), TaskControl.parse("취소하고 유튜브 열어줘"))
        assertEquals(TaskControl.Cancel("카톡 열어"), TaskControl.parse("그만하고 카톡 열어"))
        assertEquals(TaskControl.Status, TaskControl.parse("뭐 하고 있어"))
        assertEquals(TaskControl.Status, TaskControl.parse("작업 상태"))
        assertEquals(TaskControl.Status, TaskControl.parse("무슨 작업 중이야"))
        assertEquals(TaskControl.Status, TaskControl.parse("지금 뭐해"))
        assertEquals(TaskControl.Background(null), TaskControl.parse("백그라운드로 보내줘"))
        assertEquals(TaskControl.Background(null), TaskControl.parse("백그라운드에서 계속해줘"))
        assertEquals(TaskControl.Background(null), TaskControl.parse("뒤에서 계속해"))
        assertEquals(TaskControl.Background("유튜브 열어줘"), TaskControl.parse("백그라운드로 보내고 유튜브 열어줘"))
        // Navigation and media words are not task controls.
        assertNull(TaskControl.parse("뒤로 가"))
        assertNull(TaskControl.parse("알림 보여줘"))
        assertNull(TaskControl.parse("노래 멈춰"))
        assertNull(TaskControl.parse("정지"))
        assertNull(TaskControl.parse("스톱"))
    }

    @Test fun koreanMemoryIntents() {
        assertEquals(MemoryIntent.Remember("저녁 7시 약속", false), MemoryIntentParser.parse("기억해줘 저녁 7시 약속"))
        assertEquals(MemoryIntent.Remember("내 차는 흰색이야", false), MemoryIntentParser.parse("기억해 내 차는 흰색이야"))
        assertEquals(MemoryIntent.Remember("답변은 짧게", true), MemoryIntentParser.parse("기억해줘 답변은 짧게"))
        assertEquals(MemoryIntent.Forget("여행 계획"), MemoryIntentParser.parse("잊어버려 여행 계획"))
        assertEquals(MemoryIntent.ListAll, MemoryIntentParser.parse("뭐 기억하고 있어"))
        assertEquals(MemoryIntent.ListAll, MemoryIntentParser.parse("기억한 거 보여줘"))
        assertEquals(MemoryIntent.TeachApp("유튜브", "카톡"), MemoryIntentParser.parse("내가 유튜브라고 하면 카톡 열어줘"))
        assertNull(MemoryIntentParser.parse("잊어"))
        assertNull(MemoryIntentParser.parse("기억해줘"))
        // Deleting photos or messages is a phone task, not a memory command.
        assertNull(MemoryIntentParser.parse("사진 지워줘"))
        assertNull(MemoryIntentParser.parse("메시지 삭제해줘"))
        assertNull(MemoryIntentParser.parse("오늘 날씨 알려줘"))
    }

    @Test fun koreanRoutineVoice() {
        assertEquals(RoutineVoice.Command.Run("focus time"), RoutineVoice.parse("run routine focus time"))
        assertEquals(RoutineVoice.Command.Run(null), RoutineVoice.parse("run routine"))
        assertEquals(RoutineVoice.Command.Resume, RoutineVoice.parse("continue routine"))
        assertEquals(RoutineVoice.Command.Cancel, RoutineVoice.parse("cancel routine"))
        assertEquals(RoutineVoice.Command.Run(null), RoutineVoice.parse("루틴 실행"))
        assertEquals(RoutineVoice.Command.Run("공부 시간"), RoutineVoice.parse("루틴 실행 공부 시간"))
        assertEquals(RoutineVoice.Command.Run("공부 시간"), RoutineVoice.parse("루틴 실행해줘 공부 시간"))
        assertEquals(RoutineVoice.Command.Run("공부 시간"), RoutineVoice.parse("루틴 공부 시간 실행해줘"))
        assertEquals(RoutineVoice.Command.Run("공부 시간"), RoutineVoice.parse("공부 시간 루틴 실행해줘"))
        assertEquals(RoutineVoice.Command.Run("스터디 타임"), RoutineVoice.parse("스터디 타임 루틴 실행"))
        assertEquals(RoutineVoice.Command.Resume, RoutineVoice.parse("루틴 계속"))
        assertEquals(RoutineVoice.Command.Resume, RoutineVoice.parse("계속 루틴"))
        assertEquals(RoutineVoice.Command.Resume, RoutineVoice.parse("루틴 계속해줘"))
        assertEquals(RoutineVoice.Command.Cancel, RoutineVoice.parse("루틴 취소"))
        assertEquals(RoutineVoice.Command.Cancel, RoutineVoice.parse("취소 루틴"))
        assertEquals(RoutineVoice.Command.Cancel, RoutineVoice.parse("루틴 멈춰"))
        assertEquals(RoutineVoice.Command.Cancel, RoutineVoice.parse("루틴 취소해줘"))
        assertEquals("study time", RoutineVoice.alias("스터디 타임"))
        assertNull(RoutineVoice.parse("offline mode"))
        assertNull(RoutineVoice.parse("스터디 타임"))
        assertNull(RoutineVoice.parse("카톡 열어줘"))
    }

    @Test fun koreanGuideTopics() {
        assertEquals(FastCommand.Guide(GuideTopic.DARK_THEME), p("다크 모드 켜는 방법 알려줘"))
        assertEquals(FastCommand.Guide(GuideTopic.DARK_THEME), p("다크 모드 켜줘"))
        assertEquals(FastCommand.Guide(GuideTopic.FONT_SIZE), p("글씨 크기 바꿔줘"))
        assertEquals(FastCommand.Guide(GuideTopic.FONT_SIZE), p("글자 크기 어떻게 바꿔"))
        assertEquals(FastCommand.Guide(GuideTopic.NOTIFICATIONS, "kakaotalk"), p("카톡 알림 설정 방법 알려줘"))
        assertEquals(FastCommand.Guide(GuideTopic.NOTIFICATIONS), p("알림 설정 방법 알려줘"))
        assertEquals(FastCommand.Guide(GuideTopic.NOTIFICATIONS, "this app"), p("이 앱 알림 설정 방법 알려줘"))
        // Plain commands are not guides.
        assertEquals(FastCommand.Press("notifications"), p("알림 보여줘"))
        assertEquals(FastCommand.OpenSettings("notification"), p("알림 설정"))
    }

    @Test fun koreanContactMatching() {
        val gildong = ContactEntry(1, "홍길동", listOf(PhoneNumber("010-0000-0000", "mobile", primary = true)))
        val gildong2 = ContactEntry(2, "홍길동", listOf(PhoneNumber("010-0000-0001", "mobile")))
        val mom = ContactEntry(3, "어머니", listOf(PhoneNumber("010-0000-0002", "mobile")))
        assertEquals(listOf(gildong), ContactMatcher.find("홍길동", listOf(gildong, mom)).matches)
        assertEquals(listOf(gildong), ContactMatcher.find("홍길동이", listOf(gildong, mom)).matches)
        assertEquals(listOf(gildong), ContactMatcher.find("홍길동아", listOf(gildong, mom)).matches)
        assertEquals(listOf(mom), ContactMatcher.find("엄마", listOf(gildong, mom)).matches)
        assertTrue(ContactMatcher.find("홍길동", listOf(gildong, gildong2)).ambiguous)
        assertEquals(gildong, ContactMatcher.pick("첫 번째", listOf(gildong, gildong2)))
        assertEquals(gildong2, ContactMatcher.pick("두 번째", listOf(gildong, gildong2)))
        assertEquals(gildong2, ContactMatcher.pick("2번", listOf(gildong, gildong2)))
    }

    @Test fun koreanRoutingKeepsPhoneRequestsOnPhoneControl() {
        assertTrue(TaskRouting.isConversation("뭐 하고 있어"))
        assertFalse(TaskRouting.isConversation("홍길동 번호 알려줘"))
        assertFalse(TaskRouting.isConversation("홍길동 번호 찾아줘"))
        assertFalse(TaskRouting.isConversation("오늘 날씨 어때"))
    }
}
