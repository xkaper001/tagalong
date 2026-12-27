package dev.xkaper.tagalong.core.data

import dev.xkaper.tagalong.core.ndef.Draft
import dev.xkaper.tagalong.core.nfc.JobKind
import dev.xkaper.tagalong.core.nfc.Problem
import dev.xkaper.tagalong.core.nfc.TagJob
import dev.xkaper.tagalong.core.nfc.TagLostException
import dev.xkaper.tagalong.core.nfc.TagOperations
import dev.xkaper.tagalong.core.nfc.TagProblemException
import dev.xkaper.tagalong.core.nfc.TagRefusedException
import dev.xkaper.tagalong.core.nfc.TagSession
import dev.xkaper.tagalong.core.nfc.TagSnapshot
import dev.xkaper.tagalong.core.nfc.TagWorkbench
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The tag the user is working with: just read, or opened from the library. */
data class CurrentTag(val snapshot: TagSnapshot, val name: String, val savedId: Long? = null, /** Shows a kept copy, which stays as it is when its tag changes. */ val kept: Boolean = false)

/** What the builder holds. Shared by Write, QR, Tag details and Tasks, so all of them can add records. */
data class Build(val drafts: List<Draft> = emptyList(), val selected: Int = 0, val check: Boolean = true, val lock: Boolean = false, /** Set when an existing tag is being edited. */ val editingUid: String? = null)

/** Connects tag reads with the library: names, history, automatic saving and webhooks. */
class ScanDesk(private val workbench: TagWorkbench, private val library: Library, private val secrets: Secrets, private val settings: SettingsStore, private val webhooks: WebhookQueue) {
    private val _current = MutableStateFlow<CurrentTag?>(null)
    val current: StateFlow<CurrentTag?> = _current.asStateFlow()
    val build = MutableStateFlow(Build())
    /** Tags read since "Many" was chosen. */
    val streak = MutableStateFlow(0)

    /** A password the user just typed for the tag at hand. Never stored here, only used for the next touch. */
    @Volatile var typedPassword: ByteArray? = null

    /**
     * The password to try next. One typed after a refusal comes before [entered], the one a form started the job with,
     * because a retry runs the same job again.
     */
    suspend fun passwordFor(uid: ByteArray, entered: ByteArray? = null): ByteArray? = typedPassword ?: entered ?: secrets.passwordFor(uid)

    init { workbench.idleJob = { readJob() } }

    fun readJob() = TagJob(JobKind.Read) { ops, session -> read(ops, session).also { onRead(it); typedPassword = null } }

    private suspend fun read(ops: TagOperations, session: TagSession) =
        ops.read(passwordFor(session.identity.uid), if (session.classic != null) secrets.keyValues() else emptyList())

    /**
     * Does what follows every scan (history, saving, webhook) for a tag whose task runs without the app on screen.
     * The open tag stays as it is. A tag that leaves too early is not noted, because its task already has what it needs.
     */
    suspend fun noteTap(session: TagSession) {
        try { file(read(TagOperations(session), session)) } catch (e: CancellationException) { throw e } catch (_: Exception) { } finally { session.close() }
    }

    fun show(snapshot: TagSnapshot, name: String, savedId: Long?) { _current.value = CurrentTag(snapshot, name, savedId) }
    /** Shows an entry of the library. False when it is gone. */
    suspend fun showSaved(id: Long): Boolean {
        val snapshot = library.load(id) ?: return false
        val tag = library.tag(id)
        _current.value = CurrentTag(snapshot, tag?.name.orEmpty(), id, tag?.kept == true)
        return true
    }
    fun rename(name: String) = _current.update { it?.copy(name = name) }
    fun clear() { _current.value = null }

    private suspend fun onRead(snapshot: TagSnapshot) { _current.value = file(snapshot) }

    private suspend fun file(snapshot: TagSnapshot): CurrentTag {
        val s = settings.now()
        val old = library.tagFor(snapshot.uid)
        val savedId = if (s.scanMode != ScanMode.Read) library.save(snapshot) else old?.id
        val name = savedId?.let { library.tag(it)?.name } ?: mainRecord(snapshot.records)?.second?.take(60)?.ifBlank { null } ?: ""
        if (s.keepScans) library.remember(HistoryAction.Read, snapshot)
        if (s.webhookOn && WebRequest.isAllowed(s.webhookUrl)) webhooks.enqueue(WebRequest.forScan(s.webhookUrl, s.webhookMethod, snapshot))
        if (s.scanMode == ScanMode.Many) streak.update { it + 1 }
        return CurrentTag(snapshot, name, savedId)
    }

    /** After a tag changed: note it, and keep a saved copy up to date. */
    suspend fun onChanged(action: HistoryAction, after: TagSnapshot) {
        if (settings.now().keepScans) library.remember(action, after)
        val saved = library.tagFor(after.uid)
        if (saved != null) library.save(after)
        val cur = _current.value
        if (cur != null && !cur.kept && cur.snapshot.uid.contentEquals(after.uid)) _current.value = cur.copy(snapshot = after)
    }

    /** Reads the tag once more after a change. The change is already checked, so a tag that leaves now is fine. */
    suspend fun note(action: HistoryAction, ops: TagOperations, uid: ByteArray, password: ByteArray? = null) {
        val after = try { ops.read(password ?: passwordFor(uid)) } catch (_: TagLostException) { return } catch (_: TagProblemException) { return } catch (_: TagRefusedException) { return }
        onChanged(action, after)
        typedPassword = null
    }

    fun edit(change: (Build) -> Build) = build.update(change)
}

/**
 * Keeps what is on a tag before one job changes it. When that fails the job must stop, so this throws.
 * A job that runs again on the same tag, after an interruption, does not keep the half-written rest as well.
 */
class CopyFirst(private val library: Library, private val name: String) {
    private var kept: ByteArray? = null

    suspend fun keep(ops: TagOperations, uid: ByteArray, password: ByteArray?) {
        if (kept?.contentEquals(uid) == true) return
        val s = ops.read(password)
        if (s.records.isNotEmpty() || s.unreadableContent) {
            val done = try { library.keepCopy(s, name) } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
            if (!done) throw TagProblemException(Problem.CopyFailed)
        }
        kept = uid
    }
}

/** What a write job hands back, so the success screen can say what happened. */
data class WriteReport(val records: Int, val bytes: Int, val checked: Boolean, val locked: Boolean)
