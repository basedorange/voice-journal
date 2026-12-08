package app.voicejournal.data

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class TranscriptStatus { NONE, PENDING, RUNNING, DONE, FAILED }

@Entity(tableName = "entries")
data class Entry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Sequential entry number, used in the default title. */
    val number: Int,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long = createdAt,
    /** Absolute path to the audio file; null for typed entries. */
    val audioPath: String? = null,
    val durationMs: Long = 0,
    val text: String = "",
    val transcriptStatus: TranscriptStatus = TranscriptStatus.NONE,
    val transcriptError: String? = null,
    /** Mood 1-10, set after saving. Null until rated. */
    val mood: Int? = null,
    val folderId: Long? = null,
)
