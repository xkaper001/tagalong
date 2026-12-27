package dev.xkaper.tagalong.core.data

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import dev.xkaper.tagalong.core.ndef.percentEncode
import dev.xkaper.tagalong.core.ndef.toHex
import dev.xkaper.tagalong.core.nfc.TagSnapshot
import dagger.hilt.android.AndroidEntryPoint
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URI
import javax.inject.Inject

/** Exactly what goes out. The screens show this object and nothing else is added. */
@Serializable
data class WebRequest(val url: String, val method: String, val body: String?) {
    val host: String get() = runCatching { URI(url).host }.getOrNull().orEmpty()

    companion object {
        /** HTTPS with a real host only. */
        fun isAllowed(url: String): Boolean = runCatching { URI(url.trim()).let { it.scheme.equals("https", true) && !it.host.isNullOrEmpty() && it.userInfo == null } }.getOrDefault(false)

        private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }

        /** The message for one scan: serial, chip, taps when the chip counts them, and the number of records. No content. */
        fun forScan(url: String, method: String, uid: ByteArray, chip: String, taps: Int?, records: Int): WebRequest {
            if (method == "GET") {
                val q = listOfNotNull("serial" to uid.toHex(), "chip" to chip, taps?.let { "taps" to it.toString() }, "records" to records.toString()).joinToString("&") { (k, v) -> "$k=${percentEncode(v)}" }
                val base = url.trim().substringBefore('#')
                return WebRequest(base + (if ('?' in base) "&" else "?") + q, method, null)
            }
            val body = pretty.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), buildJsonObject { put("serial", uid.toHex()); put("chip", chip); if (taps != null) put("taps", taps); put("records", records) })
            return WebRequest(url.trim(), method, body)
        }

        fun forScan(url: String, method: String, s: TagSnapshot) = forScan(url, method, s.uid, s.chip.label, s.taps, s.records.size)
    }
}

/** [code] is null when no answer came. */
data class WebResult(val code: Int?, val millis: Long) { val ok get() = code != null && code in 200..299 }

fun interface WebTransport { suspend fun send(request: WebRequest): WebResult }

/** The only place in the app that uses the internet. */
class KtorTransport : WebTransport {
    private val client by lazy {
        HttpClient(Android) {
            followRedirects = false // A redirect could lead away from HTTPS or to another site.
            install(HttpTimeout) { requestTimeoutMillis = 15_000; connectTimeoutMillis = 10_000; socketTimeoutMillis = 15_000 }
        }
    }

    override suspend fun send(request: WebRequest): WebResult {
        val start = System.nanoTime()
        fun took() = (System.nanoTime() - start) / 1_000_000
        if (!WebRequest.isAllowed(request.url)) return WebResult(null, 0)
        return try {
            val answer = client.request(request.url) {
                method = HttpMethod.parse(request.method)
                if (request.body != null) { contentType(ContentType.Application.Json); setBody(request.body) }
            }
            WebResult(answer.status.value, took())
        } catch (e: CancellationException) { throw e } catch (_: Exception) { WebResult(null, took()) }
    }
}

enum class WebhookState { Waiting, Sent, Failed }
data class WebhookItem(val id: Long, val at: Long, val host: String, val state: WebhookState, val tries: Int, val code: Int?, val millis: Long?)

/** Asks Android to run the queue once there is a connection. */
fun interface WebhookSchedule { fun soon() }

class WebhookQueue(private val dao: LibraryDao, private val vault: Vault, private val transport: WebTransport, private val schedule: WebhookSchedule, private val now: () -> Long = System::currentTimeMillis) {
    private val json = Json { ignoreUnknownKeys = true }
    private val running = Mutex()
    val items: Flow<List<WebhookItem>> = dao.webhooks().map { l -> l.map { WebhookItem(it.id, it.at, it.host, WebhookState.valueOf(it.state), it.tries, it.code, it.millis) } }

    suspend fun request(id: Long): WebRequest? = dao.webhook(id)?.let(::open)
    private fun open(row: WebhookRow) = vault.openText(row.sealed)?.let { runCatching { json.decodeFromString(WebRequest.serializer(), it) }.getOrNull() }

    /** Puts a request in line and tries it right away. Returns the result of that first try. */
    suspend fun send(request: WebRequest): WebResult {
        if (!WebRequest.isAllowed(request.url)) return WebResult(null, 0)
        val id = dao.insert(WebhookRow(0, now(), request.host, WebhookState.Waiting.name, sealed = vault.sealText(json.encodeToString(WebRequest.serializer(), request))))
        return running.withLock { attempt(dao.webhook(id)!!) }.also { if (!it.ok) schedule.soon() }
    }

    /** Only puts it in line. Used while a tag is on the phone, so the network never slows a read. */
    suspend fun enqueue(request: WebRequest) {
        if (!WebRequest.isAllowed(request.url)) return
        dao.insert(WebhookRow(0, now(), request.host, WebhookState.Waiting.name, sealed = vault.sealText(json.encodeToString(WebRequest.serializer(), request))))
        schedule.soon()
    }

    /** True when something is still waiting. */
    suspend fun runAll(): Boolean = running.withLock {
        for (row in dao.waitingWebhooks()) if (attempt(row).code == null) break // Offline: keep the order and stop.
        dao.waitingWebhooks().isNotEmpty()
    }

    private suspend fun attempt(row: WebhookRow): WebResult {
        val request = open(row) ?: run { dao.update(row.copy(state = WebhookState.Failed.name)); return WebResult(null, 0) }
        val result = transport.send(request)
        val tries = row.tries + 1
        val code = result.code
        // Server trouble and "slow down" are worth another try. A plain "no" is not.
        val again = code == null || code >= 500 || code == 408 || code == 429
        val state = when { result.ok -> WebhookState.Sent; again && tries < MAX_TRIES -> WebhookState.Waiting; else -> WebhookState.Failed }
        dao.update(row.copy(state = state.name, tries = tries, code = code, millis = result.millis))
        return result
    }

    suspend fun retry(id: Long) { dao.webhook(id)?.let { dao.update(it.copy(state = WebhookState.Waiting.name, tries = 0)) }; if (runAll()) schedule.soon() }
    suspend fun remove(id: Long) = dao.deleteWebhook(id)
    suspend fun clearFinished() = dao.clearFinishedWebhooks()

    companion object { const val MAX_TRIES = 8 }
}

class JobWebhookSchedule(private val context: Context) : WebhookSchedule {
    override fun soon() {
        val job = JobInfo.Builder(JOB, ComponentName(context, WebhookJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL).build()
        context.getSystemService(JobScheduler::class.java).schedule(job)
    }
    private companion object { const val JOB = 4201 }
}

@AndroidEntryPoint
class WebhookJobService : JobService() {
    @Inject lateinit var queue: WebhookQueue
    private var scope: CoroutineScope? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val s = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scope = it }
        s.launch { jobFinished(params, queue.runAll()) }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean { scope?.cancel(); return true }
}
