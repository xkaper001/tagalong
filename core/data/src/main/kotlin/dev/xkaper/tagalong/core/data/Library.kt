package dev.xkaper.tagalong.core.data

import dev.xkaper.tagalong.core.chips.TagDump
import dev.xkaper.tagalong.core.chips.ChipModel
import dev.xkaper.tagalong.core.chips.DumpFormat
import dev.xkaper.tagalong.core.chips.Dumps
import dev.xkaper.tagalong.core.ndef.NdefCodec
import dev.xkaper.tagalong.core.ndef.NdefFormatException
import dev.xkaper.tagalong.core.ndef.NdefRecord
import dev.xkaper.tagalong.core.ndef.RecordCodec
import dev.xkaper.tagalong.core.ndef.RecordType
import dev.xkaper.tagalong.core.ndef.toHex
import dev.xkaper.tagalong.core.nfc.StoredSnapshot
import dev.xkaper.tagalong.core.nfc.TagSnapshot
import dev.xkaper.tagalong.core.tasks.TaskDef
import dev.xkaper.tagalong.core.tasks.TaskJson
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

data class SavedTag(val id: Long, val uid: String, val name: String, val chip: ChipModel, val mainType: RecordType?, val summary: String, val words: String, val groupId: Long?, val savedAt: Long, /** A copy kept before a change, not the live entry of its tag. */ val kept: Boolean = false)
data class TagGroup(val id: Long, val name: String, val count: Int)
enum class HistoryAction { Read, Write, Copy, Erase, Format, Wipe, Restore, Edit, Password, Unlock, Lock, Shared }
data class HistoryItem(val id: Long, val at: Long, val action: HistoryAction, val uid: String, val name: String, val chip: ChipModel, val mainType: RecordType?, val summary: String, val hasContent: Boolean)
data class ShareCard(val id: Long, val title: String, val subtitle: String, val mainType: RecordType?, val records: List<NdefRecord>)
data class SavedDump(val id: Long, val name: String, val chip: ChipModel, val bytes: Int, val savedAt: Long)

/** The record that best says what a tag is for: a task, then a contact or network, then whatever comes first. */
fun mainRecord(records: List<NdefRecord>): Pair<RecordType, String>? {
    val drafts = records.mapNotNull(RecordCodec::decode)
    val order = listOf(RecordType.Task, RecordType.Contact, RecordType.Wifi)
    val best = order.firstNotNullOfOrNull { t -> drafts.firstOrNull { it.type == t } } ?: drafts.firstOrNull() ?: return null
    return best.type to RecordCodec.summary(best)
}

private fun chipOf(name: String) = ChipModel.entries.firstOrNull { it.name == name } ?: ChipModel.Unknown
private fun typeOf(name: String?) = RecordType.entries.firstOrNull { it.name == name }

/** Saved tags, history, groups, share cards, dumps and tasks. */
class Library(private val dao: LibraryDao, private val vault: Vault, private val io: CoroutineDispatcher = Dispatchers.IO, private val now: () -> Long = System::currentTimeMillis) {
    private val json = Json { ignoreUnknownKeys = true }

    val tags: Flow<List<SavedTag>> = dao.tags().map { l -> l.map(::saved) }
    val groups: Flow<List<TagGroup>> = combine(dao.groups(), dao.tags()) { g, t -> g.map { row -> TagGroup(row.id, row.name, t.count { it.groupId == row.id }) } }
    val history: Flow<List<HistoryItem>> = dao.history().map { l -> l.map(::item) }
    val lastRead: Flow<HistoryItem?> = dao.lastRead().map { it?.let(::item) }
    val cards: Flow<List<ShareCard>> = dao.cards().map { l -> l.mapNotNull(::card) }.flowOn(io)
    val tasks: Flow<List<TaskDef>> = dao.tasks().map { l -> l.mapNotNull { r -> vault.openText(r.sealed)?.let(TaskJson::decode) } }.flowOn(io)
    val dumps: Flow<List<SavedDump>> = dao.dumps().map { l -> l.map { SavedDump(it.id, it.name, chipOf(it.chip), it.bytes, it.savedAt) } }

    private fun saved(r: TagRow) = SavedTag(r.id, r.uid, r.name, chipOf(r.chip), typeOf(r.mainType), r.summary, r.words, r.groupId, r.savedAt, r.kept)
    private fun item(r: HistoryRow) = HistoryItem(r.id, r.at, HistoryAction.entries.firstOrNull { it.name == r.action } ?: HistoryAction.Read, r.uid, r.name, chipOf(r.chip), typeOf(r.mainType), r.summary, r.sealed != null)
    private fun card(r: CardRow): ShareCard? {
        val records = try { vault.open(r.sealed)?.let(NdefCodec::parse) } catch (_: NdefFormatException) { null } ?: return null
        return ShareCard(r.id, r.title, r.subtitle, typeOf(r.mainType), records)
    }

    private fun seal(s: TagSnapshot) = vault.sealText(json.encodeToString(StoredSnapshot.serializer(), s.store()))
    private fun open(b: ByteArray): TagSnapshot? = vault.openText(b)?.let { runCatching { json.decodeFromString(StoredSnapshot.serializer(), it).restore() }.getOrNull() }

    /** Saves a tag. A tag with the same serial is updated and keeps its name and group. */
    suspend fun save(snapshot: TagSnapshot, name: String? = null, groupId: Long? = null): Long = withContext(io) {
        val old = dao.tagByUid(snapshot.uid.toHex())
        val row = row(snapshot, name ?: old?.name, groupId ?: old?.groupId).copy(id = old?.id ?: 0)
        if (old == null) dao.insert(row) else { dao.update(row); old.id }
    }

    private fun row(s: TagSnapshot, name: String?, groupId: Long?): TagRow {
        val main = mainRecord(s.records)
        return TagRow(
            0, s.uid.toHex(), name ?: main?.second?.take(60)?.ifBlank { null } ?: s.chip.label, s.chip.name, main?.first?.name, main?.second.orEmpty().take(200),
            s.records.mapNotNull(RecordCodec::decode).joinToString("\n") { RecordCodec.summary(it) }.take(2000), groupId, now(), seal(s),
        )
    }

    /**
     * Keeps what is on a tag before something replaces it: its memory as a dump, or its records as a tag of their own.
     * Later reads and changes of the tag never touch the copy. False when there is nothing that can be kept.
     */
    suspend fun keepCopy(snapshot: TagSnapshot, name: String): Boolean {
        val dump = snapshot.dump
        if (dump != null) saveDump(name, dump) else if (snapshot.records.isNotEmpty()) addKept(snapshot, name) else return false
        return true
    }

    /** Adds a kept copy, always as a new entry. */
    suspend fun addKept(snapshot: TagSnapshot, name: String, groupId: Long? = null): Long = withContext(io) { dao.insert(row(snapshot, name.take(80), groupId).copy(kept = true)) }

    suspend fun load(id: Long): TagSnapshot? = withContext(io) { dao.tag(id)?.let { open(it.sealed) } }
    suspend fun tag(id: Long): SavedTag? = dao.tag(id)?.let(::saved)
    suspend fun tagFor(uid: ByteArray): SavedTag? = dao.tagByUid(uid.toHex())?.let(::saved)
    suspend fun rename(id: Long, name: String) = dao.rename(id, name.trim().take(80))
    suspend fun move(id: Long, groupId: Long?) = dao.move(id, groupId)
    suspend fun delete(id: Long) = dao.deleteTag(id)

    suspend fun addGroup(name: String): Long = dao.insert(GroupRow(name = name.trim().take(80)))
    suspend fun renameGroup(id: Long, name: String) = dao.update(GroupRow(id, name.trim().take(80)))
    /** The tags inside stay in the library. */
    suspend fun deleteGroup(id: Long) { dao.emptyGroup(id); dao.deleteGroup(id) }

    suspend fun remember(action: HistoryAction, snapshot: TagSnapshot): Long = withContext(io) {
        val main = mainRecord(snapshot.records)
        val name = dao.tagByUid(snapshot.uid.toHex())?.name ?: main?.second?.take(60)?.ifBlank { null } ?: snapshot.chip.label
        dao.insert(HistoryRow(0, now(), action.name, snapshot.uid.toHex(), snapshot.chip.name, name, main?.first?.name, main?.second.orEmpty().take(200), seal(snapshot))).also { dao.trimHistory() }
    }

    suspend fun loadHistory(id: Long): TagSnapshot? = withContext(io) { dao.historyItem(id)?.sealed?.let(::open) }
    suspend fun deleteHistory(id: Long) = dao.deleteHistory(id)
    suspend fun clearHistory() = dao.clearHistory()

    suspend fun saveCard(id: Long?, title: String, subtitle: String, records: List<NdefRecord>): Long = withContext(io) {
        dao.insert(CardRow(id ?: 0, title.take(80), subtitle.take(120), mainRecord(records)?.first?.name, vault.seal(NdefCodec.encode(records))))
    }
    suspend fun deleteCard(id: Long) = dao.deleteCard(id)

    suspend fun saveTask(task: TaskDef) = withContext(io) { dao.insert(TaskRow(task.id, task.name, now(), vault.sealText(TaskJson.encode(task)))) }
    suspend fun task(id: String): TaskDef? = withContext(io) { dao.task(id)?.let { vault.openText(it.sealed) }?.let(TaskJson::decode) }
    suspend fun deleteTask(id: String) = dao.deleteTask(id)

    /** A task from a tag is trusted only when the very same task was made on this phone. */
    suspend fun isOwnTask(task: TaskDef): Boolean = task(task.id) == task

    suspend fun saveDump(name: String, dump: TagDump): Long = withContext(io) {
        dao.insert(DumpRow(0, name.take(80), dump.chip.name, dump.memory.size, now(), vault.seal(Dumps.export(dump, DumpFormat.Json))))
    }
    suspend fun loadDump(id: Long): TagDump? = withContext(io) { dao.dump(id)?.let { vault.open(it.sealed) }?.let { runCatching { Dumps.import(it) }.getOrNull() } }
    suspend fun deleteDump(id: Long) = dao.deleteDump(id)

    suspend fun putNote(name: String, text: String) = withContext(io) { dao.insert(NoteRow(name, vault.sealText(text))) }
    suspend fun note(name: String): String? = withContext(io) { dao.note(name)?.let { vault.openText(it.sealed) } }
    suspend fun removeNote(name: String) = dao.deleteNote(name)
}
