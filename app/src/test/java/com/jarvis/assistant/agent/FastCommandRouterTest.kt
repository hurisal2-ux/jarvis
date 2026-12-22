package com.jarvis.assistant.agent

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FastCommandRouterTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun matchesTorchCommands() {
        val onResult = FastCommandRouter.execute(context, "turn on the flashlight")
        assertTrue("turn on flashlight should be handled", onResult.handled)

        val offResult = FastCommandRouter.execute(context, "torch off karo")
        assertTrue("torch off karo should be handled", offResult.handled)
    }

    @Test
    fun matchesVolumeCommands() {
        val up = FastCommandRouter.execute(context, "volume up")
        assertTrue("volume up should be handled", up.handled)

        val downHindi = FastCommandRouter.execute(context, "aawaz kam karo")
        assertTrue("aawaz kam karo should be handled", downHindi.handled)

        val mute = FastCommandRouter.execute(context, "mute")
        assertTrue("mute should be handled", mute.handled)
    }

    @Test
    fun matchesMediaCommands() {
        val play = FastCommandRouter.execute(context, "gana bajao")
        assertTrue("gana bajao should be handled", play.handled)

        val pause = FastCommandRouter.execute(context, "pause music")
        assertTrue("pause music should be handled", pause.handled)
    }

    @Test
    fun matchesAlarmAndTimerCommands() {
        val alarm = FastCommandRouter.execute(context, "set alarm for 7:30 am")
        assertTrue("set alarm for 7:30 am should be handled", alarm.handled)

        val timer = FastCommandRouter.execute(context, "set timer for 15 minutes")
        assertTrue("set timer for 15 minutes should be handled", timer.handled)
    }

    @Test
    fun matchesMemoryLearningCommands() {
        val mem = FastCommandRouter.execute(context, "remember that I prefer short answers")
        assertTrue("remember that should be handled", mem.handled)
        assertTrue(mem.summary.contains("remember"))

        val alias = FastCommandRouter.execute(context, "when I say yt open YouTube")
        assertTrue("alias should be handled", alias.handled)
    }

    @Test
    fun matchesAppLaunchCommands() {
        val yt = FastCommandRouter.execute(context, "open YouTube")
        assertTrue("open YouTube should be handled", yt.handled)

        val ytHindi = FastCommandRouter.execute(context, "YouTube kholo")
        assertTrue("YouTube kholo should be handled", ytHindi.handled)

        val directYt = FastCommandRouter.execute(context, "YouTube")
        assertTrue("direct YouTube should be handled", directYt.handled)
    }

    @Test
    fun ignoresComplexConversationalQuestions() {
        val result = FastCommandRouter.execute(context, "What is the capital of France?")
        assertFalse("General question should not be intercepted by fast command router", result.handled)
    }

    @Test
    fun matchesKoreanCommands() {
        val torch = FastCommandRouter.execute(context, "손전등 켜줘")
        assertTrue("손전등 켜줘 should be handled", torch.handled)
        assertTrue("Korean summary expected", torch.summary.contains("손전등"))
        assertTrue("볼륨 올려줘 should be handled", FastCommandRouter.execute(context, "볼륨 올려줘").handled)
        assertTrue("볼륨 40으로 should be handled", FastCommandRouter.execute(context, "볼륨 40으로").handled)
        assertTrue("노래 재생해줘 should be handled", FastCommandRouter.execute(context, "노래 재생해줘").handled)
        assertTrue("설정 열어줘 should be handled", FastCommandRouter.execute(context, "설정 열어줘").handled)
        assertTrue("유튜브 열어줘 should be handled", FastCommandRouter.execute(context, "유튜브 열어줘").handled)
    }

    @Test
    fun koreanContactLookupAsksForPermissionFirst() {
        // Without the contacts permission the permission screen opens and the summary says so (fake name only).
        val r = FastCommandRouter.execute(context, "홍길동 번호 알려줘")
        assertTrue("홍길동 번호 알려줘 should be handled", r.handled)
        assertFalse(r.success)
        assertTrue(r.summary.contains("연락처 권한"))
    }
}
