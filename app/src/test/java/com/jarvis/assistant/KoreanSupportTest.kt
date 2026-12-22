package com.jarvis.assistant

import com.jarvis.assistant.agent.SensitiveActions
import com.jarvis.assistant.persona.ReplyLanguage
import com.jarvis.assistant.router.FastCommand
import com.jarvis.assistant.router.FastCommandRouter
import com.jarvis.assistant.router.Lexicon
import com.jarvis.assistant.router.MediaAction
import com.jarvis.assistant.router.QueryKind
import com.jarvis.assistant.router.TaskRouting
import com.jarvis.assistant.router.VolumeChange
import com.jarvis.assistant.service.JarvisService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** Korean mode: Google Korean speech recognition (ko-KR), Korean replies with Android's Korean voice, Korean commands. */
class KoreanSupportTest {
    private fun p(s: String) = FastCommandRouter.parse(s)

    @Test fun koreanListensWithGoogleAndSpeaksKorean() {
        assertEquals("ko-KR", ReplyLanguage.recognizerTag("ko", Locale.US))
        assertEquals(Locale.KOREAN, ReplyLanguage.ttsLocale("ko"))
        assertEquals("en", ReplyLanguage.ttsLocale("en").language)
        assertTrue(ReplyLanguage.instruction("ko").contains("Always answer in Korean"))
        assertTrue(JarvisService.chatPrompt("ko").contains("Always answer in Korean"))
        // English and Hindi modes still answer in English.
        assertTrue(ReplyLanguage.instruction("en").contains("Always answer in English"))
        assertTrue(ReplyLanguage.instruction("hi").contains("always answer in English"))
    }

    @Test fun opensAppsInKorean() {
        assertEquals(FastCommand.OpenApp("kakaotalk"), p("카톡 열어줘"))
        assertEquals(FastCommand.OpenApp("kakaotalk"), p("카카오톡 열어"))
        assertEquals(FastCommand.OpenApp("youtube"), p("유튜브 열어"))
        assertEquals(FastCommand.OpenApp("pickle"), p("피클 열어"))
        assertEquals(FastCommand.OpenApp("settings"), p("설정 열어줘"))
        // Several actions in one Korean sentence go to phone control whole.
        assertNull(p("카톡 열어서 홍길동이 방에 안녕 보내"))
    }

    @Test fun koreanDeviceCommands() {
        assertEquals(FastCommand.Flashlight(true), p("손전등 켜줘"))
        assertEquals(FastCommand.Flashlight(false), p("손전등 꺼"))
        assertEquals(FastCommand.Volume(VolumeChange.UP), p("볼륨 올려줘"))
        assertEquals(FastCommand.Volume(VolumeChange.DOWN), p("소리 줄여"))
        assertEquals(FastCommand.Volume(VolumeChange.SET, 50), p("볼륨 50"))
        assertEquals(FastCommand.Media(MediaAction.PLAY), p("노래 틀어줘"))
        assertEquals(FastCommand.Media(MediaAction.PAUSE), p("음악 일시정지"))
        assertEquals(FastCommand.Media(MediaAction.NEXT), p("다음 노래"))
        assertEquals(FastCommand.Press("back"), p("뒤로 가"))
        assertEquals(FastCommand.Press("home"), p("홈으로 가줘"))
        assertEquals(FastCommand.Screenshot, p("스크린샷 찍어줘"))
        assertEquals(FastCommand.LockScreen, p("화면 잠금"))
        assertEquals(FastCommand.OpenSettings("wifi"), p("와이파이 설정"))
        assertEquals(FastCommand.OpenSettings("wifi", true), p("와이파이 켜"))
        // The camera opens without a model (no AI server needed), however the Korean phrase ends.
        for (phrase in listOf("카메라", "카메라 열어", "카메라 열어줘", "카메라 켜", "카메라 켜줘", "카메라 실행", "카메라 실행해", "카메라 앱 실행해줘", "카메라 보여줘")) {
            assertEquals(phrase, FastCommand.OpenCamera, p(phrase))
        }
    }

    @Test fun koreanQuestionsTimersAndCalls() {
        assertEquals(FastCommand.Ask(QueryKind.TIME), p("지금 몇 시야"))
        assertEquals(FastCommand.Ask(QueryKind.DATE), p("오늘 무슨 요일이야"))
        assertEquals(FastCommand.Ask(QueryKind.BATTERY), p("배터리 얼마야"))
        assertEquals(FastCommand.SetTimer(300), p("타이머 5분"))
        assertEquals(FastCommand.SetAlarm(7, 0), p("알람 7시"))
        assertEquals(FastCommand.SetAlarm(19, 30), p("오후 7시 30분 알람"))
        assertEquals(FastCommand.CallContact("홍길동"), p("홍길동한테 전화 걸어"))
        assertEquals(FastCommand.CallContact("홍길동"), p("홍길동에게 전화해"))
    }

    @Test fun koreanSearchAndYouTube() {
        assertEquals(FastCommand.WebSearch("고양이", "google"), p("고양이 검색해줘"))
        assertEquals(FastCommand.WebSearch("고양이", "youtube"), p("유튜브 고양이 검색해"))
        assertEquals(FastCommand.PlayYouTube("고양이"), p("유튜브 고양이 틀어줘"))
        assertEquals(FastCommand.SetLanguage("ko"), p("한국어로 말해줘"))
        assertEquals(FastCommand.SetLanguage("ko"), p("korean mode"))
    }

    @Test fun koreanRoutingAndLanguageHelpers() {
        assertTrue(Lexicon.hasHangul("카톡"))
        assertFalse(Lexicon.hasHangul("kakaotalk"))
        // A Korean question about nothing on the phone goes to chat; a request using an app goes to phone control.
        assertTrue(TaskRouting.isConversation("뭐 하고 있어"))
        assertFalse(TaskRouting.isConversation("카톡 열어서 홍길동이한테 안녕 보내"))
    }

    @Test fun koreanSendButtonsAndAnswersNeedConfirmation() {
        for (label in listOf("전송", "보내기", "전화 걸기", "결제", "삭제")) {
            assertTrue(label, SensitiveActions.needsConfirmation(label))
        }
        for (label in listOf("검색", "뒤로", "메시지 입력")) {
            assertFalse(label, SensitiveActions.needsConfirmation(label))
        }
        for (a in listOf("네", "응", "좋아요", "확인", "보내줘")) assertTrue(a, SensitiveActions.isYes(a))
        for (a in listOf("아니", "잠깐만", "안 돼", "취소")) assertFalse(a.toString(), SensitiveActions.isYes(a))
        assertTrue(SensitiveActions.looksLikeSearch("검색"))
    }
}
