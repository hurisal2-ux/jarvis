package com.jarvis.assistant.voice

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.math.sqrt

/**
 * On-device speaker verification ("is this the owner's voice?"). Compares the voice fingerprint (a speaker embedding
 * from sherpa-onnx) of a command with the fingerprints enrolled on this phone. The fingerprints and the audio never
 * leave the app's private storage.
 */
object SpeakerAuth {
    const val SAMPLE_RATE = 16000
    const val DEFAULT_THRESHOLD = 0.60f
    const val MIN_THRESHOLD = 0.35f
    const val MAX_THRESHOLD = 0.85f
    private const val TAG = "SpeakerAuth"

    // 3dspeaker CAM++ speaker embedding model (16 kHz), from the official sherpa-onnx release.
    const val MODEL_FILE = "speaker.onnx"
    private const val MODEL_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-recongition-models/3dspeaker_speech_campplus_sv_zh_en_16k-common_advanced.onnx"
    private const val MODEL_SHA256 = "53cab20ba8f2eb2f6e2d89ecc18e88ef3222169b61b4419cbc13666744a4574b"
    private const val MODEL_BYTES = 28281165L

    // Offline Korean speech recognition (zipformer, int8) used for speaker-verified commands, from Hugging Face.
    const val KO_ASR_ENCODER = "encoder-epoch-99-avg-1.int8.onnx"
    const val KO_ASR_DECODER = "decoder-epoch-99-avg-1.int8.onnx"
    const val KO_ASR_JOINER = "joiner-epoch-99-avg-1.int8.onnx"
    const val KO_ASR_TOKENS = "tokens.txt"
    private val KO_ASR_FILES = listOf(
        Triple(KO_ASR_ENCODER, 70784728L, "8b196d723421a0513c98ec25da2c43420c029e817f5e4a90b29ff80291c0af2b"),
        Triple(KO_ASR_DECODER, 2844692L, "2cc8c04ea080a657c18ebc59702e6b049cef08163eba5d68ac5bf707925cb0fb"),
        Triple(KO_ASR_JOINER, 2581421L, "eb654db1ea2cc9d63474855f65958b6059084692a9f2eb4f3812aceb1e416a20"),
        Triple(KO_ASR_TOKENS, 60246L, "016bdf0965029263b7ad01b742366ee542ef0bef38261510e8176ff6f2e9e668"),
    )
    private const val KO_ASR_BASE = "https://huggingface.co/k2-fsa/sherpa-onnx-zipformer-korean-2024-06-24/resolve/main/"

    private const val MAGIC = 0x4A565031 // "JVP1"

    private fun svDir(context: Context) = File(context.filesDir, "sv")
    fun asrDir(context: Context) = File(context.filesDir, "asr-ko")
    private fun printsFile(context: Context) = File(svDir(context), "voiceprints.bin")
    fun modelFile(context: Context) = File(svDir(context), MODEL_FILE)
    fun asrFile(context: Context, name: String) = File(asrDir(context), name)

    fun isModelInstalled(context: Context) = modelFile(context).let { it.isFile && it.length() == MODEL_BYTES }
    fun isKoreanAsrInstalled(context: Context) = KO_ASR_FILES.all { (name, size, _) ->
        val f = asrFile(context, name); f.isFile && f.length() == size
    }
    fun isReady(context: Context) = isModelInstalled(context) && isKoreanAsrInstalled(context)

    /** Bytes still to download for the speaker check and the Korean offline recognizer. */
    fun missingBytes(context: Context): Long {
        var total = if (isModelInstalled(context)) 0L else MODEL_BYTES
        for ((name, size, _) in KO_ASR_FILES) {
            val f = asrFile(context, name)
            if (!(f.isFile && f.length() == size)) total += size
        }
        return total
    }

    // ---- Speaker embeddings ----

    private var extractor: SpeakerEmbeddingExtractor? = null
    private var extractorPath: String? = null

    @Synchronized
    private fun extractor(context: Context): SpeakerEmbeddingExtractor? {
        val file = modelFile(context)
        if (!file.isFile) return null
        extractor?.let { if (extractorPath == file.absolutePath) return it }
        return try {
            SpeakerEmbeddingExtractor(
                config = SpeakerEmbeddingExtractorConfig(model = file.absolutePath, numThreads = 1),
            ).also { extractor = it; extractorPath = file.absolutePath }
        } catch (e: Throwable) {
            Log.e(TAG, "speaker model failed to load", e)
            null
        }
    }

    /** Frees the models (low memory). They load again on the next command. */
    @Synchronized
    fun unload() {
        runCatching { extractor?.release() }
        extractor = null
        extractorPath = null
        KoreanAsr.unload()
    }

    /** Voice fingerprint of [samples] (16 kHz mono PCM, -1..1), or null when it can't be computed. */
    @Synchronized
    fun embedding(context: Context, samples: FloatArray): FloatArray? {
        val ex = extractor(context) ?: return null
        return try {
            val stream = ex.createStream()
            stream.acceptWaveform(samples, SAMPLE_RATE)
            stream.inputFinished()
            val e = ex.compute(stream)
            stream.release()
            if (e.isEmpty() || e.any { it.isNaN() }) null else e
        } catch (e: Throwable) {
            Log.e(TAG, "embedding failed", e)
            null
        }
    }

    fun cosine(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        if (na <= 0.0 || nb <= 0.0) return 0f
        return (dot / sqrt(na * nb)).toFloat()
    }

    /** Highest similarity between [voice] and any enrolled fingerprint. */
    fun bestScore(voice: FloatArray, enrolled: List<FloatArray>): Float =
        enrolled.maxOfOrNull { cosine(voice, it) } ?: 0f

    // ---- Stored fingerprints (app-private file) ----

    fun enrolled(context: Context): List<FloatArray> = try {
        val f = printsFile(context)
        if (!f.isFile) emptyList() else decode(f.readBytes())
    } catch (e: Exception) {
        emptyList()
    }

    fun enrollCount(context: Context): Int = enrolled(context).size

    fun save(context: Context, embeddings: List<FloatArray>) {
        val dir = svDir(context)
        dir.mkdirs()
        val tmp = File(dir, "voiceprints.tmp")
        tmp.writeBytes(encode(embeddings))
        val target = printsFile(context)
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            target.writeBytes(tmp.readBytes())
            tmp.delete()
        }
    }

    fun clear(context: Context) {
        printsFile(context).delete()
    }

    fun encode(list: List<FloatArray>): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { d ->
            d.writeInt(MAGIC)
            d.writeInt(list.size)
            d.writeInt(list.firstOrNull()?.size ?: 0)
            for (e in list) for (v in e) d.writeFloat(v)
        }
        return out.toByteArray()
    }

    fun decode(bytes: ByteArray): List<FloatArray> {
        if (bytes.size < 12) return emptyList()
        return try {
            DataInputStream(bytes.inputStream()).use { d ->
                if (d.readInt() != MAGIC) return emptyList()
                val n = d.readInt()
                val dim = d.readInt()
                if (n <= 0 || dim <= 0 || n > 64 || dim > 4096) return emptyList()
                val need = 12 + n.toLong() * dim * 4
                if (bytes.size < need) return emptyList()
                val out = ArrayList<FloatArray>(n)
                for (i in 0 until n) out += FloatArray(dim) { d.readFloat() }
                out
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    // ---- Model download ----

    private class RemoteFile(val url: String, val target: File, val sha256: String, val size: Long)

    private fun sha256Of(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun downloadFile(url: String, target: File, expectedSha: String, onBytes: (Long) -> Unit) {
        if (target.isFile && sha256Of(target) == expectedSha) return
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".part")
        val client = OkHttpClient.Builder().build()
        client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Download failed: HTTP ${resp.code}")
            val body = resp.body ?: throw IOException("Empty download")
            body.byteStream().use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        onBytes(n.toLong())
                    }
                }
            }
        }
        if (sha256Of(tmp) != expectedSha) {
            tmp.delete()
            throw IOException("Checksum mismatch for ${target.name}")
        }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) throw IOException("Could not save ${target.name}")
    }

    /**
     * Downloads the speaker model (~28 MB) and the Korean offline recognizer (~73 MB), checking each file's SHA-256.
     * [progress] gets 0..100. Blocking: call on a worker thread. Returns true when everything is installed.
     */
    fun downloadModels(context: Context, progress: (Int) -> Unit): Boolean = try {
        val entries = listOf(RemoteFile(MODEL_URL, modelFile(context), MODEL_SHA256, MODEL_BYTES)) +
            KO_ASR_FILES.map { (name, size, sha) -> RemoteFile(KO_ASR_BASE + name, asrFile(context, name), sha, size) }
        val pending = entries.filter { e -> !(e.target.isFile && sha256Of(e.target) == e.sha256) }
        val remaining = pending.sumOf { it.size }.coerceAtLeast(1L)
        var done = 0L
        var last = -1
        for (e in pending) {
            downloadFile(e.url, e.target, e.sha256) { delta ->
                done += delta
                val pct = ((done * 100) / remaining).toInt().coerceIn(0, 99)
                if (pct != last) { last = pct; progress(pct) }
            }
        }
        progress(100)
        true
    } catch (e: Exception) {
        Log.w(TAG, "model download failed", e)
        false
    }
}

/**
 * Offline Korean speech recognition (sherpa-onnx zipformer, int8) used for commands after the speaker check.
 * Runs entirely on the phone; its files sit in the app's private storage.
 */
object KoreanAsr {
    private const val TAG = "KoreanAsr"
    private var recognizer: OfflineRecognizer? = null
    private var loadedDir: String? = null

    @Synchronized
    private fun recognizer(context: Context): OfflineRecognizer? {
        if (!SpeakerAuth.isKoreanAsrInstalled(context)) return null
        val dir = SpeakerAuth.asrDir(context)
        recognizer?.let { if (loadedDir == dir.absolutePath) return it }
        return try {
            OfflineRecognizer(
                config = OfflineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = SpeakerAuth.SAMPLE_RATE, featureDim = 80),
                    modelConfig = OfflineModelConfig(
                        transducer = OfflineTransducerModelConfig(
                            encoder = File(dir, SpeakerAuth.KO_ASR_ENCODER).absolutePath,
                            decoder = File(dir, SpeakerAuth.KO_ASR_DECODER).absolutePath,
                            joiner = File(dir, SpeakerAuth.KO_ASR_JOINER).absolutePath,
                        ),
                        tokens = File(dir, SpeakerAuth.KO_ASR_TOKENS).absolutePath,
                        numThreads = 2,
                    ),
                ),
            ).also { recognizer = it; loadedDir = dir.absolutePath }
        } catch (e: Throwable) {
            Log.e(TAG, "Korean recognizer failed to load", e)
            null
        }
    }

    @Synchronized
    fun transcribe(context: Context, samples: FloatArray): String? {
        val rec = recognizer(context) ?: return null
        return try {
            val stream = rec.createStream()
            stream.acceptWaveform(samples, SpeakerAuth.SAMPLE_RATE)
            rec.decode(stream)
            val text = rec.getResult(stream).text
            stream.release()
            text.trim().ifEmpty { null }
        } catch (e: Throwable) {
            Log.e(TAG, "Korean transcription failed", e)
            null
        }
    }

    @Synchronized
    fun unload() {
        runCatching { recognizer?.release() }
        recognizer = null
        loadedDir = null
    }
}
