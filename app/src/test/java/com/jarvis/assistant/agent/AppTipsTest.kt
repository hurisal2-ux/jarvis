package com.jarvis.assistant.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppTipsTest {
    private val labels = mapOf("com.whatsapp" to "WhatsApp", "com.example.bank" to "My Bank")

    @Test fun userTipsMatchTheAppNameAndComeBeforeBuiltInOnes() {
        val tips = AppTips("whats app: Chats with Mum are pinned at the top\nMy Bank: Ask before every transfer", labels::get)
        val block = tips.forForeground("com.whatsapp")!!
        val lines = block.lines()
        assertEquals("Tips for WhatsApp:", lines[0])
        assertEquals("- Chats with Mum are pinned at the top", lines[1])
        assertEquals(1 + 1 + AppTips.BUILT_IN.getValue("com.whatsapp").size, lines.size)
        assertEquals(listOf("Ask before every transfer"), tips.tipsFor("com.example.bank", "My Bank"))
    }

    @Test fun eachAppsTipsAreGivenOnlyOnce() {
        val tips = AppTips("", labels::get)
        assertTrue(tips.forForeground("com.whatsapp") != null)
        assertNull(tips.forForeground("com.whatsapp"))
    }

    @Test fun appsWithoutTipsAndUnknownScreensGiveNothing() {
        val tips = AppTips("", labels::get)
        assertNull(tips.forForeground(null))
        assertNull(tips.forForeground("com.example.bank"))
        // An app first seen without tips is not marked as given.
        assertNull(tips.forForeground("com.example.bank"))
    }

    @Test fun userTipsCanNameThePackageAndAppsWithoutALabel() {
        val tips = AppTips("com.example.notes: The new note button is at the bottom", labels::get)
        assertEquals("Tips for com.example.notes:\n- The new note button is at the bottom", tips.forForeground("com.example.notes"))
    }

    @Test fun parseIgnoresLinesWithoutAnAppOrATip() {
        val parsed = AppTips.parse("no colon here\n: missing app\nChrome:\n Maps : Use https://maps.google.com when stuck \n")
        assertEquals(listOf("maps" to "Use https://maps.google.com when stuck"), parsed)
    }

    @Test fun foldableKakaoTalkAndPickleGuidesAreGivenForThoseApps() {
        val names = mapOf("com.kakao.talk" to "카카오톡", "ai.pickle.android" to "Pickle", "com.example.other" to "Other")
        val tips = AppTips("", names::get)
        val kakao = tips.forForeground("com.kakao.talk")!!
        // Left navigation rail order and the two-pane sending rule (room in the LEFT list, message box on the RIGHT).
        assertTrue(kakao, kakao.indexOf("친구") < kakao.indexOf("채팅") && kakao.indexOf("채팅") < kakao.indexOf("지금"))
        assertTrue(kakao, kakao.indexOf("지금") < kakao.indexOf("쇼핑") && kakao.indexOf("쇼핑") < kakao.indexOf("더보기"))
        assertTrue(kakao, kakao.contains("LEFT") && kakao.contains("RIGHT") && kakao.contains("안읽음"))
        assertTrue(kakao, kakao.contains("검색") && kakao.contains("친구 추가") && kakao.contains("선물함") && kakao.contains("설정"))
        assertTrue(kakao, kakao.contains("오픈채팅") && kakao.contains("숏폼"))
        // Pickle is recognised by its package name or its label, without knowing the exact package.
        val pickle = tips.forForeground("ai.pickle.android")!!
        for (tab in listOf("기본 채팅", "둘러보기", "연락처", "보관함", "나의 피클", "새 미니앱 만들기", "추가 대화")) {
            assertTrue(tab, pickle.contains(tab))
        }
        assertTrue(pickle, pickle.contains("↑") && pickle.contains("마이크") && pickle.contains("+"))
        val byLabel = AppTips("", { if (it == "com.unknown.pkg") "피클" else null })
        assertTrue(byLabel.forForeground("com.unknown.pkg")!!.contains("기본 채팅"))
        assertNull(tips.forForeground("com.example.other"))
    }
}
