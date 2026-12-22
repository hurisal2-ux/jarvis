package com.jarvis.assistant.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.jarvis.assistant.R
import com.jarvis.assistant.databinding.ActivitySpeakerAuthBinding
import com.jarvis.assistant.voice.PcmCapture
import com.jarvis.assistant.voice.SpeakerAuth

/**
 * Enrolls the owner's voice by recording a few short Korean sentences with the app's own AudioRecord. Each sentence
 * becomes a voice fingerprint (speaker embedding) stored only in the app's private storage; nothing is sent anywhere.
 */
class SpeakerAuthActivity : AppCompatActivity() {

    private lateinit var ui: ActivitySpeakerAuthBinding
    private val prompts = listOf(
        R.string.speaker_prompt_1,
        R.string.speaker_prompt_2,
        R.string.speaker_prompt_3,
        R.string.speaker_prompt_4,
    )
    private val embeddings = arrayOfNulls<FloatArray>(4)
    private val main = Handler(Looper.getMainLooper())
    private var current = 0
    private var busy = false
    private var handle: PcmCapture.CancelHandle? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = ActivitySpeakerAuthBinding.inflate(layoutInflater)
        setContentView(ui.root)
        ui.root.padForSystemBars()
        ui.recordButton.setOnClickListener { recordCurrent() }
        ui.saveButton.setOnClickListener { saveAndFinish() }
        ui.closeButton.setOnClickListener { finish() }
        if (!SpeakerAuth.isModelInstalled(this)) {
            ui.modelMissing.visibility = android.view.View.VISIBLE
            ui.recordButton.isEnabled = false
        } else {
            ui.modelMissing.visibility = android.view.View.GONE
        }
        render()
    }

    override fun onDestroy() {
        handle?.cancelled = true
        handle = null
        super.onDestroy()
    }

    private fun recordedCount() = embeddings.count { it != null }

    private fun firstMissing(): Int = embeddings.indexOfFirst { it == null }

    private fun render() {
        val idx = current.coerceIn(0, prompts.lastIndex)
        ui.stepCount.text = getString(R.string.speaker_enroll_step, idx + 1, prompts.size)
        ui.prompt.text = getString(prompts[idx])
        ui.saveButton.isEnabled = !busy && recordedCount() == prompts.size && SpeakerAuth.isModelInstalled(this)
        ui.recordButton.isEnabled = !busy && SpeakerAuth.isModelInstalled(this)
    }

    private fun recordCurrent() {
        if (busy) return
        if (!SpeakerAuth.isModelInstalled(this)) return
        busy = true
        val idx = current
        render()
        ui.status.setText(R.string.speaker_enroll_recording)
        handle = PcmCapture.record(
            this,
            maxMs = 9_000,
            startTimeoutMs = 6_000,
            quietMs = 1_300,
        ) { samples ->
            if (samples == null) {
                busy = false
                ui.status.setText(R.string.speaker_enroll_fail)
                render()
                return@record
            }
            ui.status.setText(R.string.speaker_enroll_processing)
            Thread({
                val emb = SpeakerAuth.embedding(this, samples)
                main.post {
                    busy = false
                    if (isFinishing || isDestroyed) return@post
                    if (emb == null) {
                        ui.status.setText(R.string.speaker_enroll_fail)
                        render()
                        return@post
                    }
                    embeddings[idx] = emb
                    val prev = embeddings.filterNotNull()
                    val sim = if (prev.size > 1) SpeakerAuth.bestScore(emb, prev.dropLast(1)) else 1f
                    val next = firstMissing()
                    if (next < 0) {
                        ui.status.text = getString(R.string.speaker_enroll_all_done, sim)
                        current = prompts.lastIndex
                    } else {
                        current = next
                        ui.status.text = getString(R.string.speaker_enroll_done_step, sim)
                    }
                    render()
                }
            }, "jarvis-enroll").start()
        }
    }

    private fun saveAndFinish() {
        val list = embeddings.filterNotNull()
        if (list.size < prompts.size) return
        SpeakerAuth.save(this, list)
        Toast.makeText(this, R.string.speaker_enroll_saved, Toast.LENGTH_SHORT).show()
        finish()
    }
}
