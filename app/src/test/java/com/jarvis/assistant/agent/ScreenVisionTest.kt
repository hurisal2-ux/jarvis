package com.jarvis.assistant.agent

import com.jarvis.assistant.PROVIDERS
import com.jarvis.assistant.ProviderConfig
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CopyOnWriteArrayList

/** Screen vision: the current screen goes to an OpenAI-compatible (Gemini, OpenAI, ...) model as an image message. */
@RunWith(RobolectricTestRunner::class)
class ScreenVisionTest {
    private val server = MockWebServer()
    private val bodies = CopyOnWriteArrayList<JSONObject>()

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                bodies += JSONObject(request.body.readUtf8())
                return MockResponse().setBody(
                    """{"choices":[{"message":{"role":"assistant","content":"ok"},"finish_reason":"stop"}]}"""
                )
            }
        }
        server.start()
    }

    @After fun stop() = server.shutdown()

    private fun session(): OpenAiCompatibleSession {
        val config = ProviderConfig(
            PROVIDERS.first { it.id == "custom" }, server.url("/v1").toString().trimEnd('/'), "", "vision-model", ""
        )
        return OpenAiCompatibleSession(config, "You are Jarvis.", emptyList())
    }

    @Test
    fun anOpeningScreenshotIsSentAsAMultimodalMessage() {
        session().send("Task: 이 옵션 뭐야\n\n=== SCREEN ===\n...", emptyList(), byteArrayOf(1, 2, 3))
        val messages = bodies.single().getJSONArray("messages")
        // The task text stays a plain text message of its own, so history trimming can never drop it with a picture.
        val task = messages.getJSONObject(1)
        assertEquals("user", task.getString("role"))
        assertTrue(task.getString("content").contains("Task: 이 옵션 뭐야"))
        val shot = messages.getJSONObject(2)
        assertEquals("user", shot.getString("role"))
        val parts = shot.getJSONArray("content")
        assertEquals("text", parts.getJSONObject(0).getString("type"))
        assertEquals("image_url", parts.getJSONObject(1).getString("type"))
        assertTrue(parts.getJSONObject(1).getJSONObject("image_url").getString("url").startsWith("data:image/jpeg;base64,"))
    }

    @Test
    fun aToolScreenshotIsAttachedInAFollowUpUserMessage() {
        session().send(null, listOf(ToolOutput("call_1", "Tapped [3].\n\n=== SCREEN ===\n...", imageJpeg = byteArrayOf(9, 8))))
        val messages = bodies.single().getJSONArray("messages")
        assertEquals("tool", messages.getJSONObject(1).getString("role"))
        val shot = messages.getJSONObject(2)
        assertEquals("user", shot.getString("role"))
        assertEquals("image_url", shot.getJSONArray("content").getJSONObject(1).getString("type"))
    }

    @Test
    fun olderScreenshotsAreDroppedButTheTaskTextStays() {
        val s = session()
        s.send("Task: 카메라 옵션 바꿔줘\n\n=== SCREEN ===\n...", emptyList(), byteArrayOf(1))
        for (i in 1..5) {
            s.send(null, listOf(ToolOutput("call_$i", "Tapped [$i].\n\n=== SCREEN ===\n...", imageJpeg = byteArrayOf(i.toByte()))))
        }
        val messages = bodies.last().getJSONArray("messages")
        var taskText = false
        var pictures = 0
        for (i in 0 until messages.length()) {
            val m = messages.getJSONObject(i)
            if (m.optString("role") != "user") continue
            when (val c = m.opt("content")) {
                is String -> if (c.contains("Task: 카메라 옵션 바꿔줘")) taskText = true
                is JSONArray -> if (c.length() > 1 && c.getJSONObject(1).optString("type") == "image_url") pictures++
            }
        }
        assertTrue("the task text must survive trimming", taskText)
        assertTrue("only the newest screen picture stays in the request: $pictures", pictures in 1..3)
    }
}
