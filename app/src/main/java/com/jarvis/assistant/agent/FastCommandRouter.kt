package com.jarvis.assistant.agent

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings as AndroidSettings
import android.util.Log
import android.view.KeyEvent
import com.jarvis.assistant.accessibility.JarvisAccessibilityService
import com.jarvis.assistant.contacts.ContactMatcher
import com.jarvis.assistant.contacts.ContactResolver
import com.jarvis.assistant.contacts.PermissionActivity
import com.jarvis.assistant.memory.MemoryManager
import java.util.Calendar
import java.util.Locale

data class FastCommandResult(
    val handled: Boolean,
    val success: Boolean = true,
    val summary: String = ""
)

/**
 * Deterministic fast-command router.
 * Executes simple phone commands, app launches, system toggles, media keys,
 * navigation, alarms, and calls in < 50ms without invoking the LLM or network.
 */
object FastCommandRouter {

    private const val TAG = "FastCommandRouter"

    /** True for Korean input, so the spoken summary can be Korean too. */
    private fun ko(s: String) = s.any { it in '\uAC00'..'\uD7A3' }
    private fun msg(isKo: Boolean, en: String, kr: String) = if (isKo) kr else en

    fun execute(context: Context, rawTask: String): FastCommandResult {
        val task = rawTask.trim()
        val lower = task.lowercase(Locale.ROOT)
        val memory = MemoryManager.get(context)

        // Check for learned command corrections first
        val corrected = memory.findCorrection(lower)
        val effectiveTask = corrected ?: lower

        // 1. Direct Memory / Personalization Commands
        handleMemoryCommands(context, task, lower, memory)?.let { return it }

        // 2. Flashlight / Torch
        handleFlashlight(context, effectiveTask)?.let { return it }

        // 3. Volume & Audio Controls
        handleVolume(context, effectiveTask)?.let { return it }

        // 4. Media Playback Controls
        handleMedia(context, effectiveTask)?.let { return it }

        // 5. Navigation & Accessibility Keys
        handleNavigation(effectiveTask)?.let { return it }

        // 6. Camera
        handleCamera(context, effectiveTask)?.let { return it }

        // 7. System Settings
        handleSettings(context, effectiveTask)?.let { return it }

        // 8. Alarms & Timers
        handleAlarmsAndTimers(context, effectiveTask)?.let { return it }

        // 9. Phone Calls
        handlePhoneCalls(context, effectiveTask)?.let { return it }

        // 9b. Contact lookup ("연락처에서 ○○ 찾아줘", "○○ 번호 알려줘", "연락처 검색")
        handleContactLookup(context, effectiveTask)?.let { return it }

        // 10. Web Search
        handleWebSearch(context, effectiveTask)?.let { return it }

        // 11. Fast App Launching (with Hindi, Hinglish, & alias matching)
        handleAppLaunch(context, effectiveTask, memory)?.let { return it }

        return FastCommandResult(handled = false)
    }

    // ---- 1. Memory Commands ----
    private fun handleMemoryCommands(context: Context, raw: String, lower: String, memory: MemoryManager): FastCommandResult? {
        // "remember that [fact]" / "yaad rakhna ki [fact]"
        val rememberRegex = Regex("""^(?:remember\s+(?:that\s+)?|yaad\s+(?:rakhna|rakho)\s+(?:ki\s+)?)(.+)$""")
        rememberRegex.find(lower)?.let { match ->
            val fact = match.groupValues[1].trim()
            val colonIdx = fact.indexOf("is")
            val (key, value) = if (colonIdx > 0 && colonIdx < fact.length - 3) {
                fact.substring(0, colonIdx).trim() to fact.substring(colonIdx + 2).trim()
            } else {
                "fact" to fact
            }
            memory.saveFact(key, value)
            return FastCommandResult(true, true, "Got it, I'll remember that.")
        }

        // "when I say [X] open [Y]" / "jab main [X] bolu tab [Y] kholna"
        val aliasRegex1 = Regex("""^when\s+i\s+say\s+['"]?([^'"]+)['"]?\s+(?:open|launch)\s+['"]?([^'"]+)['"]?$""")
        val aliasRegex2 = Regex("""^jab\s+main\s+['"]?([^'"]+)['"]?\s+bolu\s+tab\s+['"]?([^'"]+)['"]?\s+kholna$""")

        val aliasMatch = aliasRegex1.find(lower) ?: aliasRegex2.find(lower)
        if (aliasMatch != null) {
            val trigger = aliasMatch.groupValues[1].trim()
            val target = aliasMatch.groupValues[2].trim()
            memory.saveAlias(trigger, target)
            return FastCommandResult(true, true, msg(ko(raw), "Got it. When you say '$trigger', I will open '$target'.", "알겠어요. '$trigger'라고 하면 '$target'을(를) 열게요."))
        }

        // Korean: "기억해줘 저녁 7시 약속", "외워줘 ..."
        val rememberKo = Regex("""^(?:기억해|기억해줘|기억해요|기억해주세요|외워|외워줘|외워주세요|잊지\s*마|잊지\s*말아줘|잊지\s*말아주세요)(?:\s*(?:줘|둬|요))?[\s,:]*(.+)$""")
        rememberKo.find(lower)?.let { match ->
            val fact = match.groupValues[1].trim()
            if (fact.length >= 2) {
                memory.saveFact("fact", fact)
                return FastCommandResult(true, true, "알겠어요, 기억할게요.")
            }
        }

        // Korean alias: "내가 유튜브라고 하면 유튜브 열어줘"
        val aliasKo = Regex("""^(?:내가|만약)?\s*['"]?(.+?)['"]?\s*(?:이라고|라고)\s*(?:하면|말하면|했을\s*때)\s*['"]?(.+?)['"]?\s*(?:앱|어플)?\s*(?:을|를)?\s*(?:열어|열어줘|열어주세요|실행해|실행해줘|켜줘|띄워줘|시작해줘)$""")
        aliasKo.matchEntire(lower)?.let { match ->
            val trigger = match.groupValues[1].trim()
            val target = match.groupValues[2].trim()
            if (trigger.isNotEmpty() && target.isNotEmpty()) {
                memory.saveAlias(trigger, target)
                return FastCommandResult(true, true, "알겠어요. '$trigger'라고 하면 '$target'을(를) 열게요.")
            }
        }

        return null
    }

    // ---- 2. Flashlight ----
    private fun handleFlashlight(context: Context, lower: String): FastCommandResult? {
        val isKo = ko(lower)
        val onKo = Regex("""(?:손전등|플래시|플래쉬|후레쉬|후래쉬|토치)\s*(?:을|를|좀)?\s*(?:켜|켜줘|켜주세요|켜라|켜기|켜줄래|켜봐)""").containsMatchIn(lower)
        val offKo = Regex("""(?:손전등|플래시|플래쉬|후레쉬|후래쉬|토치)\s*(?:을|를|좀)?\s*(?:꺼|꺼줘|꺼주세요|꺼라|꺼줄래|꺼봐|끄기|꺼버려)""").containsMatchIn(lower)
        val onMatch = Regex("""\b(turn\s+on\s+(?:the\s+)?(?:flashlight|torch)|(?:flashlight|torch)\s+on|torch\s+jalao|torch\s+on\s+karo|batti\s+jalao)\b""").containsMatchIn(lower) || onKo
        val offMatch = Regex("""\b(turn\s+off\s+(?:the\s+)?(?:flashlight|torch)|(?:flashlight|torch)\s+off|torch\s+band\s+karo|torch\s+off\s+karo|batti\s+bujhao)\b""").containsMatchIn(lower) || offKo

        if (!onMatch && !offMatch) return null

        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            val cameraId = cm?.cameraIdList?.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: cm?.cameraIdList?.firstOrNull()

            if (cm != null && cameraId != null) {
                cm.setTorchMode(cameraId, onMatch)
                FastCommandResult(true, true, msg(isKo, if (onMatch) "Flashlight turned on." else "Flashlight turned off.",
                    if (onMatch) "손전등 켰어요." else "손전등 껐어요."))
            } else {
                FastCommandResult(true, false, msg(isKo, "Flashlight is not available on this device.", "이 휴대폰에는 손전등이 없어요."))
            }
        } catch (e: Exception) {
            Log.e(TAG, "toggle flashlight failed", e)
            FastCommandResult(true, false, msg(isKo, "Could not control the flashlight.", "손전등을 제어하지 못했어요."))
        }
    }

    // ---- 3. Volume ----
    private fun handleVolume(context: Context, lower: String): FastCommandResult? {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null

        val isKo = ko(lower)
        val koMax = Regex("""(?:볼륨|음량|소리|스피커)\s*(?:을|를|좀)?\s*(?:최대|최대로|맥스|최고|가득)""").containsMatchIn(lower)
        val koSet = Regex("""^(?:볼륨|음량|소리|스피커)\s*(?:을|를)?\s*(\d{1,3})\s*(?:%|퍼센트|으로|로)?\s*(?:해줘|해|설정|설정해|설정해줘|맞춰줘|맞춰|으로)?$""").find(lower)
        val isUp = Regex("""\b(increase\s+volume|volume\s+up|sound\s+badhao|volume\s+badha\s+do|aawaz\s+badhao|louder)\b""").containsMatchIn(lower) ||
            Regex("""(?:볼륨|음량|소리|스피커)\s*(?:을|를|좀)?\s*(?:올려|올려줘|올려주세요|올려라|높여|높여줘|높여주세요|키워|키워줘|키워주세요|크게|높게)""").containsMatchIn(lower)
        val isDown = Regex("""\b(decrease\s+volume|volume\s+down|sound\s+kam\s+karo|volume\s+kam\s+karo|aawaz\s+kam\s+karo|lower\s+volume|softer)\b""").containsMatchIn(lower) ||
            Regex("""(?:볼륨|음량|소리|스피커)\s*(?:을|를|좀)?\s*(?:줄여|줄여줘|줄여주세요|줄여라|낮춰|낮춰줘|낮춰주세요|내려줘|내려주세요|작게|낮게)""").containsMatchIn(lower)
        val koMute = Regex("""^(?:음소거|무음)(?:\s*(?:해|해줘|해주세요|로|모드))?$|(?:볼륨|음량|소리|스피커)\s*(?:을|를|좀)?\s*(?:꺼|꺼줘|꺼주세요|꺼라|끄기|음소거)""").containsMatchIn(lower)
        val isMute = Regex("""\b(mute(?:\s+volume)?|silent(?:\s+kar\s+do)?|volume\s+mute\s+karo)\b""").containsMatchIn(lower) || koMute
        val koUnmute = Regex("""(?:음소거|무음)\s*(?:해제|해제해|해제해줘|해제해주세요|풀어|풀어줘|풀어주세요|취소)|(?:볼륨|음량|소리|스피커)\s*(?:을|를|좀)?\s*(?:켜|켜줘|켜주세요|켜기)""").containsMatchIn(lower)
        val isUnmute = Regex("""\b(unmute(?:\s+volume)?|unmute\s+karo)\b""").containsMatchIn(lower) || koUnmute
        val isMax = Regex("""\b(max\s+volume|full\s+volume|volume\s+full(?:\s+kar\s+do)?)\b""").containsMatchIn(lower) || koMax

        return when {
            isMax -> {
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, max, AudioManager.FLAG_SHOW_UI)
                FastCommandResult(true, true, msg(isKo, "Volume set to maximum.", "볼륨을 최대로 올렸어요."))
            }
            koSet != null -> {
                val percent = koSet.groupValues[1].toIntOrNull() ?: return null
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val level = (percent * max / 100f).toInt().coerceIn(0, max)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, level, AudioManager.FLAG_SHOW_UI)
                FastCommandResult(true, true, "볼륨을 ${percent}%로 설정했어요.")
            }
            isUnmute -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                FastCommandResult(true, true, msg(isKo, "Unmuted.", "소리를 켰어요."))
            }
            isMute -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                FastCommandResult(true, true, msg(isKo, "Muted.", "음소거했어요."))
            }
            isUp -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                FastCommandResult(true, true, msg(isKo, "Volume increased.", "볼륨을 올렸어요."))
            }
            isDown -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                FastCommandResult(true, true, msg(isKo, "Volume decreased.", "볼륨을 줄였어요."))
            }
            else -> null
        }
    }

    // ---- 4. Media Controls ----
    private fun handleMedia(context: Context, lower: String): FastCommandResult? {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        val isKo = ko(lower)

        val playKo = Regex("""(?:음악|노래|뮤직|곡)\s*(?:을|를|좀)?\s*(?:틀어|틀어줘|틀어주세요|틀어라|재생|재생해|재생해줘|재생해주세요|플레이|켜줘|켜)|^(?:재생해|재생해줘|틀어|틀어줘|틀어주세요|플레이|플레이해|플레이해줘)$""").containsMatchIn(lower)
        val pauseKo = Regex("""(?:음악|노래|뮤직|곡)\s*(?:을|를|좀)?\s*(?:멈춰|멈춰줘|멈춰주세요|일시정지|일시정지해|정지|정지해|꺼|꺼줘|꺼주세요|그만|그만해|스톱)|^(?:일시정지|일시정지해|일시정지해줘|정지|정지해|정지해줘|스톱)$""").containsMatchIn(lower)
        val nextKo = Regex("""^(?:다음|다음\s*곡|다음곡|다음\s*곡으로|다음곡으로|다음\s*노래|다음\s*노래로|넘겨|넘겨줘|넘겨주세요|스킵|스킵해|스킵해줘)(?:\s*(?:틀어|틀어줘|재생|재생해|재생해줘))?$""").containsMatchIn(lower)
        val prevKo = Regex("""^(?:이전|이전\s*곡|이전곡|이전\s*곡으로|이전곡으로|이전\s*노래|이전\s*노래로|뒤로|돌아가|돌아가줘)(?:\s*(?:틀어|틀어줘|재생|재생해|재생해줘))?$""").containsMatchIn(lower)
        val isPlay = Regex("""\b(play\s+music|resume\s+music|play\s+song|gana\s+bajao|gana\s+chalao|music\s+chalao)\b""").containsMatchIn(lower) || playKo
        val isPause = Regex("""\b(pause\s+music|stop\s+music|pause\s+song|gana\s+roko|gana\s+band\s+karo|music\s+band\s+karo)\b""").containsMatchIn(lower) || pauseKo
        val isNext = Regex("""\b(next\s+song|next\s+track|skip\s+song|agla\s+gana)\b""").containsMatchIn(lower) || nextKo
        val isPrev = Regex("""\b(previous\s+song|previous\s+track|pichla\s+gana)\b""").containsMatchIn(lower) || prevKo

        return when {
            isPlay -> {
                sendMediaKey(am, KeyEvent.KEYCODE_MEDIA_PLAY)
                FastCommandResult(true, true, msg(isKo, "Playing music.", "음악을 재생할게요."))
            }
            isPause -> {
                sendMediaKey(am, KeyEvent.KEYCODE_MEDIA_PAUSE)
                FastCommandResult(true, true, msg(isKo, "Paused music.", "음악을 일시정지했어요."))
            }
            isNext -> {
                sendMediaKey(am, KeyEvent.KEYCODE_MEDIA_NEXT)
                FastCommandResult(true, true, msg(isKo, "Next track.", "다음 곡으로 넘길게요."))
            }
            isPrev -> {
                sendMediaKey(am, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                FastCommandResult(true, true, msg(isKo, "Previous track.", "이전 곡으로 돌아갈게요."))
            }
            else -> null
        }
    }

    private fun sendMediaKey(am: AudioManager, keyCode: Int) {
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    // ---- 5. Navigation & Accessibility Keys ----
    private fun handleNavigation(lower: String): FastCommandResult? {
        val a11y = JarvisAccessibilityService.instance ?: return null
        val isKo = ko(lower)

        val backKo = Regex("""^(?:뒤로|뒤로\s*가|뒤로\s*가줘|뒤로\s*가세요|뒤로\s*돌아가|뒤로\s*돌아가줘|뒤로가기|이전\s*화면|이전\s*화면으로)$""").containsMatchIn(lower)
        val homeKo = Regex("""^(?:홈|홈으로|홈으로\s*가|홈으로\s*가줘|홈으로\s*가세요|홈\s*화면|홈\s*화면으로|홈\s*화면\s*가줘|바탕화면|바탕화면으로)$""").containsMatchIn(lower)
        val recentsKo = Regex("""^(?:최근|최근에\s*사용한|실행\s*중인|켜져\s*있는)\s*앱(?:들)?(?:\s*(?:목록|화면))?(?:\s*(?:을|를)?\s*(?:열어|열어줘|열어주세요|보여줘|보여주세요))?$|^(?:앱\s*전환|앱\s*목록|앱\s*스위처)$""").containsMatchIn(lower)
        val notifsKo = Regex("""^(?:내\s*)?알림(?:창|패널|바|목록|센터)?\s*(?:을|를|좀)?\s*(?:열어|열어줘|열어주세요|보여줘|보여주세요|내려줘|내려주세요|확인해|확인해줘|확인해주세요)?$""").containsMatchIn(lower)
        val quickKo = Regex("""^(?:빠른|퀵)\s*설정(?:창|패널)?\s*(?:을|를)?\s*(?:열어|열어줘|보여줘|보여주세요|내려줘|내려주세요)?$""").containsMatchIn(lower)
        val scrollDownKo = Regex("""^(?:(?:아래로|밑으로|아래|밑)\s*(?:내려|내려줘|내려주세요|스크롤|스크롤해|스크롤해줘)|(?:스크롤|화면)\s*(?:을|를)?\s*(?:아래로|밑으로|내려|내려줘|내려주세요))$""").containsMatchIn(lower)
        val scrollUpKo = Regex("""^(?:(?:위로|위)\s*(?:올려|올려줘|올려주세요|스크롤|스크롤해|스크롤해줘)|(?:스크롤|화면)\s*(?:을|를)?\s*(?:위로|올려|올려줘|올려주세요))$""").containsMatchIn(lower)
        val screenshotKo = Regex("""^(?:스크린샷|스샷|화면\s*캡처|화면\s*스크린샷)\s*(?:을|를)?\s*(?:찍어|찍어줘|찍어주세요|찍어라|촬영해|촬영해줘)?$""").containsMatchIn(lower)

        val isBack = Regex("""\b(go\s+back|back\s+jao|piche\s+jao|back\s+karo)\b""").containsMatchIn(lower) || lower == "back" || backKo
        val isHome = Regex("""\b(go\s+home|home\s+screen|home\s+par\s+jao)\b""").containsMatchIn(lower) || lower == "home" || homeKo
        val isRecents = Regex("""\b(recent\s+apps|recent\s+tasks|recents|recent\s+kholo)\b""").containsMatchIn(lower) || recentsKo
        val isNotifs = Regex("""\b(notifications|open\s+notifications|notification\s+panel|notifications\s+dikhao)\b""").containsMatchIn(lower) || notifsKo
        val isQuickSettings = Regex("""\b(quick\s+settings|open\s+quick\s+settings)\b""").containsMatchIn(lower) || quickKo
        val isScrollDown = Regex("""\b(scroll\s+down|niche\s+scroll\s+karo|niche\s+jao)\b""").containsMatchIn(lower) || scrollDownKo
        val isScrollUp = Regex("""\b(scroll\s+up|upar\s+scroll\s+karo|upar\s+jao)\b""").containsMatchIn(lower) || scrollUpKo
        val isScreenshot = Regex("""\b(take\s+screenshot|screenshot\s+lo|screenshot\s+khicho|take\s+a\s+screenshot)\b""").containsMatchIn(lower) || screenshotKo

        return when {
            isBack -> {
                a11y.pressKey("back")
                FastCommandResult(true, true, msg(isKo, "Went back.", "뒤로 갔어요."))
            }
            isHome -> {
                a11y.pressKey("home")
                FastCommandResult(true, true, msg(isKo, "Going home.", "홈으로 갈게요."))
            }
            isRecents -> {
                a11y.pressKey("recents")
                FastCommandResult(true, true, msg(isKo, "Showing recent apps.", "최근 앱을 열게요."))
            }
            isNotifs -> {
                a11y.pressKey("notifications")
                FastCommandResult(true, true, msg(isKo, "Opening notifications.", "알림창을 열게요."))
            }
            isQuickSettings -> {
                a11y.pressKey("quick_settings")
                FastCommandResult(true, true, msg(isKo, "Opening quick settings.", "빠른 설정을 열게요."))
            }
            isScrollDown -> {
                a11y.scroll(null, "down")
                FastCommandResult(true, true, msg(isKo, "Scrolled down.", "아래로 스크롤했어요."))
            }
            isScrollUp -> {
                a11y.scroll(null, "up")
                FastCommandResult(true, true, msg(isKo, "Scrolled up.", "위로 스크롤했어요."))
            }
            isScreenshot -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val ok = a11y.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
                    FastCommandResult(true, ok, msg(isKo, if (ok) "Screenshot taken." else "Could not take screenshot.", if (ok) "스크린샷을 찍었어요." else "스크린샷을 찍지 못했어요."))
                } else {
                    FastCommandResult(true, false, msg(isKo, "Screenshot requires Android 11 or higher.", "스크린샷은 Android 11 이상에서만 돼요."))
                }
            }
            else -> null
        }
    }

    // ---- 6. Camera ----
    private fun handleCamera(context: Context, lower: String): FastCommandResult? {
        val isKo = ko(lower)
        val isCamera = Regex("""\b(open\s+camera|camera\s+kholo|take\s+photo|take\s+picture|photo\s+khicho)\b""").containsMatchIn(lower) ||
            Regex("""^(?:카메라|camera)\s*(?:앱|어플)?\s*(?:을|를)?\s*(?:열어|열어줘|열어주세요|열어라|켜|켜줘|켜주세요|켜기|실행해|실행해줘|실행|보여줘|보여주세요)?$""").matches(lower) ||
            Regex("""^(?:사진|셀카|셀피)\s*(?:을|를|좀)?\s*(?:찍어|찍어줘|찍어주세요|찍어라|촬영해|촬영해줘)$""").matches(lower)
        if (!isCamera) return null

        return try {
            val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            FastCommandResult(true, true, msg(isKo, "Opening camera.", "카메라를 열게요."))
        } catch (e: Exception) {
            Log.e(TAG, "open camera failed", e)
            FastCommandResult(true, false, msg(isKo, "Could not open camera.", "카메라를 열지 못했어요."))
        }
    }

    // ---- 7. System Settings ----
    private fun handleSettings(context: Context, lower: String): FastCommandResult? {
        val isKo = ko(lower)
        val wifiKo = Regex("""^(?:와이파이|wifi|wi-fi)\s*(?:설정)?\s*(?:을|를)?\s*(?:열어|열어줘|열어주세요|켜|켜줘|켜주세요|보여줘|보여주세요)?$""").matches(lower)
        val btKo = Regex("""^(?:블루투스|bluetooth)\s*(?:설정)?\s*(?:을|를)?\s*(?:열어|열어줘|열어주세요|켜|켜줘|켜주세요|보여줘|보여주세요)?$""").matches(lower)
        val settingsKo = Regex("""^(?:설정|세팅)\s*(?:화면)?\s*(?:을|를)?\s*(?:열어|열어줘|열어주세요|열어라|보여줘|보여주세요)?$""").matches(lower)
        val isWifi = Regex("""\b(open\s+wi-?fi\s+settings|wi-?fi\s+settings)\b""").containsMatchIn(lower) || wifiKo
        val isBt = Regex("""\b(open\s+bluetooth\s+settings|bluetooth\s+settings)\b""").containsMatchIn(lower) || btKo
        val isGeneralSettings = Regex("""\b(open\s+settings|settings\s+kholo)\b""").containsMatchIn(lower) || settingsKo

        return when {
            isWifi -> {
                val intent = Intent(AndroidSettings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                FastCommandResult(true, true, msg(isKo, "Opening Wi-Fi settings.", "와이파이 설정을 열게요."))
            }
            isBt -> {
                val intent = Intent(AndroidSettings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                FastCommandResult(true, true, msg(isKo, "Opening Bluetooth settings.", "블루투스 설정을 열게요."))
            }
            isGeneralSettings -> {
                val intent = Intent(AndroidSettings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                FastCommandResult(true, true, msg(isKo, "Opening Settings.", "설정을 열게요."))
            }
            else -> null
        }
    }

    // ---- 8. Alarms & Timers ----
    private fun handleAlarmsAndTimers(context: Context, lower: String): FastCommandResult? {
        val isKo = ko(lower)
        // Korean alarm: "알람 7시", "오후 7시 30분 알람", "7시에 알람 맞춰줘"
        val koAlarm = Regex("""^(?:알람을?\s*)?(오전|오후|아침|점심|저녁|밤|새벽)?\s*(\d{1,2})\s*(?:시|:)\s*(?:(\d{1,2})\s*분)?\s*(?:에)?\s*(?:알람을?\s*)?(?:맞춰|맞춰줘|맞춰주세요|설정|설정해|설정해줘|해|해줘|울려|울려줘)?$""")
        if ("알람" in lower) koAlarm.matchEntire(lower)?.let { m ->
            var hour = m.groupValues[2].toIntOrNull() ?: return@let
            val minute = (m.groupValues[3].toIntOrNull() ?: 0).coerceIn(0, 59)
            val part = m.groupValues[1]
            val pm = part in setOf("오후", "저녁", "밤", "점심")
            if (hour !in 0..23) return@let
            if (hour <= 12) {
                if (pm && hour < 12) hour += 12
                if (!pm && hour == 12 && (part in setOf("오전", "아침", "새벽"))) hour = 0
            }
            return try {
                val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, hour)
                    putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    putExtra(AlarmClock.EXTRA_MESSAGE, "Jarvis Alarm")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                val h12 = if (hour % 12 == 0) 12 else hour % 12
                FastCommandResult(true, true, "${if (hour < 12) "오전" else "오후"} ${h12}시 ${minute}분 알람을 시계 앱에 맞춰 달라고 했어요.")
            } catch (e: Exception) {
                FastCommandResult(true, false, "알람을 맞출 시계 앱을 찾지 못했어요.")
            }
        }

        // Korean timer: "타이머 5분", "5분 타이머", "10초 타이머 시작해줘"
        if ("타이머" in lower) {
            val durations = Regex("""(\d+)\s*(초|분|시간)""").findAll(lower)
            var seconds = 0
            for (d in durations) {
                val n = d.groupValues[1].toIntOrNull() ?: continue
                seconds += when (d.groupValues[2]) {
                    "초" -> n
                    "분" -> n * 60
                    else -> n * 3600
                }
            }
            if (seconds > 0) {
                val clamped = seconds.coerceAtMost(24 * 3600)
                return try {
                    val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                        putExtra(AlarmClock.EXTRA_LENGTH, clamped)
                        putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                        putExtra(AlarmClock.EXTRA_MESSAGE, "Jarvis Timer")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    val label = when {
                        clamped % 3600 == 0 -> "${clamped / 3600}시간"
                        clamped % 60 == 0 -> "${clamped / 60}분"
                        else -> "${clamped}초"
                    }
                    FastCommandResult(true, true, "시계 앱에 ${label} 타이머를 시작해 달라고 했어요.")
                } catch (e: Exception) {
                    FastCommandResult(true, false, "타이머를 시작할 시계 앱을 찾지 못했어요.")
                }
            }
        }

        // Alarms: "set alarm for 7:30 am", "set alarm for 6 am", "alarm lagao 7 baje"
        val alarmRegex = Regex("""(?:set\s+(?:an\s+)?alarm\s+for|alarm\s+lagao)\s+(\d{1,2})(?::(\d{2}))?\s*(am|pm|baje)?""")
        alarmRegex.find(lower)?.let { match ->
            var hour = match.groupValues[1].toIntOrNull() ?: return@let
            val minute = match.groupValues[2].toIntOrNull() ?: 0
            val ampm = match.groupValues[3].lowercase()

            if (ampm == "pm" && hour < 12) hour += 12
            if (ampm == "am" && hour == 12) hour = 0

            return try {
                val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, hour)
                    putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    putExtra(AlarmClock.EXTRA_MESSAGE, "Jarvis Alarm")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                val displayTime = String.format(Locale.getDefault(), "%02d:%02d", hour, minute)
                FastCommandResult(true, true, msg(isKo, "Alarm set for $displayTime.", "알람을 ${displayTime}에 맞춰 달라고 했어요."))
            } catch (e: Exception) {
                FastCommandResult(true, false, msg(isKo, "Could not set alarm.", "알람을 맞춰지 못했어요."))
            }
        }

        // Timers: "set timer for 10 minutes", "timer lagao 5 minute"
        val timerRegex = Regex("""(?:set\s+(?:a\s+)?timer\s+for|timer\s+lagao)\s+(\d+)\s*(?:minute|minutes|min)""")
        timerRegex.find(lower)?.let { match ->
            val minutes = match.groupValues[1].toIntOrNull() ?: return@let
            return try {
                val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                    putExtra(AlarmClock.EXTRA_LENGTH, minutes * 60)
                    putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    putExtra(AlarmClock.EXTRA_MESSAGE, "Jarvis Timer")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                FastCommandResult(true, true, msg(isKo, "Timer set for $minutes minutes.", "${minutes}분 타이머를 시작해 달라고 했어요."))
            } catch (e: Exception) {
                FastCommandResult(true, false, msg(isKo, "Could not set timer.", "타이머를 시작하지 못했어요."))
            }
        }

        return null
    }

    // ---- 9. Phone Calls ----
    private fun handlePhoneCalls(context: Context, lower: String): FastCommandResult? {
        val isKo = ko(lower)
        // Korean: "홍길동한테 전화 걸어", "홍길동에게 전화해", "홍길동 번호로 전화해줘", "전화 홍길동", "010-1234-5678로 전화해줘"
        val koTail = "(?:\\s*(?:걸어|해|하|연결해|연결|시켜|켜|걸)\\s*(?:줘|주세요|요|라|봐)?|\\s*(?:줘|주세요|요|라|봐))?"
        val koDigits = Regex("""^(?:전화|통화)?\s*(\+?\d[\d\s-]{5,})\s*(?:번|번호)?\s*(?:으로|로|에|한테|에게)?\s*(?:전화|통화)\s*$koTail$""")
        val koCallA = Regex("""^(.+?)\s*(?:의\s*)?(?:전화번호|번호|폰번호|연락처)?\s*(?:한테|에게|께|으로|로|에)\s*(?:전화|통화)\s*(?:좀\s*)?$koTail$""")
        val koCallB = Regex("""^(.+?)\s+(?:전화|통화)\s*(?:좀\s*)?$koTail$""")
        val koCallC = Regex("""^(?:전화|통화)\s*(?:걸어줘|걸어주세요|걸어\s*줘|걸어|해줘|해주세요|해\s*줘|해)?\s*(?:좀\s*)?(.+?)\s*(?:한테|에게|께|로|으로|에)?\s*$koTail$""")
        val digitsMatch = koDigits.matchEntire(lower)
        if (digitsMatch != null) {
            val target = digitsMatch.groupValues[1]
            val number = target.filter { it.isDigit() || it == '+' }
            if (number.count { it.isDigit() } >= 6) {
                val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                return FastCommandResult(true, true, msg(isKo, "Opening the dialer for $number.", "$number 번호로 다이얼러를 열었어요. 통화 버튼을 누르면 걸려요."))
            }
        }
        val koName = (koCallA.matchEntire(lower) ?: koCallB.matchEntire(lower) ?: koCallC.matchEntire(lower))?.groupValues?.get(1)?.trim()
        if (koName != null) {
            val blocked = setOf("번호", "전화번호", "연락처", "알려줘", "알려주세요", "찾아줘", "검색", "설정", "켜줘", "꺼줘", "목록", "메시지", "문자", "앱", "어플", "열어", "열어줘", "열어주세요", "실행해", "실행해줘", "틀어", "틀어줘", "보여줘", "보여주세요", "줘")
            val kw = koName.split(' ')
            if (koName.isNotEmpty() && kw.size <= 3 && kw.none { it in blocked || it in setOf("번호", "전화", "통화", "해", "해줘", "걸어", "걸어줘") } && kw.none { w -> w.any(Char::isDigit) }) {
                if (context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                    context.startActivity(PermissionActivity.intent(context))
                    return FastCommandResult(true, false, "연락처 권한을 먼저 허용해 주세요. 권한 화면을 열었어요.")
                }
                val number = lookupContactNumber(context, koName)
                return if (number != null) {
                    val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number.filter { it.isDigit() || it == '+' })).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                    context.startActivity(intent)
                    FastCommandResult(true, true, "$koName 님 번호로 다이얼러를 열었어요. 통화 버튼을 누르면 걸려요.")
                } else {
                    FastCommandResult(true, false, "연락처에서 $koName 님을 찾지 못했어요.")
                }
            }
        }

        val callRegex = Regex("""^(?:call|dial|(?:phone\\s+karo))\\s+(.+)$""")
        val match = callRegex.find(lower) ?: return null
        val target = match.groupValues[1].replace(Regex("""\\b(ko|please)\\b"""), "").trim()
        if (target.isEmpty()) return null

        // Check if digits
        val isDigits = target.all { it.isDigit() || it == '+' || it == ' ' || it == '-' }
        return if (isDigits) {
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${target.filter { it.isDigit() || it == '+' }}")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            FastCommandResult(true, true, msg(isKo, "Dialing $target.", "$target 번호로 다이얼러를 열었어요."))
        } else {
            // Attempt to look up contact by name
            val number = lookupContactNumber(context, target)
            if (number != null) {
                val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                FastCommandResult(true, true, msg(isKo, "Calling $target.", "$target 님 번호로 다이얼러를 열었어요. 통화 버튼을 누르면 걸려요."))
            } else {
                val intent = Intent(Intent.ACTION_DIAL).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                context.startActivity(intent)
                FastCommandResult(true, true, msg(isKo, "Opening phone dialer for $target.", "$target 님 번호를 찾지 못해 다이얼러를 열었어요."))
            }
        }
    }

    /** Korean/English contact lookup: "연락처에서 ○○ 찾아줘", "○○ 번호 알려줘", "○○ 전화번호 찾아줘", "연락처 검색". */
    private fun handleContactLookup(context: Context, lower: String): FastCommandResult? {
        val list = Regex("""^(?:연락처|주소록)(?:\s*(?:목록|앱|화면))?(?:\s*(?:에서|에|으로|로))?\s*(?:검색|검색해|검색해줘|검색해주세요|찾아|찾아줘|찾아주세요|열어|열어줘|열어주세요|보여줘|보여주세요|보기|조회|조회해|조회해줘)?$""").matches(lower)
        val from = Regex("""^(?:연락처|주소록)(?:에서|에|으로|로)\s+(.+?)\s*(?:의\s*)?(?:(?:전화번호|폰번호|번호)\s*)?(?:을|를|이|가|은|는)?\s*(?:찾아|찾아줘|찾아주세요|찾아봐|검색해|검색해줘|검색해주세요|검색|조회해|조회해줘|조회|알려줘|알려주세요|보여줘|보여주세요|불러줘|불러주세요|있어|있어요|있나요)$""").matchEntire(lower)?.groupValues?.get(1)
        val about = Regex("""^(.+?)\s*(?:의\s*)?(?:전화번호|폰번호|핸드폰\s*번호|휴대폰\s*번호|전번|연락처|번호)\s*(?:을|를|이|가|은|는)?\s*(?:찾아|찾아줘|찾아주세요|찾아봐|검색해|검색해줘|검색해주세요|검색|조회해|조회해줘|조회|알려줘|알려주세요|보여줘|보여주세요|불러줘|불러주세요|있어|있어요|있나요|뭐야|뭐지|뭐예요|줘|요)?$""").matchEntire(lower)?.groupValues?.get(1)
        if (!list && from == null && about == null) return null
        if (list) {
            if (context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                context.startActivity(PermissionActivity.intent(context))
                return FastCommandResult(true, false, "연락처 권한을 먼저 허용해 주세요. 권한 화면을 열었어요.")
            }
            val contacts = ContactResolver(context).contacts()
            val names = contacts.take(5).joinToString(", ") { it.name }
            val summary = if (contacts.isEmpty()) "저장된 연락처가 없어요." else "연락처가 ${contacts.size}개 있어요. 예: $names"
            return FastCommandResult(true, true, summary)
        }
        val raw = (from ?: about).orEmpty().trim().trimEnd('의').trim()
        val tokens = raw.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val blocked = setOf("비밀", "비밀번호", "비번", "인증", "인증번호", "와이파이", "wifi", "카드", "계좌", "송금", "택배", "운송장", "사업자", "주민", "차량")
        if (tokens.isEmpty() || tokens.size > 5 || tokens.any { it in blocked } || tokens.any { w -> w.any(Char::isDigit) }) return null
        if (context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            context.startActivity(PermissionActivity.intent(context))
            return FastCommandResult(true, false, "연락처 권한을 먼저 허용해 주세요. 권한 화면을 열었어요.")
        }
        val match = ContactMatcher.find(raw, ContactResolver(context).contacts())
        if (match.matches.isEmpty()) return FastCommandResult(true, false, "연락처에서 $raw 님을 찾지 못했어요.")
        if (match.ambiguous) {
            val candidates = match.matches.take(5).joinToString(", ") { c ->
                val n = ContactMatcher.bestNumber(c)?.number
                if (n != null) "${c.name} $n" else c.name
            }
            return FastCommandResult(true, true, "$raw 님과 비슷한 연락처가 ${match.matches.size}개 있어요: $candidates. 이름을 더 자세히 말씀해 주세요.")
        }
        val contact = match.matches.single()
        val number = ContactMatcher.bestNumber(contact) ?: return FastCommandResult(true, false, "${contact.name} 님은 저장된 전화번호가 없어요.")
        return FastCommandResult(true, true, "${contact.name} 님 전화번호는 ${number.number} 예요.")
    }

    private fun lookupContactNumber(context: Context, name: String): String? {
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(name))
            val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER)
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
    }

    // ---- 10. Web Search ----
    private fun handleWebSearch(context: Context, lower: String): FastCommandResult? {
        val isKo = ko(lower)
        // Korean: "고양이 검색해줘", "유튜브 고양이 재생", "구글에서 고양이 찾아줘"
        val koSearch = Regex("""^(?:(유튜브|youtube|구글|google|네이버|naver)\s*)?(.+?)\s*(?:을|를|이|가)?\s*(?:검색\s*해|검색\s*해줘|검색\s*해주세요|검색|찾아|찾아줘|찾아봐|찾아주세요|찾아\s*줘)$""").matchEntire(lower)
        if (koSearch != null) {
            val site = koSearch.groupValues[1]
            val query = koSearch.groupValues[2].trim().trimEnd('을', '를').trim()
            if (query.isNotEmpty()) {
                return try {
                    val intent = when {
                        site == "유튜브" || site == "youtube" -> Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query)))
                        site == "네이버" || site == "naver" -> Intent(Intent.ACTION_VIEW, Uri.parse("https://search.naver.com/search.naver?query=" + Uri.encode(query)))
                        else -> Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query)
                    }.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                    context.startActivity(intent)
                    FastCommandResult(true, true, "$query 검색할게요.")
                } catch (e: Exception) {
                    FastCommandResult(true, false, "검색을 시작하지 못했어요.")
                }
            }
        }

        val searchRegex = Regex("""^(?:search(?:\s+for)?|search\s+google\s+for|google\s+par\s+search\s+karo|dhoondo)\s+(.+)$""")
        val match = searchRegex.find(lower) ?: return null
        val query = match.groupValues[1].replace(Regex("""\b(on\s+google|ko)\b"""), "").trim()
        if (query.isEmpty()) return null

        return try {
            val intent = Intent(Intent.ACTION_WEB_SEARCH).apply {
                putExtra(SearchManager.QUERY, query)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            FastCommandResult(true, true, msg(isKo, "Searching Google for $query.", "$query 검색할게요."))
        } catch (e: Exception) {
            FastCommandResult(true, false, msg(isKo, "Could not open web search.", "검색을 시작하지 못했어요."))
        }
    }

    // ---- 11. Fast App Launching ----
    private fun handleAppLaunch(context: Context, lower: String, memory: MemoryManager): FastCommandResult? {
        val trimmed = lower.replace(Regex("""^(?:can\s+you\s+|could\s+you\s+|please\s+|just\s+)+"""), "").trim()
        val isKo = ko(trimmed)

        // App launch pattern detection (English, Hindi, Hinglish, Korean)
        val patterns = listOf(
            Regex("""^(?:open|launch|start|switch\s+to)\s+(?:the\s+)?(.+?)(?:\s+app)?$"""),
            Regex("""^(.+?)\s+(?:kholo|khol\s+do|open\s+karo|chalao|chala\s+do|start\s+karo)$"""),
            Regex("""^(?:open|launch)\s+(.+)$"""),
            Regex("""^(.+?)\s*(?:앱|어플|애플리케이션)?\s*(?:을|를|은|는)?\s*(?:열어|열어줘|열어주세요|열어라|열어봐|열어\s*줘|실행해|실행해줘|실행해주세요|실행시켜|실행시켜줘|틀어|틀어줘|틀어주세요|틀어\s*줘|켜|켜줘|켜주세요|켜라|시작해|시작해줘|보여줘|보여주세요|띄워|띄워줘|띄워주세요)$""")
        )

        var appQuery: String? = null
        for (pattern in patterns) {
            val m = pattern.find(trimmed)
            if (m != null) {
                appQuery = m.groupValues[1].trim()
                break
            }
        }

        // If no explicit prefix/suffix, also check if the whole input is a known app or alias (e.g. "YouTube", "WhatsApp", "YT")
        if (appQuery.isNullOrBlank()) {
            if (trimmed.split(Regex("\\s+")).size <= 2 && trimmed.isNotEmpty()) {
                appQuery = trimmed
            } else {
                return null
            }
        }

        val normalized = normalizeAppName(appQuery)
        val resolvedName = memory.resolveAppAlias(normalized)
        val q = resolvedName.lowercase(Locale.ROOT)

        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher, PackageManager.MATCH_ALL)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
            .distinctBy { it.second }

        val match = apps.firstOrNull { it.first.lowercase(Locale.ROOT) == q || it.second.lowercase(Locale.ROOT) == q }
            ?: apps.firstOrNull { it.first.lowercase(Locale.ROOT).startsWith(q) }
            ?: apps.firstOrNull { it.first.lowercase(Locale.ROOT).contains(q) || q.contains(it.first.lowercase(Locale.ROOT)) }

        if (match != null) {
            val intent = pm.getLaunchIntentForPackage(match.second)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                context.startActivity(intent)
                return FastCommandResult(true, true, msg(isKo, "Opening ${match.first}.", "${match.first} 열게요."))
            }
        }

        // Known well-known package fallback in case app label is localized in device language (e.g. Hindi)
        val wellKnownPackage = when (q) {
            "youtube" -> "com.google.android.youtube"
            "whatsapp" -> "com.whatsapp"
            "instagram" -> "com.instagram.android"
            "chrome" -> "com.android.chrome"
            "gmail" -> "com.google.android.gm"
            "maps", "google maps" -> "com.google.android.apps.maps"
            "play store" -> "com.android.vending"
            "spotify" -> "com.spotify.music"
            "telegram" -> "org.telegram.messenger"
            "kakaotalk" -> "com.kakao.talk"
            "naver" -> "com.nhn.android.search"
            "kakaomap" -> "net.daum.android.map"
            "coupang" -> "com.coupang.mobile"
            "toss" -> "viva.republica.toss"
            "camera" -> "com.sec.android.app.camera"
            "settings" -> "com.android.settings"
            else -> null
        }

        if (wellKnownPackage != null) {
            val intent = pm.getLaunchIntentForPackage(wellKnownPackage)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                context.startActivity(intent)
                val label = q.replaceFirstChar { it.uppercase() }
                return FastCommandResult(true, true, msg(isKo, "Opening $label.", "$label 열게요."))
            }

            // The command was understood, but the target app is unavailable.
            val label = q.replaceFirstChar { it.uppercase() }
            return FastCommandResult(true, false, msg(isKo, "$label is not installed or cannot be launched.", "$label 앱이 설치되어 있지 않거나 열 수 없어요."))
        }

        return null
    }

    private fun normalizeAppName(name: String): String {
        val clean = name.lowercase().trim()
        return when (clean) {
            "yt", "you tube", "utube" -> "youtube"
            "insta", "insta gram" -> "instagram"
            "wp", "whats app", "what's app", "watssap", "watsap" -> "whatsapp"
            "fb" -> "facebook"
            "g mail" -> "gmail"
            "photo", "photos" -> "gallery"
            "message", "messages", "sms" -> "messages"
            "calc" -> "calculator"
            // Korean app names
            "유튜브" -> "youtube"
            "유튜브 뮤직", "유튜브뮤직" -> "youtube music"
            "카톡", "카카오톡" -> "kakaotalk"
            "왓츠앱", "와츠앱" -> "whatsapp"
            "인스타", "인스타그램" -> "instagram"
            "페이스북" -> "facebook"
            "크롬" -> "chrome"
            "지메일", "메일" -> "gmail"
            "구글" -> "google"
            "네이버" -> "naver"
            "카카오맵", "카카오지도" -> "kakaomap"
            "토스" -> "toss"
            "쿠팡" -> "coupang"
            "배달의민족", "배민" -> "baemin"
            "피클" -> "pickle"
            "밴드" -> "band"
            "카메라" -> "camera"
            "설정", "세팅" -> "settings"
            "전화", "다이얼러", "전화앱" -> "phone"
            "연락처", "주소록" -> "contacts"
            "문자", "메시지" -> "messages"
            "갤러리", "사진첩", "앨범" -> "gallery"
            "계산기" -> "calculator"
            "시계", "알람시계", "알람 시계" -> "clock"
            "달력", "캘린더" -> "calendar"
            "넷플릭스" -> "netflix"
            "스포티파이" -> "spotify"
            "텔레그램" -> "telegram"
            "지도", "구글 지도", "구글지도" -> "maps"
            "플레이스토어", "플레이 스토어" -> "play store"
            "파일", "파일 관리자" -> "files"
            "드라이브" -> "drive"
            else -> clean
        }
    }
}
