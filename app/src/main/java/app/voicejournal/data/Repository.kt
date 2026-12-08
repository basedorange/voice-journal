package app.voicejournal.data

import android.media.MediaMetadataRetriever
import androidx.room.withTransaction
import kotlinx.coroutines.flow.first
import java.io.File

class Repository(private val db: JournalDb, private val settings: Settings) {
    private val dao get() = db.entries()
    private val org get() = db.organize()

    // Folders
    val folders = org.observeFolders()

    /** Creates the folder if needed and returns its id. */
    suspend fun createFolder(name: String): Long? {
        val n = name.trim().ifBlank { return null }
        org.insertFolder(n, System.currentTimeMillis())
        return org.folderId(n)
    }
    /** Renames a folder. Returns false if another folder already has that name. */
    suspend fun renameFolder(id: Long, name: String): Boolean {
        val n = name.trim().ifBlank { return true }
        val existing = org.folderId(n)
        if (existing != null && existing != id) return false
        org.renameFolder(id, n)
        return true
    }
    suspend fun deleteFolder(id: Long) = db.withTransaction { org.clearFolder(id); org.deleteFolderRow(id) }
    suspend fun setFolder(entryId: Long, folderId: Long?) = org.setEntryFolder(entryId, folderId, System.currentTimeMillis())

    // Mood
    suspend fun setMood(entryId: Long, mood: Int?) = org.setMood(entryId, mood, System.currentTimeMillis())
    val dailyMood = org.observeDailyMood()

    // Tags
    val allTags = org.observeTags()
    val allEntryTags = org.observeAllEntryTags()
    fun entryTags(entryId: Long) = org.observeEntryTags(entryId)
    suspend fun tagNames() = org.tagNames()

    suspend fun addTag(entryId: Long, name: String) {
        val n = normalizeTag(name) ?: return
        org.insertTag(n)
        org.tagId(n)?.let { org.addEntryTag(entryId, it) }
    }

    suspend fun removeTag(entryId: Long, name: String) {
        org.removeEntryTag(entryId, name)
        org.deleteUnusedTags()
    }

    val entries = dao.observeAll()
    fun entry(id: Long) = dao.observe(id)
    suspend fun get(id: Long) = dao.get(id)

    suspend fun createVoiceEntry(audio: File, durationMs: Long, createdAt: Long = System.currentTimeMillis()): Long {
        val number = dao.maxNumber() + 1
        return dao.insert(
            Entry(
                number = number,
                title = settings.defaultTitle(number),
                createdAt = createdAt,
                audioPath = audio.absolutePath,
                durationMs = durationMs,
                transcriptStatus = TranscriptStatus.PENDING,
            )
        )
    }

    suspend fun createTypedEntry(): Long {
        val number = dao.maxNumber() + 1
        return dao.insert(
            Entry(
                number = number,
                title = settings.defaultTitle(number),
                createdAt = System.currentTimeMillis(),
            )
        )
    }

    suspend fun update(entry: Entry) = dao.update(entry.copy(updatedAt = System.currentTimeMillis()))

    suspend fun updateTitle(id: Long, title: String) = dao.updateTitle(id, title, System.currentTimeMillis())
    suspend fun updateText(id: Long, text: String) = dao.updateText(id, text, System.currentTimeMillis())
    suspend fun setTranscriptStatus(id: Long, status: TranscriptStatus, error: String? = null) =
        dao.setTranscriptStatus(id, status.name, error, System.currentTimeMillis())
    suspend fun appendTranscript(id: Long, transcript: String) =
        dao.appendTranscript(id, transcript, System.currentTimeMillis())

    /** Deletes a typed entry the user opened but never wrote in, so it doesn't clutter the list. */
    suspend fun deleteIfBlankTyped(id: Long) {
        val e = dao.get(id) ?: return
        if (e.audioPath == null && e.text.isBlank() && e.mood == null && e.folderId == null &&
            e.title == settings.defaultTitle(e.number) && org.observeEntryTags(id).first().isEmpty()
        ) { dao.delete(e); org.deleteUnusedTags() }
    }

    suspend fun delete(entry: Entry) {
        entry.audioPath?.let { File(it).delete() }
        dao.delete(entry)
        org.deleteUnusedTags()
    }

    /**
     * Turns any recording on disk that has no entry (e.g. the app closed while
     * saving) into an entry. Returns the new entry ids.
     */
    suspend fun recoverOrphanedRecordings(audioDir: File, olderThan: Long = Long.MAX_VALUE): List<Long> {
        val known = dao.audioPaths().toSet()
        val orphans = audioDir.listFiles { f -> f.extension == "m4a" }.orEmpty()
            .filter { it.absolutePath !in known && it.lastModified() < olderThan }
            .sortedBy { it.lastModified() }
        return orphans.mapNotNull { f ->
            val duration = durationOf(f)
            when {
                duration >= 500 -> createVoiceEntry(f, duration, f.lastModified())
                // A recording cut off by the app dying has no MP4 index, so its
                // duration reads as 0 even though the audio is on disk. Keep it
                // as an entry (estimating length from size) rather than delete it.
                f.length() >= MIN_AUDIO_BYTES ->
                    createVoiceEntry(f, f.length() * 8_000 / BITRATE, f.lastModified())
                else -> { f.delete(); null }
            }
        }
    }

    private fun durationOf(f: File): Long = runCatching {
        MediaMetadataRetriever().use {
            it.setDataSource(f.absolutePath)
            it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L
        }
    }.getOrDefault(0L)

    suspend fun unfinishedTranscripts() = dao.unfinishedTranscripts()

    suspend fun countSince(since: Long) = dao.countSince(since)

    companion object {
        /** Lowercase, single-spaced, no leading '#'. Null if nothing is left. */
        fun normalizeTag(raw: String): String? =
            raw.trim().removePrefix("#").trim().lowercase().replace(Regex("\\s+"), " ").take(30).ifBlank { null }

        /** Recorder bitrate in bits/s, used to estimate length of damaged files. */
        private const val BITRATE = 48_000L
        /** Under about half a second of audio: an empty or aborted file. */
        private const val MIN_AUDIO_BYTES = 4_096L
    }
}
