package app.voicejournal.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

sealed interface BackupState {
    data object Idle : BackupState
    data class Working(val message: String) : BackupState
    data class Done(val message: String) : BackupState
    data class Failed(val message: String) : BackupState
}

/**
 * Writes everything (entries, transcripts, audio, mood, folders, tags) into one
 * .zip the user saves wherever they like, normally Google Drive through the
 * system file picker. Restore merges a backup in and never deletes or
 * overwrites what's already on the phone.
 */
class Backup(private val context: Context, private val db: JournalDb) {
    private val prefs = context.getSharedPreferences("backup", Context.MODE_PRIVATE)
    private val audioDir get() = File(context.filesDir, "audio").apply { mkdirs() }

    private val _state = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = _state

    private val _lastBackupAt = MutableStateFlow(prefs.getLong("lastBackupAt", 0L))
    /** Epoch millis of the last successful backup, 0 if never. */
    val lastBackupAt: StateFlow<Long> = _lastBackupAt

    fun clearStatus() { _state.value = BackupState.Idle }

    suspend fun backUp(target: Uri) = withContext(Dispatchers.IO) {
        if (_state.value is BackupState.Working) return@withContext
        _state.value = BackupState.Working("Preparing backup…")
        runCatching {
            val entries = db.entries().all()
            val folders = db.organize().allFolders()
            val folderName = folders.associate { it.id to it.name }
            val tags = db.organize().allEntryTagNames().groupBy({ it.entryId }, { it.name })
            val checkIns = db.checkIns().all()

            val manifest = JSONObject()
                .put("format", FORMAT)
                .put("version", VERSION)
                .put("exportedAt", System.currentTimeMillis())
                .put("folders", JSONArray(folders.map { JSONObject().put("name", it.name).put("createdAt", it.createdAt) }))
                .put("entries", JSONArray(entries.map { e ->
                    val audio = e.audioPath?.let(::File)?.takeIf { it.exists() }
                    JSONObject()
                        .put("number", e.number)
                        .put("title", e.title)
                        .put("createdAt", e.createdAt)
                        .put("updatedAt", e.updatedAt)
                        .put("audio", audio?.let { "audio/${it.name}" } ?: JSONObject.NULL)
                        .put("durationMs", e.durationMs)
                        .put("text", e.text)
                        .put("transcriptStatus", e.transcriptStatus.name)
                        .put("mood", e.mood ?: JSONObject.NULL)
                        .put("folder", e.folderId?.let(folderName::get) ?: JSONObject.NULL)
                        .put("tags", JSONArray(tags[e.id].orEmpty()))
                }))
                .put("checkIns", JSONArray(checkIns.map { c ->
                    JSONObject()
                        .put("createdAt", c.createdAt)
                        .put("feeling", c.feeling)
                        .put("core", c.core ?: JSONObject.NULL)
                        .put("middle", c.middle ?: JSONObject.NULL)
                        .put("outer", c.outer ?: JSONObject.NULL)
                        .put("body", c.body)
                        .put("intensity", c.intensity)
                        .put("context", c.context)
                        .put("source", c.source.name)
                }))

            val out = context.contentResolver.openOutputStream(target, "w")
                ?: error("Couldn't open the backup file for writing")
            ZipOutputStream(out.buffered()).use { zip ->
                zip.putNextEntry(ZipEntry(MANIFEST))
                zip.write(manifest.toString(2).toByteArray())
                zip.closeEntry()
                val withAudio = entries.mapNotNull { it.audioPath?.let(::File)?.takeIf(File::exists) }
                withAudio.forEachIndexed { i, f ->
                    _state.value = BackupState.Working("Saving recordings… ${i + 1} of ${withAudio.size}")
                    zip.putNextEntry(ZipEntry("audio/${f.name}"))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            entries.size
        }.onSuccess { n ->
            val now = System.currentTimeMillis()
            prefs.edit().putLong("lastBackupAt", now).apply()
            _lastBackupAt.value = now
            _state.value = BackupState.Done("Backed up $n ${if (n == 1) "entry" else "entries"}.")
        }.onFailure {
            // Don't leave half a zip behind that looks like a real backup.
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) }
            _state.value = BackupState.Failed("Backup failed: ${it.message ?: it.javaClass.simpleName}")
        }
    }

    /**
     * Lists audio a restore has copied in but not yet committed. If the app dies
     * mid-restore the database rolls back but the files stay, and the next launch
     * would turn them into stray entries; [cleanUpInterruptedRestore] removes them.
     */
    private val restoreMarker get() = File(context.filesDir, "restore-in-progress")

    suspend fun cleanUpInterruptedRestore() = withContext(Dispatchers.IO) {
        val marker = restoreMarker
        if (!marker.exists()) return@withContext
        runCatching {
            val known = db.entries().audioPaths().toSet()
            marker.readLines().filter { it.isNotBlank() && it !in known }.forEach { File(it).delete() }
        }
        marker.delete()
    }

    suspend fun restore(source: Uri) = withContext(Dispatchers.IO) {
        if (_state.value is BackupState.Working) return@withContext
        _state.value = BackupState.Working("Reading backup…")
        val staging = File(context.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
        // Audio copied in so far. If the restore fails these must go, or the next
        // launch would turn them into stray entries as "orphaned" recordings.
        val copied = mutableListOf<File>()
        runCatching {
            var manifestText: String? = null
            val input = context.contentResolver.openInputStream(source) ?: error("Couldn't open that file")
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val ze = zip.nextEntry ?: break
                    when {
                        ze.name == MANIFEST -> manifestText = zip.readBytes().decodeToString()
                        ze.name.startsWith("audio/") && !ze.isDirectory -> {
                            // Only plain file names; never let a zip path escape the folder.
                            val name = File(ze.name).name
                            if (name.isNotBlank()) File(staging, name).outputStream().use { zip.copyTo(it) }
                        }
                    }
                    zip.closeEntry()
                }
            }
            val manifest = JSONObject(manifestText ?: error("This isn't a Voice Journal backup"))
            require(manifest.optString("format") == FORMAT) { "This isn't a Voice Journal backup" }
            require(manifest.optInt("version") <= VERSION) { "This backup is from a newer version of the app. Update first." }

            _state.value = BackupState.Working("Restoring entries…")
            var added = 0
            var skipped = 0
            var missingAudio = 0
            val folders = manifest.optJSONArray("folders") ?: JSONArray()
            val entries = manifest.optJSONArray("entries") ?: JSONArray()
            val checkIns = manifest.optJSONArray("checkIns") ?: JSONArray()
            var checkInsAdded = 0
            db.withTransaction {
                val ck = db.checkIns()
                for (i in 0 until checkIns.length()) {
                    val c = checkIns.getJSONObject(i)
                    val createdAt = c.getLong("createdAt")
                    if (ck.countCreatedAt(createdAt) > 0) continue
                    ck.insert(
                        CheckIn(
                            createdAt = createdAt,
                            feeling = c.getString("feeling"),
                            core = c.optStringOrNull("core"),
                            middle = c.optStringOrNull("middle"),
                            outer = c.optStringOrNull("outer"),
                            body = c.optString("body", ""),
                            intensity = c.optInt("intensity", 0).coerceIn(0, 10),
                            context = c.optString("context", ""),
                            source = runCatching { CheckInSource.valueOf(c.optString("source")) }.getOrDefault(CheckInSource.MANUAL),
                        )
                    )
                    checkInsAdded++
                }
                val org = db.organize()
                val dao = db.entries()
                for (i in 0 until folders.length()) {
                    val f = folders.getJSONObject(i)
                    org.insertFolder(f.getString("name"), f.optLong("createdAt", System.currentTimeMillis()))
                }
                for (i in 0 until entries.length()) {
                    val e = entries.getJSONObject(i)
                    val createdAt = e.getLong("createdAt")
                    // Same creation time means it's the same entry: keep the phone's copy.
                    if (dao.countCreatedAt(createdAt) > 0) { skipped++; continue }

                    val audioPath = e.optStringOrNull("audio")?.let { rel ->
                        val staged = File(staging, File(rel).name)
                        if (!staged.exists()) { missingAudio++; null } else {
                            var dest = File(audioDir, staged.name)
                            if (dest.exists()) dest = File(audioDir, "restored_${createdAt}_${staged.name}")
                            restoreMarker.appendText(dest.absolutePath + "\n")
                            staged.copyTo(dest, overwrite = false)
                            copied += dest
                            dest.absolutePath
                        }
                    }
                    val status = runCatching { TranscriptStatus.valueOf(e.optString("transcriptStatus")) }
                        .getOrDefault(TranscriptStatus.NONE)
                        .let { if (it == TranscriptStatus.RUNNING) TranscriptStatus.PENDING else it }
                        .let { if (audioPath == null && it == TranscriptStatus.PENDING) TranscriptStatus.NONE else it }
                    val folderId = e.optStringOrNull("folder")?.let { org.folderId(it) }
                    val id = dao.insert(
                        Entry(
                            number = e.optInt("number", dao.maxNumber() + 1),
                            title = e.getString("title"),
                            createdAt = createdAt,
                            updatedAt = e.optLong("updatedAt", createdAt),
                            audioPath = audioPath,
                            durationMs = e.optLong("durationMs", 0),
                            text = e.optString("text", ""),
                            transcriptStatus = status,
                            mood = if (e.isNull("mood")) null else e.optInt("mood").takeIf { it in 1..10 },
                            folderId = folderId,
                        )
                    )
                    val tags = e.optJSONArray("tags") ?: JSONArray()
                    for (t in 0 until tags.length()) {
                        val name = Repository.normalizeTag(tags.getString(t)) ?: continue
                        org.insertTag(name)
                        org.tagId(name)?.let { org.addEntryTag(id, it) }
                    }
                    added++
                }
            }
            listOf(added, skipped, missingAudio, checkInsAdded)
        }.onSuccess { (added, skipped, missingAudio, checkInsAdded) ->
            restoreMarker.delete()
            _state.value = BackupState.Done(
                buildString {
                    append("Restored $added ${if (added == 1) "entry" else "entries"}.")
                    if (checkInsAdded > 0) append(" Added $checkInsAdded ${if (checkInsAdded == 1) "check-in" else "check-ins"}.")
                    if (skipped > 0) append(" $skipped already on this phone were kept as they are.")
                    if (missingAudio > 0) append(
                        " $missingAudio ${if (missingAudio == 1) "recording was" else "recordings were"} missing from the backup; " +
                            "${if (missingAudio == 1) "that entry has" else "those entries have"} text only."
                    )
                }
            )
        }.onFailure {
            copied.forEach(File::delete)
            restoreMarker.delete()
            _state.value = BackupState.Failed("Restore failed: ${it.message ?: it.javaClass.simpleName}")
        }
        staging.deleteRecursively()
    }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    companion object {
        const val FORMAT = "voice-journal-backup"
        const val VERSION = 2
        const val MANIFEST = "manifest.json"
    }
}
