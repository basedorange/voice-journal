package app.voicejournal.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface EntryDao {
    @Query("SELECT * FROM entries ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<Entry>>

    @Query("SELECT * FROM entries WHERE id = :id")
    fun observe(id: Long): Flow<Entry?>

    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun get(id: Long): Entry?

    @Query("SELECT COALESCE(MAX(number), 0) FROM entries")
    suspend fun maxNumber(): Int

    @Query("SELECT * FROM entries WHERE transcriptStatus IN ('PENDING', 'RUNNING') ORDER BY id")
    suspend fun unfinishedTranscripts(): List<Entry>

    @Query("SELECT audioPath FROM entries WHERE audioPath IS NOT NULL")
    suspend fun audioPaths(): List<String>

    @Query("SELECT * FROM entries ORDER BY createdAt")
    suspend fun all(): List<Entry>

    @Query("SELECT COUNT(*) FROM entries WHERE createdAt = :createdAt")
    suspend fun countCreatedAt(createdAt: Long): Int

    @Query("SELECT COUNT(*) FROM entries WHERE createdAt >= :since")
    suspend fun countSince(since: Long): Int

    @Query("SELECT * FROM entries WHERE createdAt >= :from AND createdAt < :to ORDER BY createdAt")
    suspend fun between(from: Long, to: Long): List<Entry>

    @Insert
    suspend fun insert(entry: Entry): Long

    @Update
    suspend fun update(entry: Entry)

    @Delete
    suspend fun delete(entry: Entry)

    // Narrow writes. The editor and the transcriber change different columns at
    // the same time; whole-row updates from stale copies would undo each other.

    @Query("UPDATE entries SET title = :title, updatedAt = :now WHERE id = :id")
    suspend fun updateTitle(id: Long, title: String, now: Long)

    @Query("UPDATE entries SET text = :text, updatedAt = :now WHERE id = :id")
    suspend fun updateText(id: Long, text: String, now: Long)

    @Query("UPDATE entries SET transcriptStatus = :status, transcriptError = :error, updatedAt = :now WHERE id = :id")
    suspend fun setTranscriptStatus(id: Long, status: String, error: String?, now: Long)

    /** Appends the transcript to whatever text is there, in one statement. */
    @Query(
        """UPDATE entries SET
            text = CASE WHEN trim(text) = '' THEN :transcript
                        ELSE rtrim(text, ' ' || char(9) || char(10) || char(13)) || char(10) || char(10) || :transcript END,
            transcriptStatus = 'DONE', transcriptError = NULL, updatedAt = :now
           WHERE id = :id"""
    )
    suspend fun appendTranscript(id: Long, transcript: String, now: Long)
}
