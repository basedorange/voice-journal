package app.voicejournal.transcribe

import android.app.DownloadManager
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder

/** Where the optional Whisper model stands. */
sealed interface ModelState {
    data object Missing : ModelState
    data class Downloading(val fraction: Float?) : ModelState
    data object Ready : ModelState
    data class Failed(val reason: String) : ModelState
}

/**
 * The optional "Better transcripts" model: OpenAI's Whisper (small, English,
 * 5-bit) run on the phone through whisper.cpp. Audio never leaves the phone;
 * the only network use is the one-time model download from Hugging Face.
 */
class Whisper(private val context: Context) {
    private val prefs = context.getSharedPreferences("whisper", Context.MODE_PRIVATE)
    private val dm = context.getSystemService(DownloadManager::class.java)

    private val dir get() = context.getExternalFilesDir("models") ?: File(context.filesDir, "models")
    val modelFile get() = File(dir, MODEL_FILE)

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<ModelState> = _state

    private fun initialState(): ModelState = when {
        isReady() -> ModelState.Ready
        prefs.getLong(KEY_DOWNLOAD, -1) >= 0 -> ModelState.Downloading(null)
        else -> ModelState.Missing
    }

    fun isReady() = modelFile.length() >= MIN_MODEL_BYTES && prefs.getBoolean(KEY_READY, false)

    /** Starts the download (Android's download manager shows its progress and survives the app closing). */
    fun download() {
        if (isReady() || prefs.getLong(KEY_DOWNLOAD, -1) >= 0) return
        dir.mkdirs()
        modelFile.delete()
        val req = DownloadManager.Request(Uri.parse(MODEL_URL))
            .setTitle("Voice Journal transcription model")
            .setDescription("One-time download, about 190 MB")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(context, "models", MODEL_FILE)
        val id = dm.enqueue(req)
        prefs.edit { putLong(KEY_DOWNLOAD, id).putBoolean(KEY_READY, false) }
        _state.value = ModelState.Downloading(0f)
    }

    /** Polls the download until it ends. Safe to call repeatedly (e.g. while Settings is open). */
    suspend fun watch() {
        while (true) {
            val id = prefs.getLong(KEY_DOWNLOAD, -1)
            if (id < 0) { _state.value = initialState(); return }
            val c = dm.query(DownloadManager.Query().setFilterById(id))
            val row = c.use {
                if (!it.moveToFirst()) null else Triple(
                    it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                    it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                    it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)),
                )
            }
            when {
                row == null -> { fail("The download was cancelled."); return }
                row.first == DownloadManager.STATUS_SUCCESSFUL -> {
                    prefs.edit { remove(KEY_DOWNLOAD) }
                    if (modelFile.length() >= MIN_MODEL_BYTES) {
                        prefs.edit { putBoolean(KEY_READY, true) }
                        _state.value = ModelState.Ready
                    } else fail("The download was incomplete. Try again on Wi-Fi.")
                    return
                }
                row.first == DownloadManager.STATUS_FAILED -> { fail("The download failed. Try again on Wi-Fi."); return }
                else -> _state.value = ModelState.Downloading(
                    if (row.third > 0) (row.second.toFloat() / row.third).coerceIn(0f, 1f) else null
                )
            }
            delay(1_000)
        }
    }

    private fun fail(reason: String) {
        prefs.getLong(KEY_DOWNLOAD, -1).takeIf { it >= 0 }?.let { dm.remove(it) }
        prefs.edit { remove(KEY_DOWNLOAD).putBoolean(KEY_READY, false) }
        modelFile.delete()
        _state.value = ModelState.Failed(reason)
    }

    /** Cancels a download or deletes the model; transcripts go back to Google's on-device model. */
    fun remove() {
        prefs.getLong(KEY_DOWNLOAD, -1).takeIf { it >= 0 }?.let { dm.remove(it) }
        prefs.edit { remove(KEY_DOWNLOAD).putBoolean(KEY_READY, false) }
        modelFile.delete()
        _state.value = ModelState.Missing
    }

    /** Whisper runs started for an entry that never ended (the app was killed mid-run). */
    fun attempts(id: Long) = prefs.getInt("attempts_$id", 0)
    fun countAttempt(id: Long) = prefs.edit(commit = true) { putInt("attempts_$id", attempts(id) + 1) }
    fun clearAttempts(id: Long) = prefs.edit { remove("attempts_$id") }

    /**
     * Transcribes [audio] with Whisper. Throws if the model can't load or the
     * run fails, so the caller can fall back to the other engine.
     */
    suspend fun transcribe(audio: File, onStatus: (String) -> Unit): String = withContext(Dispatchers.Default) {
        check(loadLibrary()) { "Whisper isn't available in this build" }
        onStatus("Preparing audio…")
        val job = coroutineContext[Job]
        var shown = -1
        val pcm = decodeTo16kMono(audio, keepGoing = { job?.isActive != false }) { p ->
            if (p / 5 != shown / 5) { shown = p; onStatus("Preparing audio… $p%") }
        }
        if (job?.isActive == false) throw CancellationException("Stopped while preparing audio")
        check(pcm.isNotEmpty()) { "The recording has no audio" }
        onStatus("Transcribing…")
        val ctx = nativeInit(modelFile.absolutePath)
        check(ctx != 0L) { "The transcription model couldn't be loaded. Remove it in Settings and download it again." }
        try {
            coroutineScope {
                var finished = false
                // Shows progress, and stops whisper if this job is cancelled
                // (the native call itself can't be interrupted).
                val ticker = launch {
                    try {
                        while (isActive) {
                            delay(1_000)
                            val p = nativeProgress()
                            if (p in 1..99) onStatus("Transcribing… $p%")
                        }
                    } finally {
                        if (!finished) nativeAbort()
                    }
                }
                try {
                    val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                    val bytes = nativeTranscribe(ctx, pcm, threads, PROMPT)
                    finished = true
                    checkNotNull(bytes) { "Whisper stopped before finishing" }
                    tidy(String(bytes, Charsets.UTF_8))
                } finally {
                    finished = true
                    ticker.cancel()
                }
            }
        } finally {
            nativeFree(ctx)
        }
    }

    private external fun nativeInit(path: String): Long
    private external fun nativeFree(ctx: Long)
    private external fun nativeTranscribe(ctx: Long, samples: FloatArray, threads: Int, prompt: String?): ByteArray?
    private external fun nativeProgress(): Int
    private external fun nativeAbort()

    companion object {
        private const val MODEL_FILE = "ggml-small.en-q5_1.bin"
        private const val MODEL_URL = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/$MODEL_FILE"
        /** The real file is about 190 MB; anything much smaller is a broken download. */
        private const val MIN_MODEL_BYTES = 150L * 1024 * 1024
        private const val KEY_DOWNLOAD = "downloadId"
        private const val KEY_READY = "ready"
        /** Nudges Whisper towards normal punctuation and casing for a spoken diary. */
        private const val PROMPT = "Okay. So, here's how today went."

        @Volatile private var loaded: Boolean? = null
        private fun loadLibrary(): Boolean = loaded ?: runCatching { System.loadLibrary("whisper_jni") }
            .isSuccess.also { loaded = it }

        /** Whisper repeats itself or invents captions over silence; drop the common ones and tidy spacing. */
        private fun tidy(s: String): String {
            val noise = Regex("""\[(BLANK_AUDIO|Music|MUSIC|silence|Silence)]|\((music|silence|inaudible)\)""", RegexOption.IGNORE_CASE)
            return s.replace(noise, " ").replace(Regex("\\s+"), " ").trim()
        }

        /**
         * Decodes any audio file Android can read to 16 kHz mono float samples.
         * Stops early (returning what it has) when [keepGoing] turns false, or if
         * the decoder goes quiet for a few seconds instead of signalling the end.
         */
        fun decodeTo16kMono(
            file: File,
            keepGoing: () -> Boolean = { true },
            onProgress: (Int) -> Unit = {},
        ): FloatArray {
            val ex = MediaExtractor()
            ex.setDataSource(file.absolutePath)
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: run { ex.release(); return FloatArray(0) }
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(fmt, null, null, 0)
            codec.start()
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val durationUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
            val out = FloatList()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var idle = 0
            try {
                while (keepGoing()) {
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val buf = codec.getInputBuffer(i)!!
                            val n = ex.readSampleData(buf, 0)
                            if (n < 0) {
                                codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val t = ex.sampleTime
                                codec.queueInputBuffer(i, 0, n, t, 0)
                                ex.advance()
                                if (durationUs > 0) onProgress((t * 100 / durationUs).toInt().coerceIn(0, 99))
                            }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    if (o == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone) {
                        // All input is in; some decoders never flag the last buffer. ~3 s of nothing means done.
                        if (++idle > 300) break
                    } else if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    } else if (o >= 0) {
                        idle = 0
                        val buf = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        val shorts = buf.asShortBuffer()
                        val frames = shorts.remaining() / channels
                        for (f in 0 until frames) {
                            var sum = 0f
                            for (ch in 0 until channels) sum += shorts.get(f * channels + ch)
                            out.add(sum / channels / 32768f)
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            } finally {
                runCatching { codec.stop() }
                codec.release()
                ex.release()
            }
            val pcm = out.toArray()
            return if (rate == 16_000) pcm else resample(pcm, rate, 16_000)
        }

        private fun resample(x: FloatArray, from: Int, to: Int): FloatArray {
            if (x.isEmpty()) return x
            val n = (x.size.toLong() * to / from).toInt()
            return FloatArray(n) { i ->
                val pos = i.toDouble() * from / to
                val a = pos.toInt().coerceAtMost(x.size - 1)
                val b = (a + 1).coerceAtMost(x.size - 1)
                val t = (pos - a).toFloat()
                x[a] * (1 - t) + x[b] * t
            }
        }
    }
}

/** A growable float array, so a long recording isn't boxed into a List<Float>. */
private class FloatList {
    private var data = FloatArray(16_000 * 60)
    private var size = 0
    fun add(v: Float) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = v
    }
    fun toArray(): FloatArray = data.copyOf(size)
}
