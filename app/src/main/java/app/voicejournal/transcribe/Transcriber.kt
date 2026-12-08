package app.voicejournal.transcribe

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.audio.AudioSource
import com.google.mlkit.genai.speechrecognition.SpeechRecognition
import com.google.mlkit.genai.speechrecognition.SpeechRecognizer
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse
import com.google.mlkit.genai.speechrecognition.speechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.speechRecognizerRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale

/**
 * On-device transcription with ML Kit GenAI Speech Recognition.
 * Tries the Gemini Nano ("advanced") model first, then the basic on-device model.
 * Audio never leaves the phone.
 */
object Transcriber {
    private const val DOWNLOAD_TIMEOUT_MS = 10 * 60 * 1000L

    suspend fun transcribe(audio: File, onStatus: (String) -> Unit = {}): String {
        var lastError: Throwable? = null
        for (mode in listOf(
            SpeechRecognizerOptions.Mode.MODE_ADVANCED,
            SpeechRecognizerOptions.Mode.MODE_BASIC,
        )) {
            val recognizer = SpeechRecognition.getClient(
                speechRecognizerOptions {
                    locale = Locale.US
                    preferredMode = mode
                }
            )
            try {
                if (!ensureReady(recognizer, onStatus)) continue
                onStatus("Transcribing…")
                return run(recognizer, audio)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                lastError = t
            } finally {
                recognizer.close()
            }
        }
        throw lastError ?: IllegalStateException("On-device transcription isn't available on this phone yet")
    }

    private suspend fun ensureReady(r: SpeechRecognizer, onStatus: (String) -> Unit): Boolean {
        return when (r.checkStatus()) {
            FeatureStatus.AVAILABLE -> true
            FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING -> {
                onStatus("Downloading speech model…")
                // A stalled download would otherwise hold the transcription queue forever.
                val result = withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) {
                    r.download().first {
                        it is DownloadStatus.DownloadCompleted || it is DownloadStatus.DownloadFailed
                    }
                } ?: throw IllegalStateException(
                    "The speech model download didn't finish. Connect to Wi-Fi and tap Try again."
                )
                result is DownloadStatus.DownloadCompleted
            }
            else -> false
        }
    }

    private suspend fun run(r: SpeechRecognizer, audio: File): String {
        val source = AudioSource.fromFile(audio)
        val parts = mutableListOf<String>()
        try {
            r.startRecognition(speechRecognizerRequest { audioSource = source }).collect { resp ->
                when (resp) {
                    is SpeechRecognizerResponse.FinalTextResponse ->
                        resp.text.trim().takeIf { it.isNotEmpty() }?.let(parts::add)
                    is SpeechRecognizerResponse.ErrorResponse -> throw resp.e
                    else -> Unit
                }
            }
        } finally {
            source.close()
        }
        return tidy(parts.joinToString(" "))
    }

    /** Capitalise the first letter; ML Kit output is otherwise kept as-is. */
    private fun tidy(s: String) = s.trim().replaceFirstChar { it.uppercase() }
}
