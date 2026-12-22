package com.jarvis.assistant.agent

/**
 * Screen vision for phone control: how big a screenshot is sent to the model, and whether a request is about
 * something that may only be visible on the screen (an object in the camera view, a photo, an icon, an option).
 * Pure logic, no Android classes, so it is unit-tested on the JVM.
 */
object Vision {
    /** The longest side of a screenshot sent to the model, in pixels. Small enough to keep tokens and upload small. */
    const val MAX_EDGE = 1024
    /** JPEG quality of a screenshot sent to the model. */
    const val JPEG_QUALITY = 70

    /** Words (Korean and English) that usually mean the answer depends on what is on the screen. */
    private val VISUAL_WORDS = listOf(
        "화면", "보여", "보이는", "봐줘", " 봐", "물건", "옵션", "사진", "이미지", "아이콘", "카메라", "글자", "색깔", "모양",
        "생겼", "찾아줘", "찾아봐", "어떻게 생", "어디 있",
        "screen", "look at", "visible", "photo", "picture", "image", "icon", "option", "camera", "what is this", "where is",
    )

    /** True when [task] mentions something that may only be visible (screen, object, photo, icon, option...). */
    fun looksVisual(task: String): Boolean {
        val t = task.lowercase()
        return VISUAL_WORDS.any { it in t }
    }

    /**
     * Providers whose chat models take images in a message, so the current screen can be shared with them
     * automatically. Text-only servers (Groq, LM Studio, Ollama...) still get the screen text and the look_at_screen
     * tool, so sharing a picture with them never turns a working request into an HTTP 400.
     */
    private val VISION_PROVIDERS = setOf("gemini", "openai", "anthropic", "openrouter")

    fun autoShareSupported(providerId: String): Boolean = providerId in VISION_PROVIDERS

    /** The factor a [width] x [height] screenshot is scaled by so its longest side is at most [maxEdge]. */
    fun scaleFor(width: Int, height: Int, maxEdge: Int = MAX_EDGE): Float {
        val longest = maxOf(width, height).coerceAtLeast(1)
        return if (longest <= maxEdge) 1f else maxEdge.toFloat() / longest
    }

    /** Size of a [width] x [height] screenshot after scaling its longest side to at most [maxEdge] (never below 1 px). */
    fun scaledSize(width: Int, height: Int, maxEdge: Int = MAX_EDGE): Pair<Int, Int> {
        val scale = scaleFor(width, height, maxEdge)
        return maxOf(1, (width * scale).toInt()) to maxOf(1, (height * scale).toInt())
    }
}
