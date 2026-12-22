package com.jarvis.assistant.routines

import android.content.Context
import com.jarvis.assistant.R
import com.jarvis.assistant.router.FastCommand
import com.jarvis.assistant.router.VolumeChange
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

sealed interface RoutineStep {
    data class Volume(val percent: Int) : RoutineStep { init { require(percent in 0..100) } }
    data class Timer(val minutes: Int) : RoutineStep { init { require(minutes in 1..1440) } }
    data class App(val label: String, val pkg: String) : RoutineStep { init { require(label.isNotBlank() && pkg.isNotBlank()) } }

    fun label(context: Context, ko: Boolean = false): String = when (this) {
        is Volume -> if (ko) "미디어 볼륨을 ${percent}%로 설정" else context.getString(R.string.routine_volume_value, percent)
        is Timer -> if (ko) "${minutes}분 타이머 시작" else context.getString(R.string.routine_timer_value, minutes)
        is App -> if (ko) "${label} 앱 열기" else context.getString(R.string.routine_app_value, label)
    }

    fun command(): FastCommand = when (this) {
        is Volume -> FastCommand.Volume(VolumeChange.SET, percent)
        is Timer -> FastCommand.SetTimer(minutes * 60)
        is App -> FastCommand.OpenInstalledApp(pkg)
    }

    fun json(): JSONObject = when (this) {
        is Volume -> JSONObject().put("volume", percent)
        is Timer -> JSONObject().put("timer", minutes)
        is App -> JSONObject().put("package", pkg).put("label", label)
    }

    companion object {
        fun read(o: JSONObject): RoutineStep = when {
            o.has("volume") -> Volume(o.getInt("volume"))
            o.has("timer") -> Timer(o.getInt("timer"))
            else -> App(o.getString("label"), o.getString("package"))
        }
    }
}

data class Routine(val id: String, val name: String, val steps: List<RoutineStep>) {
    fun json(): JSONObject = JSONObject().put("id", id).put("name", name)
        .put("steps", JSONArray().also { a -> steps.forEach { a.put(it.json()) } })

    companion object {
        const val MAX_STEPS = 5
        const val MAX_NAME = 60
        val study = Routine("study", "Study time", listOf(RoutineStep.Volume(20), RoutineStep.Timer(25)))
        fun create() = Routine(UUID.randomUUID().toString(), "", emptyList())
        fun read(o: JSONObject): Routine {
            val a = o.getJSONArray("steps")
            return Routine(o.getString("id"), o.getString("name"), List(a.length()) { RoutineStep.read(a.getJSONObject(it)) })
        }
        fun key(text: String) = text.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), " ").trim()
    }
}

class RoutineStore(context: Context) {
    private val prefs = context.getSharedPreferences("personal_routines", Context.MODE_PRIVATE)

    fun all(): List<Routine> {
        val saved = prefs.getString("items", null) ?: return listOf(Routine.study)
        val a = JSONArray(saved)
        return List(a.length()) { Routine.read(a.getJSONObject(it)) }
    }

    fun save(routine: Routine): Boolean = synchronized(prefs) {
        val name = Routine.key(routine.name)
        require(name.isNotEmpty() && routine.name.length <= Routine.MAX_NAME && routine.steps.size in 1..Routine.MAX_STEPS)
        val saved = all().toMutableList()
        if (saved.any { it.id != routine.id && Routine.key(it.name) == name }) return false
        val index = saved.indexOfFirst { it.id == routine.id }
        if (index < 0) saved.add(routine) else saved[index] = routine
        write(saved)
        true
    }

    fun delete(id: String) = synchronized(prefs) { write(all().filterNot { it.id == id }) }

    private fun write(items: List<Routine>) {
        val a = JSONArray()
        items.forEach { a.put(it.json()) }
        prefs.edit().putString("items", a.toString()).apply()
    }
}

/** Spoken routine commands: English, Hindi and Korean ("루틴 실행", "루틴 계속", "루틴 취소", "공부 시간 루틴 실행해줘"). */
object RoutineVoice {
    sealed interface Command {
        data class Run(val name: String?) : Command
        data object Resume : Command
        data object Cancel : Command
    }

    private val CANCEL_KO = Regex("""^(?:루틴\s*(?:취소|중지|중단|멈춰|그만|정지)(?:\s*(?:해|해줘|해주세요|요))?|(?:취소|중지|중단)\s*루틴(?:\s*(?:해|해줘|해주세요))?)$""")
    private val RESUME_KO = Regex("""^(?:루틴\s*(?:계속|이어서|재개)(?:\s*(?:해|해줘|해주세요|요))?|(?:계속|이어서)\s*루틴(?:\s*(?:해|해줘|해주세요))?)$""")
    private val RUN_PREFIX_KO = Regex("""^루틴\s*(?:실행|시작)(?:\s*(?:해|해줘|해주세요|요))?(?:\s+(.+))?$""")
    private val RUN_SUFFIX_KO = Regex("""^(.+?)\s*루틴\s*(?:실행|시작)(?:\s*(?:해|해줘|해주세요|요))?$""")
    private val RUN_MIDDLE_KO = Regex("""^루틴\s+(.+?)\s*(?:실행|시작)(?:\s*(?:해|해줘|해주세요|요))?$""")

    fun parse(raw: String): Command? {
        val key = Routine.key(raw)
        if (key.isEmpty()) return null
        if (key == "cancel routine" || key == "stop routine" || key == "रूटीन रोकें" || CANCEL_KO.matches(key)) return Command.Cancel
        if (key == "continue routine" || key == "resume routine" || key == "रूटीन जारी रखें" || RESUME_KO.matches(key)) return Command.Resume
        if (key == "run routine") return Command.Run(null)
        if (key.startsWith("run routine ")) return Command.Run(key.removePrefix("run routine ").trim().ifEmpty { null })
        if (key == "रूटीन चलाओ") return Command.Run(null)
        if (key.startsWith("रूटीन चलाओ ")) return Command.Run(key.removePrefix("रूटीन चलाओ ").trim().ifEmpty { null })
        RUN_PREFIX_KO.matchEntire(key)?.let { m -> return Command.Run(m.groupValues[1].trim().ifEmpty { null }) }
        RUN_SUFFIX_KO.matchEntire(key)?.let { m -> return Command.Run(m.groupValues[1].trim().ifEmpty { null }) }
        RUN_MIDDLE_KO.matchEntire(key)?.let { m -> return Command.Run(m.groupValues[1].trim().ifEmpty { null }) }
        return null
    }

    /** Korean nicknames for the built-in routine. */
    fun alias(key: String): String? = when (key) {
        "스터디 타임", "스터디타임", "공부 시간", "공부시간", "공부 모드", "공부모드", "스터디" -> "study time"
        else -> null
    }
}

/** A failed step has already been attempted. Continuing starts at the next step, even for a timer. */
data class RoutineRun(val routine: Routine, val next: Int = 0, val skipped: Int = 0) {
    data class Result(val success: Boolean, val message: String, val remaining: RoutineRun? = null)

    fun execute(context: Context, canAct: () -> Boolean, ko: Boolean = false, perform: (RoutineStep, String) -> String?): Result {
        for (i in next until routine.steps.size) {
            if (!canAct()) return Result(false, if (ko) "루틴을 멈췄어요." else context.getString(R.string.routine_stopped))
            val step = routine.steps[i]
            val progress = if (ko) "${i + 1}/${routine.steps.size}단계. ${step.label(context, true)}."
                else context.getString(R.string.routine_progress, i + 1, routine.steps.size, step.label(context))
            val failure = perform(step, progress) ?: continue
            val rest = if (i < routine.steps.lastIndex) copy(next = i + 1, skipped = skipped + 1) else null
            val message = if (ko) "$progress $failure" else context.getString(R.string.routine_failed, progress, failure)
            val hint = if (ko) "이 단계를 건너뛰고 이어서 하려면 “루틴 계속”이라고 말하고, 멈추려면 “취소”라고 말하세요."
                else context.getString(R.string.routine_continue_hint)
            return Result(false, if (rest == null) message else "$message $hint", rest)
        }
        return if (skipped == 0) Result(true, if (ko) "${routine.name} 루틴을 마쳤어요." else context.getString(R.string.routine_done, routine.name))
        else Result(false, if (ko) "${routine.name} 루틴을 마쳤어요. ${skipped}단계를 건너뛰었어요."
            else context.resources.getQuantityString(R.plurals.routine_partial, skipped, routine.name, skipped))
    }
}
