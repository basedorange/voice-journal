package app.voicejournal.audio

import android.content.Context
import android.content.Intent
import android.media.MediaRecorder
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

enum class RecStatus { IDLE, RECORDING, PAUSED }

data class RecState(
    val status: RecStatus = RecStatus.IDLE,
    val elapsedMs: Long = 0,
    /** 0f..1f, for the level meter. */
    val level: Float = 0f,
)

/**
 * Owns the MediaRecorder. A foreground service runs while recording so the
 * phone keeps recording with the screen off.
 */
class Recorder(private val context: Context, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(RecState())
    val state: StateFlow<RecState> = _state

    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var accumulatedMs = 0L
    private var segmentStart = 0L
    private var ticker: Job? = null

    private val audioDir get() = File(context.filesDir, "audio").apply { mkdirs() }

    /** Starts recording. Throws if the mic can't be opened; nothing is left behind then. */
    fun start() {
        if (_state.value.status != RecStatus.IDLE) return
        val out = File(audioDir, "rec_${System.currentTimeMillis()}.m4a")
        val r = MediaRecorder(context)
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(16_000)
            r.setAudioEncodingBitRate(48_000)
            r.setOutputFile(out.absolutePath)
            r.prepare()
            r.start()
        } catch (t: Throwable) {
            r.release()
            out.delete()
            throw t
        }
        recorder = r
        file = out
        accumulatedMs = 0
        segmentStart = SystemClock.elapsedRealtime()
        _state.value = RecState(RecStatus.RECORDING)
        context.startForegroundService(Intent(context, RecordingService::class.java))
        startTicker()
    }

    fun pause() {
        val r = recorder ?: return
        if (_state.value.status != RecStatus.RECORDING) return
        if (runCatching { r.pause() }.isFailure) return
        accumulatedMs += SystemClock.elapsedRealtime() - segmentStart
        _state.value = _state.value.copy(status = RecStatus.PAUSED, elapsedMs = accumulatedMs, level = 0f)
    }

    fun resume() {
        val r = recorder ?: return
        if (_state.value.status != RecStatus.PAUSED) return
        if (runCatching { r.resume() }.isFailure) return
        segmentStart = SystemClock.elapsedRealtime()
        _state.value = _state.value.copy(status = RecStatus.RECORDING)
    }

    /** Stops and returns the recorded file and its duration, or null if nothing was recorded. */
    fun stop(): Pair<File, Long>? {
        val r = recorder ?: return null
        if (_state.value.status == RecStatus.RECORDING) {
            accumulatedMs += SystemClock.elapsedRealtime() - segmentStart
        }
        val duration = accumulatedMs
        val ok = runCatching { r.stop() }.isSuccess
        r.release()
        recorder = null
        finish()
        val f = file
        file = null
        if (!ok || f == null || duration < 500) {
            f?.delete()
            return null
        }
        return f to duration
    }

    fun discard() {
        recorder?.let {
            runCatching { it.stop() }
            it.release()
        }
        recorder = null
        accumulatedMs = 0
        file?.delete()
        file = null
        finish()
    }

    private fun finish() {
        ticker?.cancel()
        _state.value = RecState()
        context.stopService(Intent(context, RecordingService::class.java))
    }

    private fun startTicker() {
        ticker?.cancel()
        // Main thread, like pause/resume/stop, so a tick can never write back a
        // stale status (e.g. RECORDING after the user paused or stopped).
        ticker = scope.launch(Dispatchers.Main) {
            while (isActive) {
                val s = _state.value
                if (s.status == RecStatus.RECORDING) {
                    val amp = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
                    _state.value = s.copy(
                        elapsedMs = accumulatedMs + SystemClock.elapsedRealtime() - segmentStart,
                        level = (amp / 32767f).coerceIn(0f, 1f),
                    )
                }
                delay(100)
            }
        }
    }
}
