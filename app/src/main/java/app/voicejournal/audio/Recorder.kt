package app.voicejournal.audio

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Log
import app.voicejournal.transcribe.LiveTranscriber
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs

enum class RecStatus { IDLE, RECORDING, PAUSED }

data class RecState(
    val status: RecStatus = RecStatus.IDLE,
    val elapsedMs: Long = 0,
    /** 0f..1f, for the level meter. */
    val level: Float = 0f,
)

/** What stop() hands back: the saved file, its length, and the live text heard while recording. */
data class Recording(val file: File, val durationMs: Long, val liveText: String)

/**
 * Captures the mic as raw PCM and does two things with it: encodes it to the
 * same AAC .m4a file as before, and feeds [live] for words on screen while
 * recording. A foreground service runs while recording so the phone keeps
 * recording with the screen off.
 */
class Recorder(private val context: Context, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(RecState())
    val state: StateFlow<RecState> = _state

    val live = LiveTranscriber(scope)

    private var capture: Capture? = null
    private var accumulatedMs = 0L
    private var segmentStart = 0L
    private var ticker: Job? = null

    private val audioDir get() = File(context.filesDir, "audio").apply { mkdirs() }

    /** Starts recording. Throws if the mic can't be opened; nothing is left behind then. */
    fun start() {
        if (_state.value.status != RecStatus.IDLE) return
        val out = File(audioDir, "rec_${System.currentTimeMillis()}.m4a")
        capture = Capture.open(out, live)
        accumulatedMs = 0
        segmentStart = SystemClock.elapsedRealtime()
        _state.value = RecState(RecStatus.RECORDING)
        context.startForegroundService(Intent(context, RecordingService::class.java))
        live.start()
        startTicker()
    }

    fun pause() {
        val c = capture ?: return
        if (_state.value.status != RecStatus.RECORDING) return
        c.paused = true
        live.pause()
        accumulatedMs += SystemClock.elapsedRealtime() - segmentStart
        _state.value = _state.value.copy(status = RecStatus.PAUSED, elapsedMs = accumulatedMs, level = 0f)
    }

    fun resume() {
        val c = capture ?: return
        if (_state.value.status != RecStatus.PAUSED) return
        c.paused = false
        live.resume()
        segmentStart = SystemClock.elapsedRealtime()
        _state.value = _state.value.copy(status = RecStatus.RECORDING)
    }

    /** Stops and returns the recording, or null if nothing was recorded. */
    fun stop(): Recording? {
        val c = capture ?: return null
        val heard = live.stop()
        val ok = c.close()
        capture = null
        finish()
        val duration = c.durationMs
        if (!ok || duration < 500) {
            c.file.delete()
            return null
        }
        return Recording(c.file, duration, heard)
    }

    fun discard() {
        live.stop()
        capture?.let {
            it.close()
            it.file.delete()
        }
        capture = null
        accumulatedMs = 0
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
                    _state.value = s.copy(
                        elapsedMs = accumulatedMs + SystemClock.elapsedRealtime() - segmentStart,
                        level = capture?.level ?: 0f,
                    )
                }
                delay(100)
            }
        }
    }
}

/**
 * One recording: mic -> PCM -> (AAC encoder -> MP4 file) and (live transcriber).
 * All the work runs on its own thread; the main thread only flips [paused] and
 * calls [close]. While paused, audio is read and dropped, so the file has no gap
 * (the same as MediaRecorder's pause).
 */
private class Capture private constructor(
    val file: File,
    private val mic: AudioRecord,
    private val codec: MediaCodec,
    private val muxer: MediaMuxer,
    private val live: LiveTranscriber,
) {
    @Volatile var paused = false
    @Volatile var level = 0f
    @Volatile private var running = true
    /** Audio written to the file, in bytes of PCM. */
    @Volatile private var pcmBytes = 0L
    @Volatile private var ok = false

    private var track = -1
    private var muxing = false
    private var wroteSample = false
    private val info = MediaCodec.BufferInfo()

    val durationMs: Long get() = pcmBytes / 2 * 1000 / SAMPLE_RATE

    private val thread = Thread({ loop() }, "recorder").apply { priority = Thread.MAX_PRIORITY }

    private fun loop() {
        val buf = ByteArray(CHUNK_BYTES)
        try {
            while (running) {
                val n = mic.read(buf, 0, buf.size)
                if (n <= 0) {
                    if (n < 0) Log.w(TAG, "mic read failed: $n")
                    continue
                }
                if (paused) continue
                level = peak(buf, n)
                encode(buf, n)
                live.feed(buf, n)
            }
            endOfStream()
            ok = wroteSample
        } catch (t: Throwable) {
            Log.e(TAG, "recording failed", t)
            ok = false
        } finally {
            runCatching { mic.stop() }
            mic.release()
            runCatching { codec.stop() }
            codec.release()
            if (muxing) runCatching { muxer.stop() }.onFailure { ok = false }
            runCatching { muxer.release() }
        }
    }

    /** Stops capture and finishes the file. Returns true if it holds audio. */
    fun close(): Boolean {
        running = false
        thread.join(5_000)
        return ok && !thread.isAlive
    }

    private fun encode(pcm: ByteArray, length: Int) {
        var off = 0
        while (off < length) {
            val idx = codec.dequeueInputBuffer(10_000)
            if (idx < 0) { drain(false); continue }
            val ib = codec.getInputBuffer(idx) ?: continue
            ib.clear()
            val n = minOf(ib.remaining(), length - off)
            ib.put(pcm, off, n)
            codec.queueInputBuffer(idx, 0, n, ptsUs(), 0)
            pcmBytes += n
            off += n
            drain(false)
        }
    }

    private fun endOfStream() {
        var idx = -1
        for (i in 0 until 50) {
            idx = codec.dequeueInputBuffer(10_000)
            if (idx >= 0) break
            drain(false)
        }
        if (idx < 0) return
        codec.queueInputBuffer(idx, 0, 0, ptsUs(), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        drain(true)
    }

    private fun ptsUs() = pcmBytes / 2 * 1_000_000L / SAMPLE_RATE

    /** Moves encoded audio into the file. With [eos], waits until the encoder's last frame. */
    private fun drain(eos: Boolean) {
        var waits = 0
        while (true) {
            val o = codec.dequeueOutputBuffer(info, if (eos) 10_000 else 0)
            when {
                o == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!eos || ++waits > 200) return
                }
                o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxing) {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxing = true
                    }
                }
                o >= 0 -> {
                    val ob = codec.getOutputBuffer(o)
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (ob != null && !config && info.size > 0 && muxing) {
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        muxer.writeSampleData(track, ob, info)
                        wroteSample = true
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    companion object {
        private const val TAG = "Recorder"
        const val SAMPLE_RATE = 16_000
        private const val BIT_RATE = 48_000
        /** 100 ms of 16-bit mono audio. */
        private const val CHUNK_BYTES = SAMPLE_RATE / 10 * 2

        private fun peak(pcm: ByteArray, length: Int): Float {
            var max = 0
            var i = 0
            while (i + 1 < length) {
                val s = abs((pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8))
                if (s > max) max = s
                i += 2
            }
            return (max / 32767f).coerceIn(0f, 1f)
        }

        /** Opens mic, encoder and file. Throws if any fails, leaving nothing behind. */
        @SuppressLint("MissingPermission") // the caller asks for RECORD_AUDIO first
        fun open(out: File, live: LiveTranscriber): Capture {
            var mic: AudioRecord? = null
            var codec: MediaCodec? = null
            var muxer: MediaMuxer? = null
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                )
                mic = AudioRecord(
                    MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, CHUNK_BYTES) * 4,
                )
                check(mic.state == AudioRecord.STATE_INITIALIZED) { "The microphone couldn't be opened" }

                val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, CHUNK_BYTES * 2)
                }
                codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

                codec.start()
                mic.startRecording()
                check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    "The microphone is in use by another app"
                }
                return Capture(out, mic, codec, muxer, live).also { it.thread.start() }
            } catch (t: Throwable) {
                mic?.let { runCatching { it.stop() }; it.release() }
                codec?.let { runCatching { it.stop() }; it.release() }
                muxer?.let { runCatching { it.release() } }
                out.delete()
                throw t
            }
        }
    }
}
