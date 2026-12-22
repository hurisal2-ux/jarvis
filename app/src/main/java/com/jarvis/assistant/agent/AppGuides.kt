package com.jarvis.assistant.agent

/**
 * Built-in screen guides for apps whose layout is easy to misread on a foldable phone (Galaxy Z Fold) with the
 * screen unfolded: two panes side by side. They describe only the structure (navigation rail, tabs, icons, which
 * half holds the list and which the conversation). They never contain anyone's chats, contacts or other personal
 * data, and they stay general so they hold across app updates.
 */
object AppGuides {
    private const val KAKAO_TALK = "com.kakao.talk"

    /** KakaoTalk on the unfolded screen: left navigation rail, single-column Friends tab, two-pane Chats and Now tabs. */
    val KAKAO_TALK_GUIDE: List<String> = listOf(
        "Galaxy Z Fold unfolded (wide screen, two panes): a vertical navigation rail runs down the far LEFT with 5 icons, top to bottom: Friends (친구), Chats (채팅), Now / Open Chat (지금), Shopping (쇼핑), More (더보기, three dots). Tap a rail icon to open that tab.",
        "Friends tab (친구): one full-width column. In the header, four icons sit at the top right, left to right: search (검색), add friend (친구 추가), gifts (선물함), settings (설정). Below are the filter chips '친구' and '소식'.",
        "Chats tab (채팅): split into two panes. The LEFT half is the chat room list (title '채팅'; three icons at its top right: search, new chat, settings; filter chips such as '전체' and '안읽음'). The RIGHT half is the selected conversation (an empty 'TALK' placeholder until a room is chosen).",
        "To send a message to a chat on the unfolded screen: first find and select the room in the LEFT list (tap its search icon and type the name, or scroll the list), wait for the conversation to open on the RIGHT, tap the message field at the bottom of the RIGHT pane, type the text, then tap the send button in that right pane. Do not look for the room list or the message box in the other half.",
        "Now tab (지금, open chat): also two panes. The left list has the filter chips '오픈채팅' and '숏폼'; the selected open chat opens on the right.",
        "When the phone is folded (narrow cover screen) the same tabs sit in a bottom bar and each tab is one column.",
    )

    /** Pickle on the unfolded screen: left sidebar of tabs, right wide chat area with the input bar at the bottom. */
    val PICKLE_GUIDE: List<String> = listOf(
        "Galaxy Z Fold unfolded (wide screen, two panes): the LEFT sidebar lists the tabs, top to bottom: basic chat (기본 채팅), explore (둘러보기), contacts (연락처), archive (보관함), my Pickle (나의 피클), make a new mini-app (새 미니앱 만들기). At the bottom of the sidebar is the '추가 대화' (more conversations) list.",
        "The RIGHT wide pane is the open chat: the conversation fills it from the top, and the input bar runs along its bottom edge — a '+' (attach) button on the left, the text field in the middle, and a microphone (마이크, voice input) and an up-arrow '↑' send button on the right.",
        "To send a message: choose the conversation in the left sidebar if needed, tap the text field at the bottom of the right pane, type the message, then tap '↑' at the right end of the input bar.",
        "The sidebar and the chat are on screen at the same time; a control in one pane is not part of the other.",
    )

    private fun isPickle(pkg: String?, label: String?): Boolean {
        val p = pkg.orEmpty().lowercase()
        val l = label.orEmpty().lowercase()
        return "pickle" in p || "pickle" == l || "피클" in l
    }

    private fun isKakaoTalk(pkg: String?, label: String?): Boolean {
        val p = pkg.orEmpty().lowercase()
        val l = label.orEmpty().lowercase()
        return p == KAKAO_TALK || "kakaotalk" in p || "카카오톡" in l || "카톡" in l
    }

    /** Guide lines for the app in front (by package, or its label when the package is unknown), or an empty list. */
    fun guideFor(pkg: String?, label: String? = null): List<String> = when {
        isKakaoTalk(pkg, label) -> KAKAO_TALK_GUIDE
        isPickle(pkg, label) -> PICKLE_GUIDE
        else -> emptyList()
    }
}
