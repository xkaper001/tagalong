package dev.xkaper.tagalong.core.data

import dev.xkaper.tagalong.core.ndef.toHex
import dev.xkaper.tagalong.core.nfc.SectorKeyValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** A saved sector key without its value. Ask [Secrets.reveal] for that. */
data class SectorKey(val id: Long, val label: String, val keyB: Boolean, val sectors: Set<Int>)

/** Keys and passwords the user typed. Always encrypted, never logged. */
class Secrets(private val dao: LibraryDao, private val vault: Vault, private val io: CoroutineDispatcher = Dispatchers.IO) {
    val keys: Flow<List<SectorKey>> = dao.keys().map { l -> l.map { SectorKey(it.id, it.label, it.keyB, parse(it.sectors)) } }

    suspend fun addKey(label: String, key: ByteArray, keyB: Boolean, sectors: Set<Int>, id: Long? = null): Long = withContext(io) {
        require(key.size == 6)
        dao.insert(KeyRow(id ?: 0, label.trim().take(60), keyB, sectors.sorted().joinToString(","), vault.seal(key)))
    }
    suspend fun deleteKey(id: Long) = dao.deleteKey(id)
    suspend fun reveal(id: Long): ByteArray? = withContext(io) { dao.keys().first().firstOrNull { it.id == id }?.let { vault.open(it.sealed) } }
    suspend fun keyValues(): List<SectorKeyValue> = withContext(io) { dao.keys().first().mapNotNull { r -> vault.open(r.sealed)?.let { SectorKeyValue(it, r.keyB, parse(r.sectors)) } } }

    /** Remembers the password the user set, so later writes to the same tag can log in. The chip never tells it. */
    suspend fun rememberPassword(uid: ByteArray, password: ByteArray) = withContext(io) { dao.insert(PasswordRow(uid.toHex(), vault.seal(password))) }
    suspend fun passwordFor(uid: ByteArray): ByteArray? = withContext(io) { dao.password(uid.toHex())?.let { vault.open(it.sealed) } }
    suspend fun forgetPassword(uid: ByteArray) = dao.deletePassword(uid.toHex())

    private fun parse(s: String) = s.split(',').mapNotNull(String::toIntOrNull).toSet()
}
