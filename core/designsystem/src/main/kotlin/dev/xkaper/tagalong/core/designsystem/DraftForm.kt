package dev.xkaper.tagalong.core.designsystem

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.xkaper.tagalong.core.ndef.Draft
import dev.xkaper.tagalong.core.ndef.FieldId
import dev.xkaper.tagalong.core.ndef.FieldKind
import dev.xkaper.tagalong.core.ndef.RecordType
import dev.xkaper.tagalong.core.ndef.WifiSecurity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar

val FieldId.label: Int get() = when (this) {
    FieldId.Url -> R.string.field_url
    FieldId.Network -> R.string.field_network
    FieldId.Password -> R.string.field_password
    FieldId.Security -> R.string.field_security
    FieldId.Name -> R.string.field_name
    FieldId.Organization -> R.string.field_organization
    FieldId.JobTitle -> R.string.field_job_title
    FieldId.Phone -> R.string.field_phone
    FieldId.Email -> R.string.field_email
    FieldId.Website -> R.string.field_website
    FieldId.Address -> R.string.field_address
    FieldId.Note -> R.string.field_note
    FieldId.Text -> R.string.field_text
    FieldId.Language -> R.string.field_language
    FieldId.Subject -> R.string.field_subject
    FieldId.Body -> R.string.field_body
    FieldId.Service -> R.string.field_service
    FieldId.Username -> R.string.field_username
    FieldId.Query -> R.string.field_query
    FieldId.Content -> R.string.field_content
    FieldId.Latitude -> R.string.field_latitude
    FieldId.Longitude -> R.string.field_longitude
    FieldId.Destination -> R.string.field_destination
    FieldId.TravelMode -> R.string.field_travel_mode
    FieldId.Currency -> R.string.field_currency
    FieldId.Amount -> R.string.field_amount
    FieldId.Title -> R.string.field_title
    FieldId.Start -> R.string.field_start
    FieldId.End -> R.string.field_end
    FieldId.Place -> R.string.field_place
    FieldId.BloodType -> R.string.field_blood_type
    FieldId.Allergies -> R.string.field_allergies
    FieldId.Medication -> R.string.field_medication
    FieldId.EmergencyContact -> R.string.field_emergency_contact
    FieldId.MacAddress -> R.string.field_mac_address
    FieldId.DeviceName -> R.string.field_device_name
    FieldId.AppPackage -> R.string.field_app_package
    FieldId.TaskJson -> R.string.field_task_json
    FieldId.Method -> R.string.field_method
    FieldId.Uri -> R.string.field_uri
    FieldId.MimeType -> R.string.field_mime_type
    FieldId.HexData -> R.string.field_hex_data
}

/** Draws the form for any record type from its field list. [special] can take over single fields. */
@Composable
fun DraftForm(draft: Draft, problems: Set<FieldId>, onChange: (Draft) -> Unit, modifier: Modifier = Modifier, showProblems: Boolean = false, special: (@Composable (FieldId) -> Boolean) = { false }) {
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        val fields = draft.type.fields
        fields.forEachIndexed { i, f ->
            if (special(f.id)) return@forEachIndexed
            val value = draft[f.id]
            val change = { v: String -> onChange(draft.with(f.id, v)) }
            val problem = if (f.id in problems && (showProblems || value.isNotBlank())) stringResource(
                when { value.isBlank() -> R.string.problem_missing; f.kind == FieldKind.Url -> R.string.problem_url; f.kind == FieldKind.Phone -> R.string.problem_phone; f.kind == FieldKind.Email -> R.string.problem_email; else -> R.string.problem_other },
            ) else null
            val label = stringResource(f.id.label)
            val shape = RoundedCornerShape(24.dp)
            when (f.kind) {
                FieldKind.Choice -> {
                    if (f.id != FieldId.Security && f.id != FieldId.Method) Text(label, Modifier.padding(start = 4.dp, top = 6.dp), style = Type.small, color = Tagalong.colors.onSurfaceVariant)
                    if (f.choices.size <= 4) ConnectedButtons(f.choices.map { choiceText(it) }, f.choices.indexOf(value), { change(f.choices[it]) }, Modifier.padding(vertical = 4.dp))
                    else ChoiceField(label, value, f.choices, change)
                    if (f.id == FieldId.Security && (value == WifiSecurity.WPA3 || value == WifiSecurity.BOTH)) Note(stringResource(R.string.wpa3_note))
                }
                FieldKind.DateTime -> DateTimeField(label, value, change, problem)
                FieldKind.App -> AppField(label, value, change, problem)
                else -> if (!(f.id == FieldId.Password && draft[FieldId.Security] == WifiSecurity.OPEN)) Field(
                    label, value, change, shape = shape, secret = f.kind == FieldKind.Password, problem = problem, singleLine = f.kind != FieldKind.Paragraph,
                    placeholder = if (f.kind == FieldKind.Url && f.id != FieldId.Uri) "https://" else null,
                    keyboard = when (f.kind) { FieldKind.Url -> KeyboardType.Uri; FieldKind.Email -> KeyboardType.Email; FieldKind.Phone -> KeyboardType.Phone; FieldKind.Number -> KeyboardType.Text; else -> KeyboardType.Text },
                )
            }
        }
    }
}

@Composable
private fun choiceText(value: String) = when (value) {
    "driving" -> stringResource(R.string.mode_driving); "walking" -> stringResource(R.string.mode_walking); "bicycling" -> stringResource(R.string.mode_bicycling); "transit" -> stringResource(R.string.mode_transit)
    "bitcoin", "ethereum", "litecoin" -> value.replaceFirstChar(Char::uppercase)
    else -> value
}

/** A field that opens a list. */
@Composable
fun ChoiceField(label: String, value: String, choices: List<String>, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ItemRow(value.ifEmpty { stringResource(R.string.choose) }, RoundedCornerShape(24.dp), subtitle = label, onClick = { open = true }, trailing = { Symbol(R.drawable.ic_keyboard_arrow_down) })
    if (open) Sheet({ open = false }, label) { Segments(choices) { c, shape -> ItemRow(c, shape, onClick = { open = false; onChange(c) }, trailing = { if (c == value) Symbol(R.drawable.ic_check) }) } }
}

/** Values look like 2026-03-14T09:30. Android's own date and time pickers fill them in. */
@Composable
private fun DateTimeField(label: String, value: String, onChange: (String) -> Unit, problem: String?) {
    val context = LocalContext.current
    val shown = parse(value)?.let { Dates.dayAndTime(context, it.timeInMillis) }
    ItemRow(shown ?: stringResource(R.string.choose), RoundedCornerShape(24.dp), subtitle = label, onClick = {
        val c = parse(value) ?: Calendar.getInstance()
        DatePickerDialog(context, { _, y, m, d ->
            TimePickerDialog(context, { _, h, min -> onChange("%04d-%02d-%02dT%02d:%02d".format(java.util.Locale.ROOT, y, m + 1, d, h, min)) }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), DateFormat.is24HourFormat(context)).show()
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
    }, trailing = { if (value.isNotEmpty()) PlainIconButton(R.drawable.ic_close, stringResource(R.string.clear), { onChange("") }) else Symbol(R.drawable.ic_calendar_month) })
    if (problem != null) Text(problem, Modifier.padding(start = 18.dp), style = Type.small, color = Tagalong.colors.error)
}

private fun parse(value: String): Calendar? = Regex("""(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})""").matchEntire(value)?.destructured?.let { (y, m, d, h, min) ->
    Calendar.getInstance().apply { clear(); set(y.toInt(), m.toInt() - 1, d.toInt(), h.toInt(), min.toInt()) }
}

data class AppEntry(val name: String, val id: String)

private fun loadApps(context: Context): List<AppEntry> {
    val pm = context.packageManager
    return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }.distinctBy { it.id }.sortedBy { it.name.lowercase() }
}

@Composable
fun AppField(label: String, value: String, onChange: (String) -> Unit, problem: String? = null) {
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val name = remember(value) { runCatching { context.packageManager.run { getApplicationInfo(value, 0).loadLabel(this).toString() } }.getOrNull() }
    ItemRow(name ?: value.ifEmpty { stringResource(R.string.choose_app) }, RoundedCornerShape(24.dp), subtitle = if (name != null) value else label, onClick = { open = true }, trailing = { Symbol(R.drawable.ic_keyboard_arrow_down) })
    if (problem != null) Text(problem, Modifier.padding(start = 18.dp), style = Type.small, color = Tagalong.colors.error)
    if (open) {
        val apps by produceState(emptyList<AppEntry>()) { this.value = withContext(Dispatchers.IO) { loadApps(context) } }
        var query by remember { mutableStateOf("") }
        val found = apps.filter { query.isBlank() || it.name.contains(query, true) || it.id.contains(query, true) }
        Sheet({ open = false }, stringResource(R.string.choose_app), scroll = false) {
            SearchField(query, { query = it }, stringResource(R.string.search_apps))
            LazyColumn(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                itemsIndexed(found, key = { _, a -> a.id }) { i, a -> ItemRow(a.name, segmentShape(i, found.size), subtitle = a.id, onClick = { open = false; onChange(a.id) }) }
            }
        }
    }
}

/** A sheet from the bottom, for choices and details. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onDismiss: () -> Unit, title: String, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Tagalong.colors.surface, shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp)) {
        Column(Modifier.fillMaxWidth().then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(10.dp)) {
            SectionTitle(title, Modifier.padding(horizontal = 4.dp))
            content()
        }
    }
}
