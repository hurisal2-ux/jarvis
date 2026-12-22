package com.jarvis.assistant.router

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.MediaStore
import android.util.Log
import android.view.KeyEvent
import com.jarvis.assistant.R
import com.jarvis.assistant.Settings
import com.jarvis.assistant.accessibility.JarvisAccessibilityService
import com.jarvis.assistant.agent.SensitiveActions
import com.jarvis.assistant.ai.AiMode
import com.jarvis.assistant.apps.AppAction
import com.jarvis.assistant.apps.ScreenItem
import com.jarvis.assistant.apps.YouTubeAction
import com.jarvis.assistant.contacts.ContactEntry
import com.jarvis.assistant.contacts.ContactMatcher
import com.jarvis.assistant.contacts.ContactResolver
import com.jarvis.assistant.contacts.PermissionActivity
import com.jarvis.assistant.contacts.PhoneNumber
import com.jarvis.assistant.memory.MemoryStore
import com.jarvis.assistant.memory.SensitiveFilter
import com.jarvis.assistant.runtime.EmbeddedRuntime
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import android.provider.Settings as AndroidSettings

/**
 * Runs [FastCommand]s with direct Android APIs: intents, AudioManager, the camera flash, media keys and the
 * accessibility service. No language model is involved. Each action reports what actually happened, and checks the
 * result where Android lets it (app in front, volume level, torch state, music playing) before saying it worked.
 *
 * Call [execute] from a worker thread: some actions wait briefly to verify the outcome.
 */
class FastActionExecutor(
    context: Context,
    private val settings: Settings,
    private val memory: () -> MemoryStore?,
) {
    /**
     * [handled] false means "not something I can do directly": the caller should hand the request to the model.
     * [app] and [how] tell which app was opened and how it was matched.
     */
    data class Result(
        val handled: Boolean,
        val success: Boolean,
        val message: String,
        val app: AppEntry? = null,
        val how: String = "",
        /** True when the action cannot be taken back (a call was placed). */
        val irreversible: Boolean = false,
    )

    private val app = context.applicationContext
    private val a11y get() = JarvisAccessibilityService.instance
    /** Korean mode: replies are spoken by a Korean voice, so they are written in Korean. */
    private val ko get() = settings.speechLanguage == "ko"
    private fun t(en: String, koText: String) = if (ko) koText else en

    @Volatile private var appCache: Pair<Long, List<AppEntry>>? = null

    @Volatile private var torchOn = false
    @Volatile private var torchWatching = false
    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            torchOn = enabled
        }
    }

    private val resolver by lazy { ContactResolver(app) }

    /**
     * [asker] speaks a question and returns what the user answers (null if nothing). It is used for "which one?" and
     * "call her?" questions. Without it, actions that need an answer do nothing risky.
     */
    fun execute(cmd: FastCommand, asker: ((String) -> String?)? = null): Result = execute(cmd, {}, { true }, asker)

    fun execute(cmd: FastCommand, recordStep: (String) -> Unit, canAct: () -> Boolean = { true }, asker: ((String) -> String?)?): Result = try {
        if (!canAct()) Result(true, false, "Task stopped.") else run(cmd, recordStep, canAct, asker)
    } catch (e: SecurityException) {
        Log.w(TAG, "${cmd.javaClass.simpleName} not permitted", e)
        Result(true, false, "Android didn't allow that.")
    } catch (e: Exception) {
        Log.w(TAG, "${cmd.javaClass.simpleName} failed", e)
        Result(true, false, "Sorry, that didn't work.")
    }

    private fun run(cmd: FastCommand, recordStep: (String) -> Unit, canAct: () -> Boolean, asker: ((String) -> String?)?): Result = when (cmd) {
        is FastCommand.OpenApp -> openApp(cmd.query, canAct, asker)
        is FastCommand.OpenInstalledApp -> {
            val entry = installedApps().firstOrNull { it.packageName == cmd.packageName }
            if (entry == null) Result(true, false, app.getString(R.string.routine_app_missing))
            else launchApp(entry, "package", canAct, requireForeground = true)
        }
        is FastCommand.Press -> press(cmd.key)
        is FastCommand.Scroll -> withPhoneControl { svc ->
            val msg = svc.scroll(null, cmd.direction)
            val failed = msg.contains("failed")
            val dirKo = when (cmd.direction) {
                "up" -> "위로"
                "down" -> "아래로"
                "left" -> "왼쪽으로"
                else -> "오른쪽으로"
            }
            Result(true, !failed, if (failed) t("I couldn't scroll.", "스크롤하지 못했어요.") else t("Scrolled ${cmd.direction}.", "${dirKo} 스크롤했어요."))
        }
        is FastCommand.Volume -> volume(cmd)
        is FastCommand.Flashlight -> flashlight(cmd)
        is FastCommand.Media -> media(cmd.action)
        is FastCommand.WebSearch -> webSearch(cmd)
        is FastCommand.Guide -> {
            if (cmd.topic == null) Result(true, true, if (ko) "“글자 크기 바꾸는 방법 알려줘”, “다크 모드 켜는 방법”, “카톡 알림 설정 방법”처럼 말해 보세요." else app.getString(R.string.guide_topics))
            else withPhoneControl { svc ->
                val target = if (cmd.topic != GuideTopic.NOTIFICATIONS) null else {
                    val apps = installedApps()
                    if (cmd.appName == "this app") {
                        val foreground = svc.rootInActiveWindow?.packageName?.toString()
                        val home = app.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                            PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
                        apps.singleOrNull { it.packageName == foreground && it.packageName != home }
                    }
                    else apps.singleOrNull { cmd.appName?.let { a -> Lexicon.normalize(it.label) == Lexicon.normalize(a) } == true }
                }
                if (cmd.topic == GuideTopic.NOTIFICATIONS && target == null) Result(true, false,
                    if (ko) "어느 앱인지 말해 주세요. 예: “카카오톡 알림 설정 방법 알려줘”." else app.getString(R.string.guide_name_app))
                else {
                    val outcome = com.jarvis.assistant.accessibility.SettingsGuide(svc).run(cmd.topic, target?.packageName, canAct)
                    Result(true, outcome == R.string.guide_changed, guideText(outcome))
                }
            }
        }
        is FastCommand.OpenSettings -> openSettings(cmd)
        FastCommand.OpenCamera -> {
            val ok = startIntent(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            Result(true, ok, if (ok) t("Opening the camera.", "카메라를 열게요.") else t("I couldn't open the camera.", "카메라를 열지 못했어요."))
        }
        is FastCommand.SetAlarm -> setAlarm(cmd)
        is FastCommand.SetTimer -> setTimer(cmd)
        is FastCommand.Dial -> {
            val ok = startIntent(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(cmd.number))))
            Result(true, ok, if (ok) t("The dialer is open with that number. Tap call to place it.", "그 번호로 다이얼러를 열었어요. 통화 버튼을 누르면 걸려요.")
                else t("I couldn't open the dialer.", "다이얼러를 열지 못했어요."))
        }
        is FastCommand.CallContact -> callContact(cmd.name, canAct, asker)
        is FastCommand.FindContact -> findContact(cmd.name, canAct)
        is FastCommand.PlayYouTube -> if (settings.aiMode == AiMode.OFFLINE) Result(true, false, "YouTube search requires an online mode.") else playYouTube(cmd.query, recordStep, canAct)
        is FastCommand.TapText -> withPhoneControl { svc ->
            val msg = svc.tapByText(cmd.text, canAct)
            Result(true, msg.startsWith("Tapped"), msg, irreversible = msg == "Tapped by you.")
        }
        is FastCommand.TypeText -> withPhoneControl { svc ->
            val msg = try { svc.typeText(null, cmd.text, false) } catch (e: IllegalStateException) { e.message ?: "No text field is focused." }
            Result(true, msg.startsWith("Typed"), if (msg.startsWith("Typed")) t("Typed it.", "입력했어요.") else msg)
        }
        FastCommand.Screenshot -> withPhoneControl { svc ->
            val msg = svc.pressKey("screenshot")
            Result(true, msg.startsWith("Pressed"), if (msg.startsWith("Pressed")) t("Taking a screenshot.", "스크린샷을 찍을게요.") else t("I couldn't take a screenshot.", "스크린샷을 찍지 못했어요."))
        }
        FastCommand.LockScreen -> withPhoneControl { svc ->
            val msg = svc.pressKey("lock")
            Result(true, msg.startsWith("Pressed"), if (msg.startsWith("Pressed")) t("Locking the screen.", "화면을 잠글게요.") else t("I couldn't lock the screen.", "화면을 잠그지 못했어요."))
        }
        is FastCommand.Ask -> ask(cmd.kind)
        is FastCommand.SetMode -> setMode(cmd.mode)
        is FastCommand.SetLanguage -> setLanguage(cmd.lang)
        is FastCommand.RuntimeControl -> runtimeControl(cmd.action)
    }

    // ---- Apps ----

    /** Launchable apps, cached for a short time so repeated commands are instant. */
    fun installedApps(): List<AppEntry> {
        val now = SystemClock.elapsedRealtime()
        appCache?.let { if (now - it.first < APP_CACHE_MS) return it.second }
        val pm = app.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val list = pm.queryIntentActivities(launcher, PackageManager.MATCH_ALL)
            .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.activityInfo.name) }
            .distinctBy { it.packageName }
        appCache = now to list
        return list
    }

    private fun openApp(query: String, canAct: () -> Boolean, asker: ((String) -> String?)?): Result {
        val m = AppMatcher.match(query, installedApps()) { phrase -> runCatching { memory()?.appAlias(phrase) }.getOrNull() }
        val entry = m.app
        if (entry == null) {
            if (m.ambiguous.isNotEmpty()) {
                val names = m.ambiguous.joinToString(if (ko) ", " else " or ") { it.label }
                return Result(true, false, t("Which one: $names? Please say the full name.", "어느 건가요? $names 중에 말씀해 주세요."))
            }
            m.notInstalled?.let {
                return Result(true, false, t("${it.replaceFirstChar { c -> c.uppercase() }} isn't installed on this phone.",
                    "${it} 앱이 설치되어 있지 않아요."))
            }
            return Result(false, false, "")
        }
        // A match that only "sounds like" the name is confirmed first. A yes teaches Jarvis the name for next time.
        if (m.how == "sound" && asker != null) {
            val answer = asker(t("Did you mean ${entry.label}?", "${entry.label} 말하는 건가요?"))
            if (!SensitiveActions.isYes(answer)) return Result(true, true, t("Okay, I won't open it.", "알겠어요. 열지 않을게요."))
            if (!canAct()) return Result(true, false, t("Task stopped.", "작업을 멈췄어요."))
            learnAlias(query, entry)
        }
        return launchApp(entry, m.how, canAct)
    }

    private fun launchApp(entry: AppEntry, how: String, canAct: () -> Boolean, requireForeground: Boolean = false): Result {
        val svc = a11y
        if (!canAct()) return Result(true, false, t("Task stopped.", "작업을 멈췄어요."))
        val started = if (svc != null) svc.openPackage(entry.packageName, entry.activity) else startLaunchIntent(entry.packageName)
        if (!started) return Result(true, false, t("I couldn't open ${entry.label}.", "${entry.label} 앱을 열지 못했어요."), entry, how)
        if (svc == null) {
            return Result(true, false, t("I tried to open ${entry.label}. Turn on phone control in Jarvis so I can open apps reliably.",
                "${entry.label} 앱을 열려고 했어요. 안정적으로 열려면 Jarvis의 폰 제어를 켜 주세요."), entry, how)
        }
        val shown = svc.waitForForeground(entry.packageName, FOREGROUND_WAIT_MS)
        val msg = if (shown) t("Opened ${entry.label}.", "${entry.label} 열었어요.")
            else t("I asked Android to open ${entry.label}, but I couldn't confirm it came to the front.",
                "${entry.label} 앱을 열어 달라고 했는데 화면에 떴는지 확인하지 못했어요.")
        return Result(true, shown || !requireForeground, msg, entry, how)
    }

    private fun startLaunchIntent(pkg: String): Boolean {
        val intent = app.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return startIntent(intent)
    }

    // ---- Navigation and screen ----

    private fun press(key: String): Result = withPhoneControl { svc ->
        val msg = svc.pressKey(key)
        val ok = msg.startsWith("Pressed")
        val say = when (key) {
            "back" -> t("Going back.", "뒤로 갈게요.")
            "home" -> t("Home.", "홈으로 갈게요.")
            "recents" -> t("Recent apps.", "최근 앱을 열게요.")
            "notifications" -> t("Notifications.", "알림창을 열게요.")
            "quick_settings" -> t("Quick settings.", "빠른 설정을 열게요.")
            else -> t("Done.", "했어요.")
        }
        Result(true, ok, if (ok) say else t("I couldn't do that.", "그건 못 했어요."))
    }

    private inline fun withPhoneControl(block: (JarvisAccessibilityService) -> Result): Result {
        val svc = a11y ?: return Result(true, false, t("Please turn on phone control in the Jarvis app first.", "먼저 Jarvis 앱에서 폰 제어를 켜 주세요."))
        return block(svc)
    }

    /** Korean replies for the settings guides, keeping the English resources for other languages. */
    private fun guideText(id: Int): String {
        if (!ko) return app.getString(id)
        return when (id) {
            R.string.guide_topics -> "“글자 크기 바꾸는 방법 알려줘”, “다크 모드 켜는 방법”, “카톡 알림 설정 방법”처럼 말해 보세요."
            R.string.guide_name_app -> "어느 앱인지 말해 주세요. 예: “카카오톡 알림 설정 방법 알려줘”."
            R.string.guide_dark -> "강조된 다크 테마 항목을 눌러 설정을 바꿔 주세요."
            R.string.guide_dark_find -> "디스플레이에서 다크 테마 또는 다크 모드를 찾아 스크롤해 보세요."
            R.string.guide_font_page -> "강조된 항목을 눌러 글자 크기 설정을 열어 주세요."
            R.string.guide_font_find -> "글자 크기 또는 디스플레이 크기와 텍스트를 찾아보세요. 필요하면 스크롤하세요."
            R.string.guide_font_slider -> "강조된 글자 크기 슬라이더를 읽기 편한 크기까지 움직여 주세요."
            R.string.guide_notifications -> "강조된 스위치를 눌러 이 앱의 알림을 허용하거나 차단해 주세요."
            R.string.guide_notifications_find -> "이 앱 알림의 맨 위 스위치를 찾아보세요."
            R.string.guide_changed -> "설정을 바꿨어요. 이 화면에서 다시 조절할 수 있어요."
            R.string.guide_unavailable -> "이 휴대폰에서는 그 설정 화면을 열지 못했어요."
            R.string.guide_ended -> "가이드를 마쳤어요."
            else -> app.getString(id)
        }
    }

    // ---- Sound, flashlight, media ----

    private fun volume(cmd: FastCommand.Volume): Result {
        val am = app.getSystemService(AudioManager::class.java)
        val stream = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)
        when (cmd.change) {
            VolumeChange.UP -> am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            VolumeChange.DOWN -> am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            VolumeChange.MUTE -> am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            VolumeChange.UNMUTE -> am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
            VolumeChange.SET -> {
                val level = ((cmd.percent ?: 50) * max / 100f).roundToInt().coerceIn(0, max)
                am.setStreamVolume(stream, level, AudioManager.FLAG_SHOW_UI)
                if (am.getStreamVolume(stream) != level) return Result(true, false, app.getString(R.string.routine_volume_failed))
            }
        }
        val percent = (am.getStreamVolume(stream) * 100f / max).roundToInt()
        return Result(true, true, if (am.isStreamMute(stream)) t("Muted.", "음소거했어요.") else t("Volume is $percent percent.", "볼륨은 $percent%예요."))
    }

    private fun flashlight(cmd: FastCommand.Flashlight): Result {
        val cm = app.getSystemService(CameraManager::class.java)
        val cameraId = cm.cameraIdList.firstOrNull { id ->
            val c = cm.getCameraCharacteristics(id)
            c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: return Result(true, false, t("This phone has no flashlight I can use.", "이 폰에는 쓸 수 있는 손전등이 없어요."))
        if (!torchWatching) {
            cm.registerTorchCallback(torchCallback, Handler(Looper.getMainLooper()))
            torchWatching = true
            Thread.sleep(200) // the callback reports the current state shortly after registering
        }
        val want = cmd.on ?: !torchOn
        cm.setTorchMode(cameraId, want)
        waitUntil(800) { torchOn == want }
        return if (torchOn == want) Result(true, true, if (want) t("Flashlight on.", "손전등 켰어요.") else t("Flashlight off.", "손전등 껐어요."))
        else Result(true, false, if (want) t("I couldn't turn the flashlight on.", "손전등을 켜지 못했어요.") else t("I couldn't turn the flashlight off.", "손전등을 끄지 못했어요."))
    }

    private fun media(action: MediaAction): Result {
        val am = app.getSystemService(AudioManager::class.java)
        val playing = am.isMusicActive
        if (!playing && action != MediaAction.PLAY) {
            return Result(true, action == MediaAction.PAUSE, t("Nothing is playing right now.", "지금 재생 중인 게 없어요."))
        }
        val code = when (action) {
            MediaAction.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
            MediaAction.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            MediaAction.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaAction.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        }
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return when (action) {
            MediaAction.PAUSE ->
                if (waitUntil(900) { !am.isMusicActive }) Result(true, true, t("Paused.", "일시정지했어요."))
                else Result(true, false, t("I sent pause, but music is still playing.", "일시정지를 보냈는데 아직 음악이 재생 중이에요."))
            MediaAction.PLAY ->
                if (playing || waitUntil(1500) { am.isMusicActive }) Result(true, true, t("Playing.", "재생할게요."))
                else Result(true, false, t("I sent play, but nothing started. Open your music app first.", "재생을 보냈는데 시작되지 않았어요. 음악 앱을 먼저 열어 주세요."))
            MediaAction.NEXT -> Result(true, true, t("Next track.", "다음 곡으로 넘길게요."))
            MediaAction.PREVIOUS -> Result(true, true, t("Previous track.", "이전 곡으로 돌아갈게요."))
        }
    }

    private fun waitUntil(ms: Long, condition: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + ms
        while (true) {
            if (condition()) return true
            if (SystemClock.elapsedRealtime() >= end) return false
            Thread.sleep(60)
        }
    }

    // ---- Search, settings, clock ----

    private fun webSearch(cmd: FastCommand.WebSearch): Result {
        if (settings.aiMode == AiMode.OFFLINE) return Result(true, false, "Web search requires an online mode.")
        val q = URLEncoder.encode(cmd.query, "UTF-8")
        val youtube = cmd.site == "youtube"
        val naver = cmd.site == "naver"
        val url = when {
            youtube -> "https://www.youtube.com/results?search_query=$q"
            naver -> "https://search.naver.com/search.naver?query=$q"
            else -> "https://www.google.com/search?q=$q"
        }
        val ok = startIntent(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        val where = if (youtube) "YouTube" else if (naver) "Naver" else "Google"
        return Result(true, ok, if (ok) t("Searching $where for ${cmd.query}.", "${if (naver) "네이버" else where}에서 ${cmd.query} 검색할게요.") else t("I couldn't start the search.", "검색을 시작하지 못했어요."))
    }

    private fun openSettings(cmd: FastCommand.OpenSettings): Result {
        val action = when (cmd.page) {
            "wifi" -> AndroidSettings.ACTION_WIFI_SETTINGS
            "bluetooth" -> AndroidSettings.ACTION_BLUETOOTH_SETTINGS
            "battery" -> AndroidSettings.ACTION_BATTERY_SAVER_SETTINGS
            "display" -> AndroidSettings.ACTION_DISPLAY_SETTINGS
            "sound" -> AndroidSettings.ACTION_SOUND_SETTINGS
            "location" -> AndroidSettings.ACTION_LOCATION_SOURCE_SETTINGS
            "airplane" -> AndroidSettings.ACTION_AIRPLANE_MODE_SETTINGS
            "hotspot", "data" -> AndroidSettings.ACTION_WIRELESS_SETTINGS
            "apps" -> AndroidSettings.ACTION_APPLICATION_SETTINGS
            "storage" -> AndroidSettings.ACTION_INTERNAL_STORAGE_SETTINGS
            "accessibility" -> AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS
            "developer" -> AndroidSettings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS
            "date" -> AndroidSettings.ACTION_DATE_SETTINGS
            "language" -> AndroidSettings.ACTION_LOCALE_SETTINGS
            "notification" -> "android.settings.ALL_APPS_NOTIFICATION_SETTINGS"
            else -> AndroidSettings.ACTION_SETTINGS
        }
        val ok = startIntent(Intent(action)) || startIntent(Intent(AndroidSettings.ACTION_SETTINGS))
        val name = cmd.page.replaceFirstChar { it.uppercase() }
        val nameKo = when (cmd.page) {
            "wifi" -> "와이파이"
            "bluetooth" -> "블루투스"
            "battery" -> "배터리"
            "display" -> "디스플레이"
            "sound" -> "소리"
            "location" -> "위치"
            "airplane" -> "비행기 모드"
            "hotspot", "data" -> "모바일 데이터"
            "apps" -> "앱"
            "storage" -> "저장공간"
            "accessibility" -> "접근성"
            "developer" -> "개발자 옵션"
            "date" -> "날짜"
            "language" -> "언어"
            "notification" -> "알림"
            else -> "설정"
        }
        return when {
            !ok -> Result(true, false, t("I couldn't open settings.", "설정을 열지 못했어요."))
            cmd.toggleRequested -> Result(true, true, t("Android doesn't let apps switch $name directly, so I opened its settings.",
                "Android는 앱이 ${nameKo}을(를) 직접 켜고 끄게 허용하지 않아서 설정 화면을 열었어요."))
            else -> Result(true, true, t("Opening $name settings.", "${nameKo} 설정을 열게요."))
        }
    }

    private fun setAlarm(cmd: FastCommand.SetAlarm): Result {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, cmd.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, cmd.minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Jarvis")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val ok = startIntent(intent)
        val h12 = if (cmd.hour % 12 == 0) 12 else cmd.hour % 12
        val label = "%d:%02d %s".format(Locale.US, h12, cmd.minute, if (cmd.hour < 12) "AM" else "PM")
        val labelKo = "${if (cmd.hour < 12) "오전" else "오후"} ${h12}시 ${cmd.minute}분"
        return Result(true, ok, if (ok) t("I've asked your clock app to set an alarm for $label.", "시계 앱에 $labelKo 알람을 맞춰 달라고 했어요.")
            else t("I couldn't find a clock app to set the alarm.", "알람을 맞출 시계 앱을 찾지 못했어요."))
    }

    private fun setTimer(cmd: FastCommand.SetTimer): Result {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, cmd.seconds)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Jarvis")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val ok = startIntent(intent)
        val minutes = cmd.seconds / 60
        val label = when {
            cmd.seconds % 3600 == 0 -> "${cmd.seconds / 3600} hour"
            minutes > 0 && cmd.seconds % 60 == 0 -> "$minutes minute"
            else -> "${cmd.seconds} second"
        }
        val labelKo = when {
            cmd.seconds % 3600 == 0 -> "${cmd.seconds / 3600}시간"
            minutes > 0 && cmd.seconds % 60 == 0 -> "${minutes}분"
            else -> "${cmd.seconds}초"
        }
        return Result(true, ok, if (ok) t("I've asked your clock app to start a $label timer.", "시계 앱에 $labelKo 타이머를 시작해 달라고 했어요.")
            else t("I couldn't find a clock app to start the timer.", "타이머를 시작할 시계 앱을 찾지 못했어요."))
    }

    // ---- Actions inside other apps ----

    /**
     * Searches YouTube in the YouTube app, taps the first real video result and checks whether sound starts. It reports
     * what it could confirm: a result picked, and audio playing. YouTube may show an ad first, ask to sign in, or change
     * its screens; in those cases the answer says so instead of claiming playback.
     */
    private fun playYouTube(rawQuery: String, recordStep: (String) -> Unit, canAct: () -> Boolean): Result {
        val query = YouTubeAction.cleanQuery(rawQuery)
        val svc = a11y ?: return Result(true, false, "Please turn on phone control in the Jarvis app first.")
        val installed = installedApps().any { it.packageName == YouTubeAction.packageName }
        if (!installed) {
            val url = "https://www.youtube.com/results?search_query=" + URLEncoder.encode(query, "UTF-8")
            val ok = startIntent(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            return Result(true, ok, if (ok) "YouTube isn't installed, so I searched for $query in the browser. I can't start playback there." else "I couldn't open YouTube.")
        }
        val search = Intent(Intent.ACTION_SEARCH).setPackage(YouTubeAction.packageName).putExtra(android.app.SearchManager.QUERY, query)
        if (!svc.launch(search)) return Result(true, false, "I couldn't open YouTube's search.")
        recordStep("Requested a search in YouTube.")
        if (!svc.waitForForeground(YouTubeAction.packageName, 6_000)) {
            return Result(true, false, "I asked YouTube to search for $query, but I couldn't confirm that it opened.")
        }
        recordStep("Opened YouTube.")
        val pick = waitForResult(svc, YouTubeAction, 8_000)
            ?: return Result(true, false, "YouTube is showing results for $query, but I couldn't pick a video myself. It's on the screen.")
        recordStep("Found a video in the search results.")
        if (!canAct()) return Result(true, false, "Task stopped.")
        val tapped = svc.tapVideoResult(pick.first, pick.second)
        if (!tapped.startsWith("Tapped")) return Result(true, false, "I found a video but couldn't tap it.")
        val am = app.getSystemService(AudioManager::class.java)
        recordStep("Tapped the video.")
        val title = pick.second
        return if (waitUntil(9_000) { am.isMusicActive }) Result(true, true, "Playing $title.")
        else Result(true, false, "I opened $title, but I can't confirm that it's playing. It may be loading or showing an ad.")
    }

    /** Reads the screen every half second until [action] finds a result to tap. Returns the element id and a title. */
    private fun waitForResult(svc: JarvisAccessibilityService, action: AppAction, timeoutMs: Long): Pair<Int, String>? {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            val shot = svc.readScreen(150)
            if (shot.foregroundPackage == action.packageName) {
                val items = shot.elements.map { (id, node) ->
                    ScreenItem(id, (node.contentDescription ?: node.text)?.toString().orEmpty(), node.isClickable)
                }
                action.pickResult(items)?.let { return it.id to action.titleOf(it) }
            }
            Thread.sleep(500)
        }
        return null
    }

    // ---- Calling & contacts ----

    private fun askForPermissions() {
        startIntent(PermissionActivity.intent(app))
    }

    private fun contactsPermissionMessage() = t(
        "I need permission to read your contacts first. I've opened the permission screen.",
        "연락처 권한을 먼저 허용해 주세요. 권한 화면을 열었어요."
    )

    /** Contact names (with a number when known) for the "which one?" reply. */
    private fun candidates(list: List<ContactEntry>): String = list.take(5).joinToString(if (ko) ", " else " or ") { c ->
        val n = ContactMatcher.bestNumber(c)
        if (n != null) "${c.name} ${n.number}" else c.name
    }

    private fun numberType(type: String): String = when (type) {
        "mobile" -> t("mobile", "휴대폰")
        "home" -> t("home", "집")
        "work" -> t("work", "직장")
        else -> t("other", "기타")
    }

    private fun callContact(name: String, canAct: () -> Boolean, asker: ((String) -> String?)?): Result {
        if (!resolver.hasContactsPermission()) {
            askForPermissions()
            return Result(true, false, contactsPermissionMessage())
        }
        val match = ContactMatcher.find(name, resolver.contacts())
        val contact: ContactEntry = when {
            match.matches.isEmpty() -> return Result(true, false, t("I couldn't find anyone called $name in your contacts.", "연락처에서 $name 님을 찾지 못했어요."))
            match.ambiguous -> {
                val options = candidates(match.matches)
                if (asker == null) return Result(true, true, t("$name matches $options. Please say the full name.",
                    "$name 님과 비슷한 연락처가 ${match.matches.size}개 있어요: $options. 이름을 더 자세히 말씀해 주세요."))
                val answer = asker(t("Which one: $options?", "어느 분인가요? $options"))
                ContactMatcher.pick(answer.orEmpty(), match.matches)
                    ?: return Result(true, false, t("I'm not sure which one you meant, so I haven't opened the dialer.", "어느 분인지 확실하지 않아서 다이얼러를 열지 않았어요."))
            }
            else -> match.matches.single()
        }
        val number = ContactMatcher.bestNumber(contact) ?: return Result(true, false, t("${contact.name} has no phone number saved.", "${contact.name} 님은 저장된 전화번호가 없어요."))
        if (!canAct()) return Result(true, false, t("Task stopped.", "작업을 멈췄어요."))
        // Jarvis never places the call itself: the dialer opens with the number filled in, and the user taps call.
        return dialInstead(contact, number)
    }

    /** "○○ 번호 알려줘", "연락처에서 ○○ 찾아줘": speaks the contact's name and phone number. A blank name opens the Contacts app. */
    private fun findContact(name: String, canAct: () -> Boolean): Result {
        if (name.isBlank()) return openContactsApp(canAct)
        if (!resolver.hasContactsPermission()) {
            askForPermissions()
            return Result(true, false, contactsPermissionMessage())
        }
        val match = ContactMatcher.find(name, resolver.contacts())
        if (match.matches.isEmpty()) return Result(true, false, t("I couldn't find anyone called $name in your contacts.", "연락처에서 $name 님을 찾지 못했어요."))
        if (match.matches.size > 1) {
            val options = candidates(match.matches)
            return Result(true, true, t("$name matches ${match.matches.size} contacts: $options. Please say the full name.",
                "$name 님과 비슷한 연락처가 ${match.matches.size}개 있어요: $options. 이름을 더 자세히 말씀해 주세요."))
        }
        val contact = match.matches.single()
        val number = ContactMatcher.bestNumber(contact)
            ?: return Result(true, false, t("${contact.name} has no phone number saved.", "${contact.name} 님은 저장된 전화번호가 없어요."))
        val msg = if (ko) "${contact.name} 님 ${numberType(number.type)} 번호는 ${number.number} 예요."
            else "${contact.name}'s ${numberType(number.type)} number is ${number.number}."
        return Result(true, true, msg)
    }

    private fun openContactsApp(canAct: () -> Boolean): Result {
        val m = AppMatcher.match("contacts", installedApps())
        val entry = m.app
            ?: return Result(true, false, t("I couldn't find the Contacts app on this phone. Tell me a name and I'll look it up.",
                "이 휴대폰에서 연락처 앱을 찾지 못했어요. 이름을 말해 주시면 연락처에서 찾아볼게요."))
        return launchApp(entry, m.how, canAct)
    }

    private fun uriFor(n: PhoneNumber) = Uri.parse("tel:" + Uri.encode(n.number.filter { it.isDigit() || it == '+' }))

    private fun dialInstead(contact: ContactEntry, number: PhoneNumber): Result {
        val ok = startIntent(Intent(Intent.ACTION_DIAL, uriFor(number)))
        return Result(true, ok,
            if (ok) t("I opened the dialer with ${contact.name}'s number. Tap call to place it.", "${contact.name} 님 번호로 다이얼러를 열었어요. 통화 버튼을 누르면 걸려요.")
            else t("I couldn't open the dialer.", "다이얼러를 열지 못했어요."))
    }

    // ---- Things Jarvis can answer itself ----

    private fun ask(kind: QueryKind): Result = when (kind) {
        QueryKind.TIME -> Result(true, true, if (ko)
            "지금은 ${SimpleDateFormat("a h시 mm분", Locale.KOREAN).format(Date())}이에요."
        else "It's ${SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())}.")
        QueryKind.DATE -> Result(true, true, if (ko)
            "오늘은 ${SimpleDateFormat("yyyy년 M월 d일 EEEE", Locale.KOREAN).format(Date())}이에요."
        else "Today is ${SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date())}.")
        QueryKind.BATTERY -> {
            val bm = app.getSystemService(BatteryManager::class.java)
            val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            Result(true, true, if (ko)
                "배터리는 $level%${if (bm.isCharging) "이고 충전 중이에요" else "예요"}."
            else "Battery is at $level percent${if (bm.isCharging) " and charging" else ""}.")
        }
    }

    private fun setMode(mode: AiMode): Result {
        settings.aiMode = mode
        val msg = when (mode) {
            AiMode.AUTO -> t("Automatic mode. I'll pick the local or cloud model for each request.", "자동 모드로 할게요. 요청마다 알맞은 모델을 골라서 쓸게요.")
            AiMode.ONLINE -> t("Online mode. I'll prefer your cloud models.", "온라인 모드로 할게요. 클라우드 모델을 먼저 쓸게요.")
            AiMode.OFFLINE -> t("Offline mode. Only the local model will answer.", "오프라인 모드로 할게요. 이제 휴대폰 안의 모델만 대답해요.")
        }
        return Result(true, true, msg)
    }

    private fun runtimeControl(action: RuntimeAction): Result {
        val rt = EmbeddedRuntime.get(app)
        if (!rt.isSupported()) return Result(true, false, "This build doesn't include the on-device model runtime.")
        val s = rt.status
        return when (action) {
            RuntimeAction.DOWNLOAD -> when {
                rt.hasModel() -> Result(true, true, "The on-device model is already installed.")
                s.phase == EmbeddedRuntime.Phase.DOWNLOADING -> Result(true, true, "It's already downloading${if (s.percent >= 0) ", ${s.percent} percent done" else ""}.")
                else -> {
                    rt.startDownloadIfNeeded(allowMobileData = true) // the user asked for it explicitly
                    Result(true, true, "Starting the download of the on-device model, about 1 gigabyte. I'll tell you when it's ready.")
                }
            }
            RuntimeAction.STATUS -> Result(true, true, when (s.phase) {
                EmbeddedRuntime.Phase.RUNNING -> "The on-device model is running."
                EmbeddedRuntime.Phase.STARTING -> "The on-device model is starting."
                EmbeddedRuntime.Phase.DOWNLOADING -> "The on-device model is downloading${if (s.percent >= 0) ", ${s.percent} percent" else ""}."
                EmbeddedRuntime.Phase.NO_MODEL -> "The on-device model isn't downloaded yet. Say download the offline model."
                EmbeddedRuntime.Phase.FAILED -> "The on-device model has a problem. ${s.detail}"
                EmbeddedRuntime.Phase.STOPPED -> "The on-device model is installed and will start when needed."
                EmbeddedRuntime.Phase.NO_BINARY -> "This build doesn't include the on-device model runtime."
            })
        }
    }

    private fun setLanguage(lang: String): Result {
        settings.speechLanguage = lang
        return when (lang) {
            "hi" -> Result(true, true, "Okay. I'll listen for Hindi and Hinglish with Google speech recognition, and answer in English.")
            "ko" -> Result(true, true, "알겠어요. 이제 한국어로 듣고 한국어로 대답할게요.")
            else -> Result(true, true, "Okay. English with offline recognition.")
        }
    }

    // ---- Memory ----

    /** Carries out a memory request. Only called for sentences the user spoke. */
    fun handleMemory(intent: MemoryIntent): Result {
        val store = memory() ?: return Result(true, false, t("My memory isn't available right now.", "지금은 기억 기능을 쓸 수 없어요."))
        val refused = t(SensitiveFilter.REFUSAL, "비밀번호나 개인 번호처럼 보여서 저장하지 않을게요.")
        return when (intent) {
            is MemoryIntent.TeachApp -> teach(store, intent)
            is MemoryIntent.TeachPhrase -> {
                if (SensitiveFilter.isSensitive(intent.phrase) || SensitiveFilter.isSensitive(intent.meaning)) Result(true, false, refused)
                else {
                    store.addPhraseCorrection(intent.phrase, intent.meaning)
                    Result(true, true, t("Got it. When I hear \"${intent.phrase}\", I'll understand \"${intent.meaning}\".",
                        "알겠어요. \"${intent.phrase}\"라고 들리면 \"${intent.meaning}\"로 알아들을게요."))
                }
            }
            is MemoryIntent.Remember -> {
                if (SensitiveFilter.isSensitive(intent.text)) return Result(true, false, refused)
                val id = store.addFact(intent.text, intent.style)
                if (id >= 0) Result(true, true, if (intent.style) t("Okay, I'll keep that in mind.", "알겠어요, 기억해 둘게요.") else t("Okay, I'll remember that.", "알겠어요, 기억할게요."))
                else Result(true, false, t("I couldn't save that.", "저장하지 못했어요."))
            }
            is MemoryIntent.Forget -> {
                val n = store.forget(intent.what)
                if (n > 0) Result(true, true, t("Okay, I forgot $n ${if (n == 1) "thing" else "things"}.", "알겠어요, ${n}개 잊었어요."))
                else Result(true, true, t("I don't have anything saved about that.", "그런 걸 기억하고 있는 게 없어요."))
            }
            MemoryIntent.ListAll -> {
                val items = store.all()
                if (items.isEmpty()) Result(true, true, t("I haven't saved anything yet.", "아직 기억하고 있는 게 없어요."))
                else Result(true, true, t("I remember ${items.size} ${if (items.size == 1) "thing" else "things"}. " +
                    "The latest: ${items.take(3).joinToString("; ") { it.title }}. Open Memories in Jarvis to see or change them.",
                    "${items.size}개를 기억하고 있어요. 최근 것: ${items.take(3).joinToString("; ") { it.title }}. Jarvis의 기억 화면에서 보고 바꿀 수 있어요."))
            }
        }
    }

    private fun teach(store: MemoryStore, t: MemoryIntent.TeachApp): Result {
        val apps = installedApps()
        val target = AppMatcher.match(t.target, apps)
        val entry = target.app
        if (entry == null) {
            return if (target.ambiguous.isNotEmpty()) {
                Result(true, false, t("${t.target} matches ${target.ambiguous.joinToString(" and ") { it.label }}. Please say the full app name.",
                    "${t.target}와 비슷한 앱이 ${target.ambiguous.joinToString(", ") { it.label }} 여러 개 있어요. 정확한 앱 이름을 말해 주세요."))
            } else {
                Result(true, false, t("I couldn't find an app called ${t.target}, so I didn't save that.", "${t.target}라는 앱을 찾지 못해서 저장하지 않았어요."))
            }
        }
        val already = AppMatcher.match(t.phrase, apps) { runCatching { store.appAlias(it) }.getOrNull() }.app
        if (already?.packageName == entry.packageName) {
            return Result(true, true, t("I already understand \"${t.phrase}\" as ${entry.label}.", "이미 \"${t.phrase}\"를 ${entry.label}(으)로 알아듣고 있어요."))
        }
        store.addAlias(t.phrase, entry.packageName, entry.label)
        return Result(true, true, t("Got it. When you say \"${t.phrase}\", I'll open ${entry.label}.", "알겠어요. \"${t.phrase}\"라고 하면 ${entry.label} 앱을 열게요."))
    }

    /** Saves "[phrase] -> [entry]" after the user repeated a failed command with the right name. */
    fun learnAlias(phrase: String, entry: AppEntry) {
        runCatching { memory()?.addAlias(phrase, entry.packageName, entry.label) }
    }

    // ---- helpers ----

    private fun startIntent(intent: Intent): Boolean {
        a11y?.let { return it.launch(intent) }
        return try {
            app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    companion object {
        private const val TAG = "FastAction"
        private const val APP_CACHE_MS = 30_000L
        private const val FOREGROUND_WAIT_MS = 3_000L
    }
}
