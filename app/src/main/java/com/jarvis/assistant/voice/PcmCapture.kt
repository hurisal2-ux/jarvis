package com.jarvis.assistant.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import kotlin.math.sqrt

/**
 * Records one spoken utterance (16 kHz mono PCM) with the app's own AudioRecord, ending when the speaker pauses.
 * Used for the speaker-verified Korean path and for voice enrollment, where the app must own the microphone itself.
 */
object PcmCapture {
    private const val TAG = "PcmCapture"
    const val SAMPLE_RATE = 16000
    /** RMS level above which a frame counts as speech (-1..1 scale). */
    private const val SPEECH_RMS = 0.015f
    /** Shortest utterance used (0.3 s): shorter recordings make a poor voice fingerprint. */
    private const val MIN_SAMPLES = SAMPLE_RATE * 3 / 10

    class CancelHandle {
        @Volatile var cancelled = false
    }

    /**
     * Records on a background thread. [onResult] runs on the main thread with the samples (16 kHz mono, -1..1),
     * or null when nothing usable was heard (no speech, too short, or the microphone failed). [onListening] runs on
     * the main thread once speech has started. [maxMs] caps the whole recording, [startTimeoutMs] waits for speech
     * to begin, and [quietMs] is the pause that ends the utterance.
     */
    fun record(
        context: Context,
        maxMs: Long = 10_000,
        startTimeoutMs: Long = 7_000,
        quietMs: Long = 1_400,
        onListening: () -> Unit = {},
        onResult: (FloatArray?) -> Unit,
    ): CancelHandle {
        val main = Handler(Looper.getMainLooper())
        val handle = CancelHandle()
        Thread({
            val samples = capture(context, handle, maxMs, startTimeoutMs, quietMs) { main.post { if (!handle.cancelled) onListening() } }
            main.post { if (!handle.cancelled) onResult(samples) }
        }, "jarvis-pcm").start()
        return handle
    }

    /** Blocking recording. Returns null when no usable speech was heard, or the handle was cancelled. */
    fun capture(
        context: Context,
        handle: CancelHandle,
        maxMs: Long = 10_000,
        startTimeoutMs: Long = 7_000,
        quietMs: Long = 1_400,
        onSpeechStart: () -> Unit = {},
    ): FloatArray? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return null
        val frame = SAMPLE_RATE / 10 // 100 ms
        var record: AudioRecord? = null
        try {
            val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, SAMPLE_RATE / 5 * 2),
            )
            record = rec
            if (rec.state != AudioRecord.STATE_INITIALIZED) return null
            rec.startRecording()
            val pcm = ShortArray(frame)
            val chunks = ArrayList<FloatArray>()
            val startedAt = SystemClock.elapsedRealtime()
            var speechStarted = false
            var speechStartAt = 0L
            var lastVoiceAt = 0L
            var total = 0L
            var lastVoiceTotal = 0L
            var errorReads = 0
            while (!handle.cancelled) {
                val n = rec.read(pcm, 0, pcm.size)
                if (n < 0) {
                    if (n == AudioRecord.ERROR_DEAD_OBJECT || ++errorReads >= 10) break
                    Thread.sleep(20)
                    continue
                }
                if (n == 0) continue
                errorReads = 0
                val now = SystemClock.elapsedRealtime()
                val f = FloatArray(n) { pcm[it] / 32768f }
                val level = rms(f)
                if (!speechStarted) {
                    if (level >= SPEECH_RMS) {
                        speechStarted = true
                        speechStartAt = now
                        lastVoiceAt = now
                        chunks += f
                        total += n
                        lastVoiceTotal = total
                        onSpeechStart()
                    } else if (now - startedAt >= startTimeoutMs) {
                        break
                    }
                    continue
                }
                chunks += f
                total += n
                if (level >= SPEECH_RMS) {
                    lastVoiceAt = now
                    lastVoiceTotal = total
                }
                if (now - lastVoiceAt >= quietMs) break
                if (now - speechStartAt >= maxMs) break
            }
            if (!speechStarted || handle.cancelled) return null
            // Keep a little tail after the last voiced frame so word endings are not cut.
            val cut = minOf(total, lastVoiceTotal + SAMPLE_RATE / 4).toInt()
            if (cut < MIN_SAMPLES) return null
            val out = FloatArray(cut)
            var pos = 0
            for (c in chunks) {
                if (pos >= cut) break
                val take = minOf(c.size, cut - pos)
                System.arraycopy(c, 0, out, pos, take)
                pos += take
            }
            return out
        } catch (e: Throwable) {
            Log.e(TAG, "recording failed", e)
            return null
        } finally {
            runCatching { record?.stop() }
            runCatching { record?.release() }
        }
    }

    private fun rms(x: FloatArray): Float {
        var sum = 0.0
        for (v in x) sum += v * v
        return sqrt(sum / x.size).toFloat()
    }
}

/**
 * Listens for one Korean command with the app's own microphone: records the utterance, checks that the speaker
 * matches the enrolled owner (cosine similarity of the on-device voice fingerprint), and only then transcribes it
 * with the offline Korean recognizer. Audio never leaves the phone. Callbacks run on the main thread.
 */
class SpeakerVerifiedListener(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var handle: PcmCapture.CancelHandle? = null
    @Volatile private var generation = 0

    fun listen(onResult: (String?) -> Unit, onRejected: () -> Unit, onListening: () -> Unit = {}) {
        cancel()
        val gen = ++generation
        handle = PcmCapture.record(
            context,
            onListening = { if (gen == generation) onListening() },
        ) { samples ->
            if (gen != generation) return@record
            if (samples == null) {
                onResult(null)
                return@record
            }
            Thread({
                val settings = com.jarvis.assistant.Settings(context)
                val voice = SpeakerAuth.embedding(context, samples)
                val score = if (voice == null) 0f else SpeakerAuth.bestScore(voice, SpeakerAuth.enrolled(context))
                val passed = voice != null && score >= settings.speakerAuthThreshold
                val text = if (passed) KoreanAsr.transcribe(context, samples) else null
                main.post {
                    if (gen != generation) return@post
                    if (passed) onResult(text) else onRejected()
                }
            }, "jarvis-verify").start()
        }
    }

    fun cancel() {
        generation++
        handle?.cancelled = true
        handle = null
    }
}
