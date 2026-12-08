package app.voicejournal.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Entry::class, Folder::class, Tag::class, EntryTag::class, CheckIn::class, CheckInPrompt::class],
    version = 3,
    exportSchema = true,
)
abstract class JournalDb : RoomDatabase() {
    abstract fun entries(): EntryDao
    abstract fun organize(): OrganizeDao
    abstract fun checkIns(): CheckInDao

    companion object {
        fun create(context: Context): JournalDb =
            Room.databaseBuilder(context, JournalDb::class.java, "journal.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()

        /** Adds folders and tags. Entries already had mood and folderId columns. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `folders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_folders_name` ON `folders` (`name`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `tags` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL)"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_name` ON `tags` (`name`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `entry_tags` (`entryId` INTEGER NOT NULL, `tagId` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`entryId`, `tagId`), " +
                        "FOREIGN KEY(`entryId`) REFERENCES `entries`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                        "FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_entry_tags_tagId` ON `entry_tags` (`tagId`)")
            }
        }
    
        /** Adds emotional check-ins and their random prompts. Nothing existing changes. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `check_ins` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, `feeling` TEXT NOT NULL, `core` TEXT, `middle` TEXT, `outer` TEXT, " +
                        "`body` TEXT NOT NULL, `intensity` INTEGER NOT NULL, `context` TEXT NOT NULL, " +
                        "`source` TEXT NOT NULL, `promptId` INTEGER)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_check_ins_createdAt` ON `check_ins` (`createdAt`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `check_in_prompts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`scheduledAt` INTEGER NOT NULL, `status` TEXT NOT NULL, `sentAt` INTEGER, `resolvedAt` INTEGER)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_check_in_prompts_scheduledAt` ON `check_in_prompts` (`scheduledAt`)")
            }
        }
    }
}
