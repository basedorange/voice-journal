package app.voicejournal.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Where a check-in came from: a random prompt, or the user tapping Check in. */
enum class CheckInSource { PROMPT, MANUAL }

/**
 * One moment's feeling. [feeling] is the most specific word picked (or typed);
 * [core], [middle] and [outer] are its place on the Feelings Wheel, null below
 * the level the user lifted at, or all null for a typed word not on the wheel.
 */
@Entity(tableName = "check_ins", indices = [Index("createdAt")])
data class CheckIn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long,
    val feeling: String,
    val core: String? = null,
    val middle: String? = null,
    val outer: String? = null,
    /** Comma-separated body places, e.g. "jaw, chest". Empty if not given. */
    val body: String = "",
    /** 0-10. */
    val intensity: Int,
    val context: String = "",
    val source: CheckInSource,
    /** The prompt this answered, for prompted check-ins. */
    val promptId: Long? = null,
)

/**
 * SCHEDULED: waiting for its time. SENT: notification shown, no answer yet.
 * ANSWERED / DECLINED ("I'm busy") / MISSED (never answered).
 */
enum class PromptStatus { SCHEDULED, SENT, ANSWERED, DECLINED, MISSED }

/** One random check-in prompt, planned ahead for a day. Kept afterwards for the response rate. */
@Entity(tableName = "check_in_prompts", indices = [Index("scheduledAt")])
data class CheckInPrompt(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scheduledAt: Long,
    val status: PromptStatus = PromptStatus.SCHEDULED,
    val sentAt: Long? = null,
    val resolvedAt: Long? = null,
)

@Dao
interface CheckInDao {
    @Query("SELECT * FROM check_ins ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<CheckIn>>

    @Query("SELECT * FROM check_ins ORDER BY createdAt")
    suspend fun all(): List<CheckIn>

    @Query("SELECT COUNT(*) FROM check_ins WHERE createdAt = :createdAt")
    suspend fun countCreatedAt(createdAt: Long): Int

    @Query("SELECT * FROM check_ins WHERE createdAt >= :from AND createdAt < :to ORDER BY createdAt")
    suspend fun between(from: Long, to: Long): List<CheckIn>

    @Insert
    suspend fun insert(c: CheckIn): Long

    @Delete
    suspend fun delete(c: CheckIn)

    /** Fixes the words of a saved check-in. Its time, intensity and prompt stay as they were. */
    @Query("UPDATE check_ins SET feeling = :feeling, core = :core, middle = :middle, outer = :outer, body = :body, context = :context WHERE id = :id")
    suspend fun updateText(id: Long, feeling: String, core: String?, middle: String?, outer: String?, body: String, context: String)

    // Prompts

    @Query("SELECT * FROM check_in_prompts ORDER BY scheduledAt")
    fun observePrompts(): Flow<List<CheckInPrompt>>

    @Query("SELECT * FROM check_in_prompts WHERE id = :id")
    suspend fun prompt(id: Long): CheckInPrompt?

    @Insert
    suspend fun insertPrompts(p: List<CheckInPrompt>)

    @Query("SELECT * FROM check_in_prompts WHERE status = 'SCHEDULED' AND scheduledAt > :after ORDER BY scheduledAt LIMIT 1")
    suspend fun nextScheduled(after: Long): CheckInPrompt?

    /**
     * Prompts in [from, to) still on record. Planning runs only after future prompts
     * were deleted, so these are the ones already sent plus any just due.
     */
    @Query("SELECT COUNT(*) FROM check_in_prompts WHERE scheduledAt >= :from AND scheduledAt < :to")
    suspend fun countPlanned(from: Long, to: Long): Int

    /** Prompts in [from, to) that reached the phone, and how many of those were answered. */
    @Query("SELECT COUNT(*) FROM check_in_prompts WHERE scheduledAt >= :from AND scheduledAt < :to AND status != 'SCHEDULED'")
    suspend fun countShown(from: Long, to: Long): Int

    @Query("SELECT COUNT(*) FROM check_in_prompts WHERE scheduledAt >= :from AND scheduledAt < :to AND status = 'ANSWERED'")
    suspend fun countAnswered(from: Long, to: Long): Int

    @Query("SELECT COUNT(*) FROM check_in_prompts WHERE scheduledAt >= :from AND scheduledAt < :to AND status = 'DECLINED'")
    suspend fun countDeclined(from: Long, to: Long): Int

    @Query("DELETE FROM check_in_prompts WHERE status = 'SCHEDULED' AND scheduledAt > :after")
    suspend fun deleteScheduledAfter(after: Long)

    /** Prompts whose time passed while the phone was off: never shown, so they don't count. */
    @Query("DELETE FROM check_in_prompts WHERE status = 'SCHEDULED' AND scheduledAt < :before")
    suspend fun deleteStale(before: Long)

    @Query("UPDATE check_in_prompts SET status = 'SENT', sentAt = :now WHERE id = :id AND status = 'SCHEDULED'")
    suspend fun markSent(id: Long, now: Long)

    /** Unanswered prompts sent before [before] become missed. */
    @Query("UPDATE check_in_prompts SET status = 'MISSED', resolvedAt = :now WHERE status = 'SENT' AND sentAt < :before")
    suspend fun markMissed(before: Long, now: Long)

    @Query("UPDATE check_in_prompts SET status = 'DECLINED', resolvedAt = :now WHERE id = :id AND status IN ('SENT', 'MISSED')")
    suspend fun markDeclined(id: Long, now: Long): Int

    @Query("UPDATE check_in_prompts SET status = 'ANSWERED', resolvedAt = :now WHERE id = :id AND status != 'DECLINED'")
    suspend fun markAnswered(id: Long, now: Long)
}
