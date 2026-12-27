package dev.xkaper.tagalong.core.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

// Columns named "sealed" are encrypted. The other columns hold only what lists and search need:
// names, chip types and summaries such as a network name, never a password.

@Entity(tableName = "tags", indices = [Index("uid"), Index("groupId")])
data class TagRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val uid: String, val name: String, val chip: String, val mainType: String?, val summary: String,
    val words: String, val groupId: Long?, val savedAt: Long, val sealed: ByteArray,
    /** A copy kept before a change. It shares its serial number with the live entry and never follows the tag. */
    @ColumnInfo(defaultValue = "0") val kept: Boolean = false,
)

@Entity(tableName = "history", indices = [Index("at")])
data class HistoryRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val at: Long, val action: String, val uid: String, val chip: String, val name: String,
    val mainType: String?, val summary: String, val sealed: ByteArray?,
)

@Entity(tableName = "groups")
data class GroupRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String)

@Entity(tableName = "cards")
data class CardRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val title: String, val subtitle: String, val mainType: String?, val sealed: ByteArray)

@Entity(tableName = "tasks")
data class TaskRow(@PrimaryKey val id: String, val name: String, val updatedAt: Long, val sealed: ByteArray)

@Entity(tableName = "dumps")
data class DumpRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val chip: String, val bytes: Int, val savedAt: Long, val sealed: ByteArray)

@Entity(tableName = "sector_keys")
data class KeyRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val label: String, val keyB: Boolean, val sectors: String, val sealed: ByteArray)

@Entity(tableName = "tag_passwords")
data class PasswordRow(@PrimaryKey val uid: String, val sealed: ByteArray)

@Entity(tableName = "webhooks")
data class WebhookRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val at: Long, val host: String, val state: String, val tries: Int = 0, val code: Int? = null, val millis: Long? = null,
    val sealed: ByteArray,
)

/** One encrypted value per name, for work in progress such as a batch. */
@Entity(tableName = "notes")
data class NoteRow(@PrimaryKey val name: String, val sealed: ByteArray)

@Dao
interface LibraryDao {
    @Query("SELECT * FROM tags ORDER BY savedAt DESC, id DESC") fun tags(): Flow<List<TagRow>>
    @Query("SELECT * FROM tags WHERE id = :id") suspend fun tag(id: Long): TagRow?
    /** The live entry of a tag. Kept copies are never found by serial number, so nothing can write over them. */
    @Query("SELECT * FROM tags WHERE uid = :uid AND kept = 0 ORDER BY savedAt DESC LIMIT 1") suspend fun tagByUid(uid: String): TagRow?
    @Query("SELECT * FROM tags WHERE uid = :uid AND kept = 1") suspend fun keptCopies(uid: String): List<TagRow>
    @Insert suspend fun insert(tag: TagRow): Long
    @Update suspend fun update(tag: TagRow)
    @Query("DELETE FROM tags WHERE id = :id") suspend fun deleteTag(id: Long)
    @Query("UPDATE tags SET name = :name WHERE id = :id") suspend fun rename(id: Long, name: String)
    @Query("UPDATE tags SET groupId = :groupId WHERE id = :id") suspend fun move(id: Long, groupId: Long?)
    @Query("SELECT COUNT(*) FROM tags") suspend fun tagCount(): Int

    @Query("SELECT * FROM groups ORDER BY name COLLATE NOCASE") fun groups(): Flow<List<GroupRow>>
    @Insert suspend fun insert(group: GroupRow): Long
    @Update suspend fun update(group: GroupRow)
    @Query("UPDATE tags SET groupId = NULL WHERE groupId = :id") suspend fun emptyGroup(id: Long)
    @Query("DELETE FROM groups WHERE id = :id") suspend fun deleteGroup(id: Long)

    @Query("SELECT * FROM history ORDER BY at DESC, id DESC LIMIT 500") fun history(): Flow<List<HistoryRow>>
    @Query("SELECT * FROM history WHERE id = :id") suspend fun historyItem(id: Long): HistoryRow?
    @Query("SELECT * FROM history WHERE `action` = 'Read' ORDER BY at DESC, id DESC LIMIT 1") fun lastRead(): Flow<HistoryRow?>
    @Insert suspend fun insert(item: HistoryRow): Long
    @Query("DELETE FROM history WHERE id = :id") suspend fun deleteHistory(id: Long)
    @Query("DELETE FROM history") suspend fun clearHistory()
    @Query("DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY at DESC, id DESC LIMIT 500)") suspend fun trimHistory()

    @Query("SELECT * FROM cards ORDER BY id") fun cards(): Flow<List<CardRow>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(card: CardRow): Long
    @Query("DELETE FROM cards WHERE id = :id") suspend fun deleteCard(id: Long)

    @Query("SELECT * FROM tasks ORDER BY updatedAt DESC") fun tasks(): Flow<List<TaskRow>>
    @Query("SELECT * FROM tasks WHERE id = :id") suspend fun task(id: String): TaskRow?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(task: TaskRow)
    @Query("DELETE FROM tasks WHERE id = :id") suspend fun deleteTask(id: String)

    @Query("SELECT * FROM dumps ORDER BY savedAt DESC, id DESC") fun dumps(): Flow<List<DumpRow>>
    @Query("SELECT * FROM dumps WHERE id = :id") suspend fun dump(id: Long): DumpRow?
    @Insert suspend fun insert(dump: DumpRow): Long
    @Query("DELETE FROM dumps WHERE id = :id") suspend fun deleteDump(id: Long)

    @Query("SELECT * FROM sector_keys ORDER BY id") fun keys(): Flow<List<KeyRow>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(key: KeyRow): Long
    @Query("DELETE FROM sector_keys WHERE id = :id") suspend fun deleteKey(id: Long)
    @Query("SELECT * FROM tag_passwords") suspend fun passwords(): List<PasswordRow>
    @Query("SELECT * FROM tag_passwords WHERE uid = :uid") suspend fun password(uid: String): PasswordRow?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(password: PasswordRow)
    @Query("DELETE FROM tag_passwords WHERE uid = :uid") suspend fun deletePassword(uid: String)

    @Query("SELECT * FROM webhooks ORDER BY id DESC LIMIT 100") fun webhooks(): Flow<List<WebhookRow>>
    @Query("SELECT * FROM webhooks WHERE state = 'Waiting' ORDER BY id") suspend fun waitingWebhooks(): List<WebhookRow>
    @Query("SELECT * FROM webhooks WHERE id = :id") suspend fun webhook(id: Long): WebhookRow?
    @Insert suspend fun insert(hook: WebhookRow): Long
    @Update suspend fun update(hook: WebhookRow)
    @Query("DELETE FROM webhooks WHERE id = :id") suspend fun deleteWebhook(id: Long)
    @Query("DELETE FROM webhooks WHERE state != 'Waiting'") suspend fun clearFinishedWebhooks()

    @Query("SELECT * FROM notes WHERE name = :name") suspend fun note(name: String): NoteRow?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(note: NoteRow)
    @Query("DELETE FROM notes WHERE name = :name") suspend fun deleteNote(name: String)
}

@Database(
    entities = [TagRow::class, HistoryRow::class, GroupRow::class, CardRow::class, TaskRow::class, DumpRow::class, KeyRow::class, PasswordRow::class, WebhookRow::class, NoteRow::class],
    version = 2,
)
abstract class TagalongDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao

    companion object {
        /** Version 2 tells kept copies from live entries. Everything saved before is a live entry. */
        val migrations = arrayOf(object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE `tags` ADD COLUMN `kept` INTEGER NOT NULL DEFAULT 0")
        })
    }
}
