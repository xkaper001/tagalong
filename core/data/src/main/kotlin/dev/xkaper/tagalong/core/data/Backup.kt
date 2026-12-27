package dev.xkaper.tagalong.core.data

import dev.xkaper.tagalong.core.chips.ChipFamily
import dev.xkaper.tagalong.core.chips.ChipModel
import dev.xkaper.tagalong.core.chips.DumpFormat
import dev.xkaper.tagalong.core.chips.Dumps
import dev.xkaper.tagalong.core.ndef.FieldId
import dev.xkaper.tagalong.core.ndef.NdefCodec
import dev.xkaper.tagalong.core.ndef.NdefFormatException
import dev.xkaper.tagalong.core.ndef.NdefRecord
import dev.xkaper.tagalong.core.ndef.RecordCodec
import dev.xkaper.tagalong.core.ndef.RecordType
import dev.xkaper.tagalong.core.ndef.hexToBytesOrNull
import dev.xkaper.tagalong.core.ndef.toHex
import dev.xkaper.tagalong.core.nfc.StoredSnapshot
import dev.xkaper.tagalong.core.nfc.TagSnapshot
import dev.xkaper.tagalong.core.tasks.Step
import dev.xkaper.tagalong.core.tasks.TaskDef
import dev.xkaper.tagalong.core.tasks.TaskJson
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Takes secrets out of things that are about to leave the phone. */
object Redact {
    /** Wi-Fi passwords in records become empty. */
    fun records(records: List<NdefRecord>): List<NdefRecord> = records.map { r ->
        val d = RecordCodec.decode(r)
        when {
            d?.type == RecordType.Wifi && d[FieldId.Password].isNotEmpty() -> RecordCodec.encode(d.with(FieldId.Password, ""))
            d?.type == RecordType.Task -> TaskJson.decode(d[FieldId.TaskJson])?.let { RecordCodec.encode(d.with(FieldId.TaskJson, TaskJson.encode(task(it)))) } ?: r
            else -> r
        }
    }

    fun hasSecrets(records: List<NdefRecord>) = records(records) != records

    fun task(t: TaskDef): TaskDef = t.copy(steps = steps(t.steps))
    private fun steps(l: List<Step>): List<Step> = l.map { s ->
        when (s) {
            is Step.Action -> if ("password" in s.params) s.copy(params = s.params - "password") else s
            is Step.If -> s.copy(then = steps(s.then), otherwise = steps(s.otherwise))
            is Step.Repeat -> s.copy(steps = steps(s.steps))
            is Step.Wait -> s
        }
    }

    /** Raw memory would still hold a Wi-Fi password, so it is dropped with it. */
    fun snapshot(s: TagSnapshot): TagSnapshot {
        val clean = records(s.records)
        val drop = clean != s.records || s.chip.family == ChipFamily.Classic
        return s.copy(records = clean, dump = if (drop) null else s.dump)
    }
}

@Serializable private data class BTag(val name: String, val group: String? = null, val content: StoredSnapshot, /** Written only for copies kept before a change. */ val kept: Boolean = false)
@Serializable private data class BCard(val title: String, val subtitle: String, val ndef: String)
@Serializable private data class BDump(val name: String, val data: String)
@Serializable private data class BKey(val label: String, val keyB: Boolean, val sectors: List<Int>, val key: String)
@Serializable private data class BackupFile(
    val format: String? = null, val version: Int = 1, val groups: List<String> = emptyList(), val tags: List<BTag> = emptyList(), val cards: List<BCard> = emptyList(),
    val tasks: List<String> = emptyList(), val dumps: List<BDump> = emptyList(), val keys: List<BKey> = emptyList(), val passwords: Map<String, String> = emptyMap(),
)
private const val FORMAT = "tagalong-backup"

class BackupResult(val bytes: ByteArray, val dumpsLeftOut: Int)
sealed interface ImportResult {
    data class Done(val tags: Int, val cards: Int, val tasks: Int, val dumps: Int) : ImportResult
    data object NeedsPassword : ImportResult
    data object WrongPassword : ImportResult
    data object NotABackup : ImportResult
}

/** Library backup in one file. Without a password it holds no secrets at all. With one, the whole file is encrypted. */
class Backup(private val dao: LibraryDao, private val vault: Vault, private val library: Library, private val secrets: Secrets, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun export(secretsPassword: String?): BackupResult = withContext(io) {
        val full = secretsPassword != null
        val groups = dao.groups().first()
        var leftOut = 0
        val tags = dao.tags().first().mapNotNull { r ->
            val s = library.load(r.id) ?: return@mapNotNull null
            BTag(r.name, groups.firstOrNull { it.id == r.groupId }?.name, (if (full) s else Redact.snapshot(s)).store(), r.kept)
        }
        val cards = library.cards.first().map { BCard(it.title, it.subtitle, NdefCodec.encode(if (full) it.records else Redact.records(it.records)).toHex()) }
        val tasks = library.tasks.first().map { TaskJson.encode(if (full) it else Redact.task(it)) }
        val dumps = dao.dumps().first().mapNotNull { r ->
            val d = library.loadDump(r.id) ?: return@mapNotNull null
            if (!full && (d.chip.family == ChipFamily.Classic || Redact.hasSecrets(d.records()))) { leftOut++; return@mapNotNull null }
            BDump(r.name, Dumps.export(d, DumpFormat.Json).decodeToString())
        }
        val keys = if (full) secrets.keys.first().mapNotNull { k -> secrets.reveal(k.id)?.let { BKey(k.label, k.keyB, k.sectors.toList(), it.toHex()) } } else emptyList()
        val passwords = if (full) dao.passwords().mapNotNull { r -> vault.open(r.sealed)?.let { r.uid to it.toHex() } }.toMap() else emptyMap()
        val plain = json.encodeToString(BackupFile.serializer(), BackupFile(FORMAT, groups = groups.map { it.name }, tags = tags, cards = cards, tasks = tasks, dumps = dumps, keys = keys, passwords = passwords)).encodeToByteArray()
        BackupResult(if (secretsPassword != null) MAGIC + PasswordBox.seal(plain, secretsPassword) else plain, leftOut)
    }

    /** Adds the content of a backup. Tags with a known serial are updated, nothing is deleted. */
    suspend fun import(bytes: ByteArray, password: String?): ImportResult = withContext(io) {
        val locked = bytes.size > MAGIC.size && bytes.copyOf(MAGIC.size).contentEquals(MAGIC)
        val plain = if (locked) {
            if (password.isNullOrEmpty()) return@withContext ImportResult.NeedsPassword
            PasswordBox.open(bytes.copyOfRange(MAGIC.size, bytes.size), password) ?: return@withContext ImportResult.WrongPassword
        } else bytes
        val file = runCatching { json.decodeFromString(BackupFile.serializer(), plain.decodeToString()) }.getOrNull()?.takeIf { it.version == 1 && (it.format == FORMAT || it.format == null && (locked || it.looksLikeOurs())) } ?: return@withContext ImportResult.NotABackup
        val known = dao.groups().first().associate { it.name to it.id }.toMutableMap()
        (file.groups + file.tags.mapNotNull { it.group }).distinct().forEach { g -> if (g !in known) known[g] = library.addGroup(g) }
        file.tags.forEach { t ->
            val s = t.content.restore(); val group = t.group?.let(known::get)
            if (!t.kept) library.save(s, t.name, group) else if (!hasCopy(s, t.name)) library.addKept(s, t.name, group)
        }
        val oldCards = library.cards.first()
        var cards = 0
        file.cards.forEach { c ->
            val records = try { c.ndef.hexToBytesOrNull()?.let(NdefCodec::parse) } catch (_: NdefFormatException) { null } ?: return@forEach
            if (oldCards.none { it.title == c.title && it.records == records }) { library.saveCard(null, c.title, c.subtitle, records); cards++ }
        }
        val tasks = file.tasks.mapNotNull(TaskJson::decode).onEach { library.saveTask(it) }.size
        val oldDumps = dao.dumps().first().map { it.name }.toSet()
        val dumps = file.dumps.filter { it.name !in oldDumps }.mapNotNull { d -> runCatching { Dumps.import(d.data.encodeToByteArray()) }.getOrNull()?.let { library.saveDump(d.name, it) } }.size
        val oldKeys = secrets.keys.first().map { it.label to it.keyB }.toSet()
        file.keys.filter { (it.label to it.keyB) !in oldKeys }.forEach { k -> k.key.hexToBytesOrNull()?.takeIf { it.size == 6 }?.let { secrets.addKey(k.label, it, k.keyB, k.sectors.toSet()) } }
        file.passwords.forEach { (uid, p) -> val u = uid.hexToBytesOrNull(); val v = p.hexToBytesOrNull(); if (u != null && v?.size == 4) secrets.rememberPassword(u, v) }
        ImportResult.Done(file.tags.size, cards, tasks, dumps)
    }

    /** Backups made before 1.0.0 was finished do not say what they are. Those have to hold something only this app writes. */
    private fun BackupFile.looksLikeOurs() = tags.isNotEmpty() || cards.isNotEmpty() || dumps.isNotEmpty() || tasks.any { TaskJson.decode(it) != null }

    /** A plain backup lacks passwords, so content is compared without them. */
    private suspend fun hasCopy(s: TagSnapshot, name: String) = dao.keptCopies(s.uid.toHex()).any { r ->
        r.name == name && library.load(r.id)?.let { Redact.records(it.records) } == Redact.records(s.records)
    }

    private companion object { val MAGIC = "TAGALONG-LOCKED-1\n".encodeToByteArray() }
}
