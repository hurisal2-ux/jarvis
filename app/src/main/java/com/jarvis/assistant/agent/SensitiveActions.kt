package com.jarvis.assistant.agent

/** Known navigation labels and explicit spoken affirmations for app-generated confirmation prompts. */
object SensitiveActions {
    const val MANUAL = "Please review and complete that action on your phone."
    private val navigationLabels = setOf("search", "back", "home", "menu", "close", "next page", "previous page",
        "खोजें", "वापस", "मेन्यू", "검색", "뒤로", "홈", "메뉴", "닫기", "다음", "이전")

    fun canNavigate(label: String, editable: Boolean): Boolean =
        (editable && !needsConfirmation(label)) || label.trim().lowercase() in navigationLabels

    /**
     * Labels that send, call, pay or delete. English and Korean: Korean apps label their send button 전송/보내기
     * and their call button 전화 걸기, so those must be gated the same way as Send/Call.
     */
    private val SENSITIVE = Regex(
        """^\s*(?:(?:send|call|dial|post|tweet|publish|share|reply|pay|transfer|place order|buy now|confirm payment|delete|submit)\b""" +
            """|(?:전송|보내기|발송|전화\s*걸기|통화\s*걸기|결제|송금|이체|구매|주문|삭제|지우기|제출|게시|공유|답장|올리기))""",
        RegexOption.IGNORE_CASE,
    )
    private val affirmative = setOf("yes", "yeah", "yep", "yup", "sure", "ok", "okay", "confirm", "confirmed",
        "go ahead", "yes go ahead", "yeah go ahead", "do it", "send it", "ok send it", "haan", "han", "ha",
        "theek hai", "thik hai", "kar do", "bhej do", "हाँ", "हां", "ठीक है", "कर दो", "भेज दो", "हां कर दो",
        "네", "예", "응", "어", "넵", "네네", "좋아", "좋아요", "그래", "그래요", "맞아", "맞아요", "확인",
        "확인했어", "보내", "보내줘", "보내세요", "해줘", "해주세요", "오케이")

    /** True for a search box (by its id, hint or label), where Enter only searches. */
    fun isSearchField(node: android.view.accessibility.AccessibilityNodeInfo): Boolean {
        val hint = if (android.os.Build.VERSION.SDK_INT >= 26) node.hintText?.toString().orEmpty() else ""
        val words = listOf(node.viewIdResourceName.orEmpty(), hint, node.contentDescription?.toString().orEmpty())
        return words.any { looksLikeSearch(it) }
    }

    /** "search_edit_text", "Search YouTube", "खोजें": the field searches. */
    fun looksLikeSearch(text: String): Boolean = SEARCH.containsMatchIn(text)
    private val SEARCH = Regex("""search|query|find|खोज|검색""", RegexOption.IGNORE_CASE)

    /** True if tapping a control with this label sends, places or deletes something. */
    fun needsConfirmation(label: String): Boolean = label.isNotBlank() && SENSITIVE.containsMatchIn(label)

    /** True only for a clear yes. Anything unclear, or containing a no, counts as "not confirmed". */
    fun isYes(answer: String?): Boolean {
        return answer?.trim()?.trimEnd('.', '!', '?')?.lowercase()?.replace(Regex("\\s+"), " ") in affirmative
    }
}
