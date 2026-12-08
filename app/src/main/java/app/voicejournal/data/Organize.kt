package app.voicejournal.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "folders", indices = [Index(value = ["name"], unique = true)])
data class Folder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
)

@Entity(tableName = "tags", indices = [Index(value = ["name"], unique = true)])
data class Tag(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Stored lowercase so "Work" and "work" are one tag. */
    val name: String,
)

@Entity(
    tableName = "entry_tags",
    primaryKeys = ["entryId", "tagId"],
    foreignKeys = [
        ForeignKey(entity = Entry::class, parentColumns = ["id"], childColumns = ["entryId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Tag::class, parentColumns = ["id"], childColumns = ["tagId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index(value = ["tagId"])],
)
data class EntryTag(
    val entryId: Long,
    val tagId: Long,
)

/** One row per (entry, tag name), for building the home list. */
data class EntryTagName(
    @ColumnInfo(name = "entryId") val entryId: Long,
    @ColumnInfo(name = "name") val name: String,
)

data class TagCount(
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "count") val count: Int,
)

/** Average mood per calendar day (local time), for the mood chart. */
data class DayMood(
    @ColumnInfo(name = "day") val day: String,
    @ColumnInfo(name = "mood") val mood: Double,
)

@Dao
interface OrganizeDao {
    // Folders
    @Query("SELECT * FROM folders ORDER BY name COLLATE NOCASE")
    fun observeFolders(): Flow<List<Folder>>

    @Query("INSERT OR IGNORE INTO folders (name, createdAt) VALUES (:name, :now)")
    suspend fun insertFolder(name: String, now: Long)

    @Query("SELECT id FROM folders WHERE name = :name")
    suspend fun folderId(name: String): Long?

    @Query("UPDATE folders SET name = :name WHERE id = :id")
    suspend fun renameFolder(id: Long, name: String)

    @Query("UPDATE entries SET folderId = NULL WHERE folderId = :id")
    suspend fun clearFolder(id: Long)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun deleteFolderRow(id: Long)

    @Query("UPDATE entries SET folderId = :folderId, updatedAt = :now WHERE id = :entryId")
    suspend fun setEntryFolder(entryId: Long, folderId: Long?, now: Long)

    // Mood
    @Query("UPDATE entries SET mood = :mood, updatedAt = :now WHERE id = :entryId")
    suspend fun setMood(entryId: Long, mood: Int?, now: Long)

    @Query(
        """SELECT date(createdAt / 1000, 'unixepoch', 'localtime') AS day, AVG(mood) AS mood
           FROM entries WHERE mood IS NOT NULL GROUP BY day ORDER BY day"""
    )
    fun observeDailyMood(): Flow<List<DayMood>>

    // Tags
    @Query("SELECT * FROM tags ORDER BY name")
    fun observeTags(): Flow<List<Tag>>

    @Query("SELECT name FROM tags ORDER BY name")
    suspend fun tagNames(): List<String>

    @Query("INSERT OR IGNORE INTO tags (name) VALUES (:name)")
    suspend fun insertTag(name: String)

    @Query("SELECT id FROM tags WHERE name = :name")
    suspend fun tagId(name: String): Long?

    @Query("INSERT OR IGNORE INTO entry_tags (entryId, tagId) VALUES (:entryId, :tagId)")
    suspend fun addEntryTag(entryId: Long, tagId: Long)

    @Query("DELETE FROM entry_tags WHERE entryId = :entryId AND tagId = (SELECT id FROM tags WHERE name = :name)")
    suspend fun removeEntryTag(entryId: Long, name: String)

    @Query("DELETE FROM tags WHERE id NOT IN (SELECT tagId FROM entry_tags)")
    suspend fun deleteUnusedTags()

    @Query("SELECT t.name FROM tags t JOIN entry_tags et ON et.tagId = t.id WHERE et.entryId = :entryId ORDER BY t.name")
    fun observeEntryTags(entryId: Long): Flow<List<String>>

    @Query("SELECT et.entryId AS entryId, t.name AS name FROM entry_tags et JOIN tags t ON t.id = et.tagId")
    fun observeAllEntryTags(): Flow<List<EntryTagName>>

    /** How many entries in [from, to) carry each tag, most used first. */
    @Query(
        """SELECT t.name AS name, COUNT(*) AS count FROM entry_tags et
           JOIN tags t ON t.id = et.tagId JOIN entries e ON e.id = et.entryId
           WHERE e.createdAt >= :from AND e.createdAt < :to
           GROUP BY t.name ORDER BY count DESC, t.name LIMIT :limit"""
    )
    suspend fun topTags(from: Long, to: Long, limit: Int): List<TagCount>

    // Backup
    @Query("SELECT * FROM folders")
    suspend fun allFolders(): List<Folder>

    @Query("SELECT et.entryId AS entryId, t.name AS name FROM entry_tags et JOIN tags t ON t.id = et.tagId")
    suspend fun allEntryTagNames(): List<EntryTagName>
}
