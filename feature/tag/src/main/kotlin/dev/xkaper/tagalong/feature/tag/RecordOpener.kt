package dev.xkaper.tagalong.feature.tag

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import dev.xkaper.tagalong.core.data.WebRequest
import dev.xkaper.tagalong.core.data.WebhookQueue
import dev.xkaper.tagalong.core.ndef.*
import dev.xkaper.tagalong.core.system.AndroidStepExecutor
import dev.xkaper.tagalong.core.system.Launcher
import dev.xkaper.tagalong.core.tasks.StepOutcome
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Calendar
import javax.inject.Inject

/** Which button a record gets. The full content is always on screen before the button can be pressed. */
enum class RecordAction { Open, Join, SaveContact, SaveEvent, OpenApp, Pair, Run, Send, CallHelp, None }

enum class OpenResult { Done, NoApp, Failed }

/** Addresses that can reach into this phone's apps or files are never opened from a tag. */
private val blockedSchemes = setOf("intent", "android-app", "file", "content", "javascript", "data", "vnd.android.package", "about", "package")

fun canOpenUri(uri: String): Boolean = uri.substringBefore(':', "").lowercase().let { it.isNotEmpty() && it !in blockedSchemes }

fun actionFor(draft: Draft?, record: NdefRecord): RecordAction = when (draft?.type) {
    null, RecordType.Text, RecordType.Mime, RecordType.FromQr -> RecordAction.None
    RecordType.Wifi -> RecordAction.Join
    RecordType.Contact -> RecordAction.SaveContact
    RecordType.CalendarEvent -> RecordAction.SaveEvent
    RecordType.EmergencyInfo -> if (draft[FieldId.EmergencyContact].isBlank()) RecordAction.None else RecordAction.CallHelp
    RecordType.OpenApp -> RecordAction.OpenApp
    RecordType.Bluetooth -> RecordAction.Pair
    RecordType.Task -> RecordAction.Run
    RecordType.Webhook -> if (WebRequest.isAllowed(draft[FieldId.Url])) RecordAction.Send else RecordAction.None
    else -> if (UriRecord.decode(record)?.let(::canOpenUri) == true) RecordAction.Open else RecordAction.None
}

class RecordOpener @Inject constructor(@ApplicationContext private val context: Context, private val launcher: Launcher, private val steps: AndroidStepExecutor, private val webhooks: WebhookQueue) {
    suspend fun open(draft: Draft, record: NdefRecord): OpenResult {
        fun go(intent: Intent) = if (launcher.startNow(intent)) OpenResult.Done else OpenResult.NoApp
        fun v(id: FieldId) = draft[id]
        return when (actionFor(draft, record)) {
            RecordAction.Open -> go(Intent(Intent.ACTION_VIEW, Uri.parse(UriRecord.decode(record))).addCategory(Intent.CATEGORY_BROWSABLE))
            RecordAction.Join -> if (steps.joinWifi(v(FieldId.Network), v(FieldId.Password)) is StepOutcome.Failed) OpenResult.Failed else OpenResult.Done
            RecordAction.SaveContact -> go(
                Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI)
                    .putExtra(ContactsContract.Intents.Insert.NAME, v(FieldId.Name)).putExtra(ContactsContract.Intents.Insert.COMPANY, v(FieldId.Organization))
                    .putExtra(ContactsContract.Intents.Insert.JOB_TITLE, v(FieldId.JobTitle)).putExtra(ContactsContract.Intents.Insert.PHONE, v(FieldId.Phone))
                    .putExtra(ContactsContract.Intents.Insert.EMAIL, v(FieldId.Email)).putExtra(ContactsContract.Intents.Insert.POSTAL, v(FieldId.Address))
                    .putExtra(ContactsContract.Intents.Insert.NOTES, listOf(v(FieldId.Website), v(FieldId.Note)).filter { it.isNotBlank() }.joinToString("\n")),
            )
            RecordAction.SaveEvent -> go(
                Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.Events.TITLE, v(FieldId.Title))
                    .putExtra(CalendarContract.Events.EVENT_LOCATION, v(FieldId.Place)).putExtra(CalendarContract.Events.DESCRIPTION, v(FieldId.Note))
                    .apply { millis(v(FieldId.Start))?.let { putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, it) }; millis(v(FieldId.End))?.let { putExtra(CalendarContract.EXTRA_EVENT_END_TIME, it) } },
            )
            RecordAction.OpenApp -> go(context.packageManager.getLaunchIntentForPackage(v(FieldId.AppPackage)) ?: Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + Uri.encode(v(FieldId.AppPackage)))))
            RecordAction.Pair -> go(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            RecordAction.CallHelp -> go(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", v(FieldId.EmergencyContact), null)))
            RecordAction.Send -> if (webhooks.send(WebRequest(v(FieldId.Url), v(FieldId.Method).ifEmpty { "POST" }, null)).ok) OpenResult.Done else OpenResult.Failed
            RecordAction.Run, RecordAction.None -> OpenResult.Failed
        }
    }

    private fun millis(s: String): Long? = Regex("""(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})""").matchEntire(s)?.destructured?.let { (y, m, d, h, min) ->
        Calendar.getInstance().apply { clear(); set(y.toInt(), m.toInt() - 1, d.toInt(), h.toInt(), min.toInt()) }.timeInMillis
    }
}
