package app.voicejournal.transcribe

import android.os.ParcelFileDescriptor
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.audio.AudioSource
import com.google.mlkit.genai.speechrecognition.SpeechRecognition
import com.google.mlkit.genai.speechrecognition.SpeechRecognizer
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse
import com.google.mlkit.genai.speechrecognition.speechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.speechRecognizerRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** What the recording screen shows under the timer. */
data class LiveText(
    /** Settled words, oldest first. */
    val final: String = "",
    /** The recognizer's current guess for what is being said now; may still change. */
    val partial: String = "",
    /** Shown instead of text when live text isn't running (e.g. no model yet). */
    val note: String? = null,
) {
    val all: String get() = listOf(final, partial).filter { it.isNotBlank() }.joinToString(" ").trim()
}

/**
 * Live, on-device transcription of the audio the Recorder captures. It is only a
 * preview: the saved entry still gets a full pass over the finished file, which
 * is more accurate. Nothing here may disturb the recording itself, so every
 * failure ends in a note on screen, never an exception.
 *
 * Audio arrives through [feed] from the recording thread as 16 kHz mono 16-bit
 * PCM, and goes to ML Kit through a pipe. A session runs while recording and
 * ends on pause (so its last words settle); resume starts a new one.
 */
class LiveTranscriber(private val scope: CoroutineScope) {
    private val _text = MutableStateFlow(LiveText())
    val text: StateFlow<LiveText> = _text

    /** True while audio should flow (recording, not paused). */
    private val active = MutableStateFlow(false)
    @Volatile private var session: Session? = null
    private var job: Job? = null

    fun start() {
        job?.cancel()
        _text.value = LiveText(note = "Getting live text ready…")
        active.value = true
        job = scope.launch(Dispatchers.Default) { run() }
    }

    fun pause() {
        active.value = false
        session?.finish()
    }

    fun resume() {
        active.value = true
    }

    /** Ends live text and returns everything heard, settled or not. */
    fun stop(): String {
        val heard = _text.value.all
        active.value = false
        session?.finish()
        job?.cancel()
        job = null
        _text.value = LiveText()
        return heard
    }

    /** Called from the recording thread. Never blocks: if the recognizer lags, audio is dropped from the preview only. */
    fun feed(pcm: ByteArray, length: Int) {
        if (length <= 0) return
        session?.offer(pcm.copyOf(length))
    }

    private suspend fun run() {
        val recognizer = try {
            openRecognizer()
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            null
        }
        if (recognizer == null) {
            _text.value = LiveText(note = "Live text isn't ready on this phone yet. Your words will appear after you save.")
            return
        }
        var failures = 0
        try {
            while (scope.isActive) {
                active.first { it }
                val ok = runSession(recognizer)
                if (ok) failures = 0 else failures++
                if (failures >= 3) {
                    val t = _text.value
                    _text.value = t.copy(partial = "", note = if (t.final.isBlank())
                        "Live text stopped. Your words will appear after you save." else null)
                    return
                }
                if (!ok) delay(500)
            }
        } finally {
            session?.finish()
            session = null
            recognizer.close()
        }
    }

    /**
     * Uses a model that is already on the phone. It never downloads one here: a
     * download mid-recording would compete with the recording for nothing, and the
     * save-time pass downloads it anyway.
     */
    private suspend fun openRecognizer(): SpeechRecognizer? {
        for (mode in listOf(SpeechRecognizerOptions.Mode.MODE_ADVANCED, SpeechRecognizerOptions.Mode.MODE_BASIC)) {
            val r = SpeechRecognition.getClient(speechRecognizerOptions {
                locale = Locale.US
                preferredMode = mode
            })
            val status = runCatching { r.checkStatus() }.getOrNull()
            if (status == FeatureStatus.AVAILABLE) return r
            r.close()
        }
        return null
    }

    /** One recognition session over one pipe. Returns false if it failed. */
    private suspend fun runSession(r: SpeechRecognizer): Boolean {
        val pipe = ParcelFileDescriptor.createPipe()
        val s = Session(pipe[1])
        session = s
        val source = AudioSource.fromPfd(pipe[0])
        var ok = true
        try {
            if (!active.value) s.finish() // paused between the wait and here
            _text.value = _text.value.copy(note = null)
            r.startRecognition(speechRecognizerRequest { audioSource = source }).collect { resp ->
                when (resp) {
                    is SpeechRecognizerResponse.PartialTextResponse ->
                        _text.value = _text.value.copy(partial = resp.text.trim(), note = null)
                    is SpeechRecognizerResponse.FinalTextResponse -> {
                        val t = _text.value
                        val add = resp.text.trim()
                        val final = when {
                            add.isEmpty() -> t.final
                            t.final.isEmpty() -> add.replaceFirstChar { it.uppercase() }
                            else -> t.final + " " + add
                        }
                        _text.value = t.copy(final = final, partial = "")
                    }
                    is SpeechRecognizerResponse.ErrorResponse -> throw resp.e
                    else -> Unit
                }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            ok = false
        } finally {
            s.finish()
            if (session === s) session = null
            runCatching { source.close() }
            // A guess that never settled still counts as heard; keep it on screen.
            val t = _text.value
            if (t.partial.isNotBlank()) {
                _text.value = t.copy(final = (t.final + " " + t.partial).trim(), partial = "")
            }
        }
        return ok
    }

    /** Feeds one pipe from its own thread, so a slow reader can't stall the recording thread. */
    private class Session(write: ParcelFileDescriptor) {
        private val queue = LinkedBlockingQueue<ByteArray>(QUEUE_CHUNKS)
        @Volatile private var done = false
        private val thread = Thread({
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(write).use { out ->
                    while (true) {
                        val chunk = queue.poll(100, TimeUnit.MILLISECONDS)
                        if (chunk != null) out.write(chunk)
                        else if (done) break
                    }
                }
            }
            // The reader went away (session ended or failed): nothing more to send.
            queue.clear()
        }, "live-transcript-pipe").apply { isDaemon = true; start() }

        fun offer(chunk: ByteArray) {
            if (!done) queue.offer(chunk)
        }

        /** Sends what is queued, then closes the pipe so the recognizer settles its last words. */
        fun finish() {
            done = true
        }

        private companion object {
            /** About 5 s of audio in 100 ms chunks. */
            const val QUEUE_CHUNKS = 50
        }
    }
}
