package dev.xkaper.tagalong.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import dev.xkaper.tagalong.core.ndef.RecordGroup
import dev.xkaper.tagalong.core.ndef.RecordType

/** Name, picture and one-line explanation of a record type. */
class RecordLook(val label: Int, val hint: Int, val icon: Int)

val RecordType.look: RecordLook get() = looks.getValue(this)

private val looks: Map<RecordType, RecordLook> = mapOf(
    RecordType.Link to RecordLook(R.string.type_link, R.string.type_link_hint, R.drawable.ic_link),
    RecordType.Wifi to RecordLook(R.string.type_wifi, R.string.type_wifi_hint, R.drawable.ic_wifi),
    RecordType.Contact to RecordLook(R.string.type_contact, R.string.type_contact_hint, R.drawable.ic_id_card),
    RecordType.Text to RecordLook(R.string.type_text, R.string.type_text_hint, R.drawable.ic_text_fields),
    RecordType.Email to RecordLook(R.string.type_email, R.string.type_email_hint, R.drawable.ic_mail),
    RecordType.Message to RecordLook(R.string.type_message, R.string.type_message_hint, R.drawable.ic_sms),
    RecordType.Call to RecordLook(R.string.type_call, R.string.type_call_hint, R.drawable.ic_call),
    RecordType.VideoCall to RecordLook(R.string.type_video_call, R.string.type_video_call_hint, R.drawable.ic_videocam),
    RecordType.SocialProfile to RecordLook(R.string.type_social_profile, R.string.type_social_profile_hint, R.drawable.ic_public),
    RecordType.WebSearch to RecordLook(R.string.type_web_search, R.string.type_web_search_hint, R.drawable.ic_search),
    RecordType.FromQr to RecordLook(R.string.type_from_qr, R.string.type_from_qr_hint, R.drawable.ic_qr_code_2),
    RecordType.Location to RecordLook(R.string.type_location, R.string.type_location_hint, R.drawable.ic_location_on),
    RecordType.Address to RecordLook(R.string.type_address, R.string.type_address_hint, R.drawable.ic_home),
    RecordType.Directions to RecordLook(R.string.type_directions, R.string.type_directions_hint, R.drawable.ic_directions_car),
    RecordType.NearbySearch to RecordLook(R.string.type_nearby_search, R.string.type_nearby_search_hint, R.drawable.ic_travel_explore),
    RecordType.FileLink to RecordLook(R.string.type_file_link, R.string.type_file_link_hint, R.drawable.ic_folder),
    RecordType.Photo to RecordLook(R.string.type_photo, R.string.type_photo_hint, R.drawable.ic_photo_library),
    RecordType.Video to RecordLook(R.string.type_video, R.string.type_video_hint, R.drawable.ic_play_arrow),
    RecordType.PayLink to RecordLook(R.string.type_pay_link, R.string.type_pay_link_hint, R.drawable.ic_payments),
    RecordType.Crypto to RecordLook(R.string.type_crypto, R.string.type_crypto_hint, R.drawable.ic_currency_bitcoin),
    RecordType.ReviewLink to RecordLook(R.string.type_review_link, R.string.type_review_link_hint, R.drawable.ic_star),
    RecordType.CalendarEvent to RecordLook(R.string.type_calendar_event, R.string.type_calendar_event_hint, R.drawable.ic_event),
    RecordType.EmergencyInfo to RecordLook(R.string.type_emergency_info, R.string.type_emergency_info_hint, R.drawable.ic_health_and_safety),
    RecordType.Bluetooth to RecordLook(R.string.type_bluetooth, R.string.type_bluetooth_hint, R.drawable.ic_bluetooth),
    RecordType.OpenApp to RecordLook(R.string.type_open_app, R.string.type_open_app_hint, R.drawable.ic_rocket_launch),
    RecordType.Task to RecordLook(R.string.type_task, R.string.type_task_hint, R.drawable.ic_bolt),
    RecordType.Webhook to RecordLook(R.string.type_webhook, R.string.type_webhook_hint, R.drawable.ic_web),
    RecordType.CustomUri to RecordLook(R.string.type_custom_uri, R.string.type_custom_uri_hint, R.drawable.ic_code),
    RecordType.Mime to RecordLook(R.string.type_mime, R.string.type_mime_hint, R.drawable.ic_tag),
)

/** Shape and color by meaning. Unknown content looks like an expert tool. */
@Composable
fun RecordType?.tone(): Tone = when {
    this == null -> Tones.quiet
    this == RecordType.Link -> Tones.mint
    this == RecordType.Text -> Tones.pink
    this == RecordType.Contact -> Tones.green
    group == RecordGroup.Go || this == RecordType.Wifi -> Tones.yellow
    group == RecordGroup.Share -> Tones.pink
    group == RecordGroup.Connect -> Tones.green
    else -> Tones.mint
}

val RecordType?.form: Form get() = when {
    this == null -> Form.Expert
    this == RecordType.Text || this == RecordType.Contact -> Form.Inspect
    group == RecordGroup.Go || this == RecordType.Wifi -> Form.Protect
    group == RecordGroup.Share -> Form.Inspect
    group == RecordGroup.Connect -> Form.Expert
    else -> Form.Everyday
}

val RecordType?.icon: Int get() = this?.look?.icon ?: R.drawable.ic_nfc

/** Background, text and the stronger shape color for a full-width header. */
class HeroColors(val tone: Tone, val shape: Color, val track: Color, val button: Color)

@Composable
fun RecordType?.hero(): HeroColors {
    val x = Tagalong.extra
    fun mix(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)
    return when (val t = if (this == null) Tone(x.barMint, x.codeBackground) else tone()) {
        Tones.yellow -> HeroColors(t, x.secondaryStrong, mix(x.secondaryStrong, Color.Black, 0.16f), mix(t.container, Color.White, 0.45f))
        Tones.pink -> HeroColors(t, x.tertiaryStrong, mix(x.tertiaryStrong, Color.Black, 0.12f), mix(t.container, Color.White, 0.45f))
        Tones.green -> HeroColors(t, x.deep, mix(x.bar, x.barMint, 0.3f), x.deepButton)
        else -> Tone(x.barMint, x.codeBackground).let { HeroColors(it, mix(it.container, x.bar, 0.18f), mix(it.container, x.bar, 0.35f), mix(it.container, Color.White, 0.4f)) }
    }
}
