package com.jarvis.assistant.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionTest {

    @Test
    fun visualRequestsAreRecognisedInKoreanAndEnglish() {
        for (t in listOf(
            "화면 봐줘", "화면에 뭐 있어", "이 물건이 뭐야", "카메라에 보이는 옵션 바꿔줘", "사진 찾아줘", "이 이미지 설명해줘",
            "아이콘 어디 있어", "what is this", "look at the screen", "change the camera option", "find the photo",
        )) assertTrue(t, Vision.looksVisual(t))
        for (t in listOf(
            "카카오톡 열어줘", "친구한테 안녕 보내", "set a timer for 5 minutes", "what time is it", "open youtube",
        )) assertFalse(t, Vision.looksVisual(t))
    }

    @Test
    fun screenVisionIsSharedOnlyWithVisionProviders() {
        for (p in listOf("gemini", "openai", "anthropic", "openrouter")) assertTrue(p, Vision.autoShareSupported(p))
        for (p in listOf("groq", "lmstudio", "ollama", "custom")) assertFalse(p, Vision.autoShareSupported(p))
    }

    @Test
    fun screenshotsAreScaledByTheirLongestEdge() {
        // An unfolded Galaxy Z Fold screen is wider than tall; the long edge is capped, the aspect ratio kept.
        assertEquals(1024 to 819, Vision.scaledSize(2208, 1768, Vision.MAX_EDGE))
        assertEquals(819 to 1024, Vision.scaledSize(1768, 2208, Vision.MAX_EDGE))
        assertEquals(1f, Vision.scaleFor(1000, 800, Vision.MAX_EDGE))
        assertEquals(1000 to 800, Vision.scaledSize(1000, 800, Vision.MAX_EDGE))
        assertEquals(2048 to 2048, Vision.scaledSize(4096, 4096, 2048))
        assertEquals(1 to 1, Vision.scaledSize(1, 1, 1024))
        assertEquals(1024 to 819, Vision.scaledSize(2208, 1768))
        assertEquals(70, Vision.JPEG_QUALITY)
    }
}
