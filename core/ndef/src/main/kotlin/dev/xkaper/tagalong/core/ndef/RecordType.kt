package dev.xkaper.tagalong.core.ndef

import kotlinx.serialization.Serializable

enum class RecordGroup { Featured, Say, Go, Share, Connect }

enum class FieldKind { Line, Paragraph, Url, Email, Phone, Number, Password, Choice, DateTime, App, Hex }

enum class FieldId {
    Url, Network, Password, Security,
    Name, Organization, JobTitle, Phone, Email, Website, Address, Note,
    Text, Language, Subject, Body, Service, Username, Query, Content,
    Latitude, Longitude, Destination, TravelMode, Currency, Amount,
    Title, Start, End, Place, BloodType, Allergies, Medication, EmergencyContact,
    MacAddress, DeviceName, AppPackage, TaskJson, Method, Uri, MimeType, HexData,
}

@Serializable
data class FieldSpec(val id: FieldId, val kind: FieldKind, val required: Boolean = false, val choices: List<String> = emptyList())

private fun need(id: FieldId, kind: FieldKind) = FieldSpec(id, kind, required = true)
private fun may(id: FieldId, kind: FieldKind) = FieldSpec(id, kind)
private fun pick(id: FieldId, vararg choices: String) = FieldSpec(id, FieldKind.Choice, required = true, choices = choices.toList())

/** The 29 things a tag can hold. Each form in the app is drawn from [fields]. */
enum class RecordType(val group: RecordGroup, vararg val fields: FieldSpec) {
    Link(RecordGroup.Featured, need(FieldId.Url, FieldKind.Url)),
    Wifi(
        RecordGroup.Featured,
        need(FieldId.Network, FieldKind.Line), may(FieldId.Password, FieldKind.Password),
        pick(FieldId.Security, WifiSecurity.WPA2, WifiSecurity.WPA3, WifiSecurity.BOTH, WifiSecurity.OPEN),
    ),
    Contact(
        RecordGroup.Featured,
        need(FieldId.Name, FieldKind.Line), may(FieldId.Organization, FieldKind.Line), may(FieldId.JobTitle, FieldKind.Line),
        may(FieldId.Phone, FieldKind.Phone), may(FieldId.Email, FieldKind.Email), may(FieldId.Website, FieldKind.Url),
        may(FieldId.Address, FieldKind.Line), may(FieldId.Note, FieldKind.Paragraph),
    ),

    Text(RecordGroup.Say, need(FieldId.Text, FieldKind.Paragraph), may(FieldId.Language, FieldKind.Line)),
    Email(RecordGroup.Say, need(FieldId.Email, FieldKind.Email), may(FieldId.Subject, FieldKind.Line), may(FieldId.Body, FieldKind.Paragraph)),
    Message(RecordGroup.Say, need(FieldId.Phone, FieldKind.Phone), may(FieldId.Body, FieldKind.Paragraph)),
    Call(RecordGroup.Say, need(FieldId.Phone, FieldKind.Phone)),
    VideoCall(RecordGroup.Say, need(FieldId.Url, FieldKind.Url)),
    SocialProfile(RecordGroup.Say, FieldSpec(FieldId.Service, FieldKind.Choice, true, Social.services.keys.toList()), need(FieldId.Username, FieldKind.Line)),
    WebSearch(RecordGroup.Say, need(FieldId.Query, FieldKind.Line)),
    FromQr(RecordGroup.Say, need(FieldId.Content, FieldKind.Paragraph)),

    Location(RecordGroup.Go, need(FieldId.Latitude, FieldKind.Number), need(FieldId.Longitude, FieldKind.Number)),
    Address(RecordGroup.Go, need(FieldId.Address, FieldKind.Paragraph)),
    Directions(RecordGroup.Go, need(FieldId.Destination, FieldKind.Line), pick(FieldId.TravelMode, "driving", "walking", "bicycling", "transit")),
    NearbySearch(RecordGroup.Go, need(FieldId.Query, FieldKind.Line)),

    FileLink(RecordGroup.Share, need(FieldId.Url, FieldKind.Url)),
    Photo(RecordGroup.Share, need(FieldId.Url, FieldKind.Url)),
    Video(RecordGroup.Share, need(FieldId.Url, FieldKind.Url)),
    PayLink(RecordGroup.Share, need(FieldId.Url, FieldKind.Url)),
    Crypto(RecordGroup.Share, pick(FieldId.Currency, "bitcoin", "ethereum", "litecoin"), need(FieldId.Address, FieldKind.Line), may(FieldId.Amount, FieldKind.Number)),
    ReviewLink(RecordGroup.Share, need(FieldId.Url, FieldKind.Url)),
    CalendarEvent(
        RecordGroup.Share,
        need(FieldId.Title, FieldKind.Line), need(FieldId.Start, FieldKind.DateTime), may(FieldId.End, FieldKind.DateTime),
        may(FieldId.Place, FieldKind.Line), may(FieldId.Note, FieldKind.Paragraph),
    ),
    EmergencyInfo(
        RecordGroup.Share,
        need(FieldId.Name, FieldKind.Line), may(FieldId.BloodType, FieldKind.Line), may(FieldId.Allergies, FieldKind.Line),
        may(FieldId.Medication, FieldKind.Line), may(FieldId.EmergencyContact, FieldKind.Phone), may(FieldId.Note, FieldKind.Paragraph),
    ),

    Bluetooth(RecordGroup.Connect, need(FieldId.MacAddress, FieldKind.Line), may(FieldId.DeviceName, FieldKind.Line)),
    OpenApp(RecordGroup.Connect, need(FieldId.AppPackage, FieldKind.App)),
    Task(RecordGroup.Connect, need(FieldId.TaskJson, FieldKind.Paragraph)),
    Webhook(RecordGroup.Connect, need(FieldId.Url, FieldKind.Url), pick(FieldId.Method, "POST", "PUT", "GET")),
    CustomUri(RecordGroup.Connect, need(FieldId.Uri, FieldKind.Url)),
    Mime(RecordGroup.Connect, need(FieldId.MimeType, FieldKind.Line), may(FieldId.Text, FieldKind.Paragraph), may(FieldId.HexData, FieldKind.Hex)),
}

object WifiSecurity {
    const val WPA2 = "WPA2"
    const val WPA3 = "WPA3"
    const val BOTH = "WPA2 and 3"
    const val OPEN = "Open"
}

object Social {
    val services = linkedMapOf(
        "Instagram" to "https://www.instagram.com/",
        "YouTube" to "https://www.youtube.com/@",
        "TikTok" to "https://www.tiktok.com/@",
        "LinkedIn" to "https://www.linkedin.com/in/",
        "Facebook" to "https://www.facebook.com/",
        "X" to "https://x.com/",
        "GitHub" to "https://github.com/",
        "Telegram" to "https://t.me/",
        "WhatsApp" to "https://wa.me/",
    )
}

/** What the user typed for one record, before it is turned into bytes. */
@Serializable
data class Draft(val type: RecordType, val values: Map<FieldId, String> = emptyMap()) {
    operator fun get(id: FieldId): String = values[id].orEmpty()

    fun with(id: FieldId, value: String) = copy(values = values + (id to value))

    companion object {
        fun of(type: RecordType, vararg values: Pair<FieldId, String>) = Draft(type, values.toMap())

        /** A new form, with the first option chosen where there are options. */
        fun blank(type: RecordType) = Draft(type, type.fields.filter { it.choices.isNotEmpty() }.associate { it.id to it.choices.first() })
    }
}
