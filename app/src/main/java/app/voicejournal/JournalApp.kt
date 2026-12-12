package app.voicejournal

import android.app.Application
import android.util.Log
import app.voicejournal.audio.Recorder
import app.voicejournal.data.Backup
import app.voicejournal.data.JournalDb
import app.voicejournal.data.Repository
import app.voicejournal.data.Settings
import app.voicejournal.data.TranscriptStatus
import app.voicejournal.transcribe.Transcriber
import app.voicejournal.transcribe.TranscriptionService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

class JournalApp : Application() {
    /**
     * Background work (saves, tags, transcription). A failure here is logged, not
     * rethrown: an uncaught error would kill the process, and with it any recording
     * in progress.
     */
    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            CoroutineExceptionHandler { _, t -> Log.e("VoiceJournal", "Background task failed", t) }
    )
    lateinit var settings: Settings
    lateinit var repo: Repository
    lateinit var recorder: Recorder
    lateinit var backup: Backup
    lateinit var db: JournalDb
    lateinit var whisper: app.voicejournal.transcribe.Whisper

    /**
     * A check-in the app was asked to open (from a prompt, the icon shortcut, or
     * a button). Null prompt id means a manual check-in. The UI clears it once shown.
     */
    val checkInRequest = MutableStateFlow<CheckInRequest?>(null)

    /** The widget or Record shortcut asked to start recording. The UI clears it once handled. */
    val recordRequest = MutableStateFlow(false)

    /** The weekly-review notification asked to open that week (its Monday). */
    val reviewRequest = MutableStateFlow<java.time.LocalDate?>(null)

    /** The update notification asked to open Settings. */
    val settingsRequest = MutableStateFlow(false)

    /**
     * App-lock state for this run of the app. Deliberately not saved anywhere:
     * a fresh process always starts locked when the lock is on.
     */
    @Volatile var unlocked = false
    /** When the app last left the screen (elapsedRealtime), 0 while visible. */
    @Volatile var backgroundedAt = 0L

    /** Live status text per entry id while transcribing (e.g. "Downloading speech model…"). */
    private val _transcribeStatus = MutableStateFlow<Map<Long, String>>(emptyMap())
    val transcribeStatus: StateFlow<Map<Long, String>> = _transcribeStatus
    private val transcribeLock = Mutex()

    /** Entries queued or running. While above zero, TranscriptionService keeps the app alive. */
    private val _transcribeQueue = MutableStateFlow(0)
    val transcribeQueue: StateFlow<Int> = _transcribeQueue

    /** Called when the app comes to the screen: Android may have refused the service while in the background. */
    fun keepTranscribing() {
        if (_transcribeQueue.value > 0) TranscriptionService.start(this)
    }

    /**
     * Text heard live while recording, per entry id, until the full pass over the
     * file replaces it. Kept in memory only: if the app closes, the full pass
     * still runs on the next launch.
     */
    private val _liveDrafts = MutableStateFlow<Map<Long, String>>(emptyMap())
    val liveDrafts: StateFlow<Map<Long, String>> = _liveDrafts

    /** Saves a finished recording and starts its full transcription. */
    suspend fun saveRecording(r: app.voicejournal.audio.Recording): Long {
        val id = repo.createVoiceEntry(r.file, r.durationMs)
        if (r.liveText.isNotBlank()) _liveDrafts.value = _liveDrafts.value + (id to r.liveText)
        transcribe(id)
        return id
    }

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        unlocked = !settings.lockOn.value
        db = JournalDb.create(this)
        repo = Repository(db, settings)
        backup = Backup(this, db)
        recorder = Recorder(this, scope)
        whisper = app.voicejournal.transcribe.Whisper(this)
        // Finish tracking a model download that was running when the app closed.
        scope.launch { whisper.watch() }
        // Re-arm the daily reminder in case the alarm was lost (e.g. force-stop).
        app.voicejournal.reminder.Reminder.sync(this)
        app.voicejournal.review.WeeklyReview.sync(this)
        app.voicejournal.update.UpdateNotifier.sync(this)
        scope.launch { app.voicejournal.checkin.CheckIns.sync(this@JournalApp) }
        // Resume transcriptions interrupted by the app closing.
        val startedAt = System.currentTimeMillis()
        scope.launch {
            backup.cleanUpInterruptedRestore()
            // Only files from before this launch: a newer one is being recorded right now.
            repo.recoverOrphanedRecordings(File(filesDir, "audio"), olderThan = startedAt)
            repo.unfinishedTranscripts().forEach { transcribe(it.id) }
        }
    }

    /** Entry ids queued or running, so one entry is never transcribed (and appended) twice. */
    private val queued = java.util.Collections.synchronizedSet(mutableSetOf<Long>())

    fun transcribe(id: Long) {
        if (!queued.add(id)) return
        _transcribeQueue.update { it + 1 }
        TranscriptionService.start(this)
        scope.launch {
            try {
                // Show "waiting" straight away: another entry may hold the queue for minutes.
                val e = repo.get(id)
                if (e?.audioPath != null && e.transcriptStatus == TranscriptStatus.FAILED) {
                    repo.setTranscriptStatus(id, TranscriptStatus.PENDING)
                }
                transcribeLock.withLock { runTranscription(id) }
            } finally {
                queued.remove(id)
                _transcribeQueue.update { it - 1 }
            }
        }
    }

    /** Starts any transcriptions still waiting, e.g. after a restore. */
    fun transcribePending() {
        scope.launch { repo.unfinishedTranscripts().forEach { transcribe(it.id) } }
    }

    private suspend fun runTranscription(id: Long) {
        val entry = repo.get(id) ?: return
        if (entry.transcriptStatus == TranscriptStatus.DONE) return
        val path = entry.audioPath ?: return
        repo.setTranscriptStatus(id, TranscriptStatus.RUNNING)
        setStatus(id, "Transcribing…")
        try {
            // A recognizer that never answers would hold the queue, and keep this
            // entry's text locked, forever. Generous: two model downloads plus the audio.
            val limit = 25 * 60_000L + 3 * entry.durationMs
            val text = withTimeoutOrNull(limit) { transcribeFile(id, File(path)) { setStatus(id, it) } }
            val live = _liveDrafts.value[id]
            if (text.isNullOrBlank() && !live.isNullOrBlank()) {
                // The full pass found nothing usable; the live text beats an empty entry.
                repo.appendTranscript(id, live)
            } else if (text == null) {
                repo.setTranscriptStatus(id, TranscriptStatus.FAILED, "Transcription took too long and was stopped. Tap Try again.")
            } else if (text.isBlank()) {
                repo.setTranscriptStatus(id, TranscriptStatus.FAILED, "No speech was recognised in this recording.")
            } else {
                // Appends in one SQL statement, so text typed meanwhile is kept.
                repo.appendTranscript(id, text)
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            val live = _liveDrafts.value[id]
            if (!live.isNullOrBlank()) repo.appendTranscript(id, live)
            else repo.setTranscriptStatus(id, TranscriptStatus.FAILED, t.message ?: t.javaClass.simpleName)
        } finally {
            _transcribeStatus.update { it - id }
            _liveDrafts.update { it - id }
        }
    }

    /** Whisper when its model is downloaded (better), else Google's on-device recognizer. */
    private suspend fun transcribeFile(id: Long, audio: File, onStatus: (String) -> Unit): String {
        // An entry whose Whisper pass was cut off twice (the app was killed, or
        // whisper crashed it) goes to the built-in recognizer, so it can't block
        // every later entry.
        if (whisper.isReady() && whisper.attempts(id) < MAX_WHISPER_ATTEMPTS) {
            whisper.countAttempt(id)
            try {
                val text = whisper.transcribe(audio, onStatus)
                if (text.isNotBlank()) return text
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Log.w("VoiceJournal", "Whisper failed; using the built-in recognizer", t)
            } finally {
                whisper.clearAttempts(id)
            }
        }
        return Transcriber.transcribe(audio, onStatus)
    }

    private fun setStatus(id: Long, s: String) {
        _transcribeStatus.update { it + (id to s) }
    }

    private companion object {
        const val MAX_WHISPER_ATTEMPTS = 2
    }
}

/** Open the check-in form. [promptId] is the random prompt it answers, if any. */
data class CheckInRequest(val promptId: Long?)
