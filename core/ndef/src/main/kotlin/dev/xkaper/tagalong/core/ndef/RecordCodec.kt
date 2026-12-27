package dev.xkaper.tagalong.core.ndef

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Turns forms into records and records back into forms. */
object RecordCodec {
    /**
     * NFC Forum external types are "domain:name". The domain follows the application ID,
     * so change both together before release.
     */
    const val EXTERNAL_DOMAIN = "dev.xkaper.tagalong"
    const val TASK_TYPE = "$EXTERNAL_DOMAIN:task"
    const val WEBHOOK_TYPE = "$EXTERNAL_DOMAIN:webhook"
    private const val APP_RECORD = "android.com:pkg"

    @Serializable
    private data class WebhookBody(val url: String, val method: String = "POST")

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val packageName = Regex("""[a-zA-Z]\w*(\.[a-zA-Z]\w*)+""")
    private val mimeType = Regex("""[\w!#$&^.+-]+/[\w!#$&^.+-]+""")
    private val scheme = Regex("""[a-zA-Z][a-zA-Z0-9+.-]*:.+""")
    private val phone = Regex("""\+?[0-9 ().\-*#,;]{2,}""")
    private val email = Regex("""[^@\s]+@[^@\s]+\.[^@\s]+""")

    /** Fields that still need attention before this record can be written. */
    fun problems(d: Draft): Set<FieldId> {
        val out = LinkedHashSet<FieldId>()
        for (f in d.type.fields) {
            val v = d[f.id].trim()
            if (v.isEmpty()) { if (f.required) out += f.id; continue }
            val ok = when (f.kind) {
                FieldKind.Url -> if (d.type == RecordType.CustomUri) scheme.matches(v) else isWebAddress(withScheme(v))
                FieldKind.Email -> email.matches(v)
                FieldKind.Phone -> phone.matches(v)
                FieldKind.Number -> v.toDoubleOrNull()?.let { !it.isNaN() && !it.isInfinite() } == true
                FieldKind.DateTime -> Calendar.isTime(v)
                FieldKind.App -> packageName.matches(v)
                FieldKind.Hex -> v.hexToBytesOrNull() != null
                FieldKind.Choice -> v in f.choices
                else -> true
            }
            if (!ok) out += f.id
        }
        when (d.type) {
            RecordType.Wifi -> {
                if (d[FieldId.Network].encodeToByteArray().size > 32) out += FieldId.Network
                if (d[FieldId.Security] != WifiSecurity.OPEN && d[FieldId.Password].length !in 8..64) out += FieldId.Password
            }
            RecordType.Location -> {
                if ((d[FieldId.Latitude].toDoubleOrNull() ?: 0.0) !in -90.0..90.0) out += FieldId.Latitude
                if ((d[FieldId.Longitude].toDoubleOrNull() ?: 0.0) !in -180.0..180.0) out += FieldId.Longitude
            }
            RecordType.Bluetooth -> if (d[FieldId.MacAddress].hexToBytesOrNull()?.size != 6) out += FieldId.MacAddress
            RecordType.Mime -> if (!mimeType.matches(d[FieldId.MimeType].trim())) out += FieldId.MimeType
            RecordType.Webhook -> if (!withScheme(d[FieldId.Url]).startsWith("https://", true)) out += FieldId.Url
            else -> Unit
        }
        return out
    }

    fun encode(d: Draft): NdefRecord {
        fun v(id: FieldId) = d[id].trim()
        return when (d.type) {
            RecordType.Link, RecordType.VideoCall, RecordType.FileLink, RecordType.Photo, RecordType.Video,
            RecordType.PayLink, RecordType.ReviewLink -> UriRecord.encode(withScheme(v(FieldId.Url)))
            RecordType.Wifi -> mime(WifiConfig.MIME, WifiConfig.encode(
                WifiConfig.Network(d[FieldId.Network], d[FieldId.Password], d[FieldId.Security] == WifiSecurity.OPEN)))
            RecordType.Contact -> mime(VCard.MIME, VCard.encode(d).encodeToByteArray())
            RecordType.Text -> TextRecord.encode(d[FieldId.Text], v(FieldId.Language))
            RecordType.Email -> UriRecord.encode("mailto:" + v(FieldId.Email) + query("subject" to d[FieldId.Subject], "body" to d[FieldId.Body]))
            RecordType.Message -> UriRecord.encode("sms:" + dial(v(FieldId.Phone)) + query("body" to d[FieldId.Body]))
            RecordType.Call -> UriRecord.encode("tel:" + dial(v(FieldId.Phone)))
            RecordType.SocialProfile -> UriRecord.encode(
                Social.services.getValue(d[FieldId.Service]) + percentEncode(v(FieldId.Username).removePrefix("@")))
            RecordType.WebSearch -> UriRecord.encode("https://www.google.com/search?q=" + percentEncode(v(FieldId.Query)))
            RecordType.FromQr -> encode(QrContent.toDraft(d[FieldId.Content]))
            RecordType.Location -> UriRecord.encode("geo:${v(FieldId.Latitude)},${v(FieldId.Longitude)}")
            RecordType.Address -> UriRecord.encode("geo:0,0?q=" + percentEncode(v(FieldId.Address)))
            RecordType.Directions -> UriRecord.encode("https://www.google.com/maps/dir/?api=1&destination=" +
                percentEncode(v(FieldId.Destination)) + "&travelmode=" + d[FieldId.TravelMode])
            RecordType.NearbySearch -> UriRecord.encode("https://www.google.com/maps/search/?api=1&query=" + percentEncode(v(FieldId.Query)))
            RecordType.Crypto -> UriRecord.encode(d[FieldId.Currency] + ":" + v(FieldId.Address) +
                if (v(FieldId.Amount).isEmpty()) "" else (if (d[FieldId.Currency] == "ethereum") "?value=" else "?amount=") + v(FieldId.Amount))
            RecordType.CalendarEvent -> mime(Calendar.MIME, Calendar.encode(d).encodeToByteArray())
            RecordType.EmergencyInfo -> TextRecord.encode(Emergency.encode(d))
            RecordType.Bluetooth -> mime(BluetoothOob.MIME, BluetoothOob.encode(BluetoothOob.Device(v(FieldId.MacAddress), v(FieldId.DeviceName))))
            RecordType.OpenApp -> external(APP_RECORD, v(FieldId.AppPackage).encodeToByteArray())
            RecordType.Task -> external(TASK_TYPE, d[FieldId.TaskJson].encodeToByteArray())
            RecordType.Webhook -> external(WEBHOOK_TYPE,
                json.encodeToString(WebhookBody.serializer(), WebhookBody(withScheme(v(FieldId.Url)), d[FieldId.Method])).encodeToByteArray())
            RecordType.CustomUri -> UriRecord.encode(v(FieldId.Uri))
            RecordType.Mime -> mime(v(FieldId.MimeType), d[FieldId.HexData].takeIf { it.isNotBlank() }?.hexToBytesOrNull()
                ?: d[FieldId.Text].encodeToByteArray())
        }
    }

    /** Null means a record this app has no form for. It is still kept and shown as raw data. */
    fun decode(r: NdefRecord): Draft? {
        UriRecord.decode(r)?.let { return decodeUri(it) }
        TextRecord.decode(r)?.let { (text, language) ->
            return Emergency.decode(text) ?: draftOf(RecordType.Text, FieldId.Text to text, FieldId.Language to language)
        }
        val name = r.typeName.lowercase()
        if (r.tnf == Tnf.EXTERNAL) return when (name) {
            APP_RECORD -> draftOf(RecordType.OpenApp, FieldId.AppPackage to r.payload.decodeToString())
            TASK_TYPE -> draftOf(RecordType.Task, FieldId.TaskJson to r.payload.decodeToString())
            WEBHOOK_TYPE -> runCatching { json.decodeFromString(WebhookBody.serializer(), r.payload.decodeToString()) }.getOrNull()
                ?.let { draftOf(RecordType.Webhook, FieldId.Url to it.url, FieldId.Method to it.method) }
            else -> null
        }
        if (r.tnf != Tnf.MIME) return null
        val special = when (name.substringBefore(';').trim()) {
            WifiConfig.MIME -> WifiConfig.decode(r.payload)?.let {
                draftOf(RecordType.Wifi, FieldId.Network to it.ssid, FieldId.Password to it.password,
                    FieldId.Security to if (it.open) WifiSecurity.OPEN else WifiSecurity.WPA2)
            }
            in VCard.mimes -> VCard.decode(r.payload.decodeToString())
            Calendar.MIME, "text/x-vcalendar" -> Calendar.decode(r.payload.decodeToString())
            BluetoothOob.MIME -> BluetoothOob.decode(r.payload)?.let {
                draftOf(RecordType.Bluetooth, FieldId.MacAddress to it.mac, FieldId.DeviceName to it.name)
            }
            else -> null
        }
        if (special != null) return special
        val text = runCatching { r.payload.decodeToString(throwOnInvalidSequence = true) }.getOrNull()
            ?.takeIf { s -> s.none { it < ' ' && it !in "\r\n\t" } }
        return if (text != null) draftOf(RecordType.Mime, FieldId.MimeType to r.typeName, FieldId.Text to text)
        else draftOf(RecordType.Mime, FieldId.MimeType to r.typeName, FieldId.HexData to r.payload.toHex())
    }

    fun decodeUri(uri: String): Draft {
        val lower = uri.lowercase()
        val rest = uri.substringAfter(':')
        val query = parseQuery(uri)
        when (lower.substringBefore(':')) {
            "tel" -> return draftOf(RecordType.Call, FieldId.Phone to rest)
            "mailto" -> return draftOf(RecordType.Email, FieldId.Email to percentDecode(rest.substringBefore('?')),
                FieldId.Subject to query["subject"].orEmpty(), FieldId.Body to query["body"].orEmpty())
            "sms", "smsto" -> return draftOf(RecordType.Message, FieldId.Phone to rest.substringBefore('?'), FieldId.Body to query["body"].orEmpty())
            "geo" -> {
                query["q"]?.let { return draftOf(RecordType.Address, FieldId.Address to it) }
                val parts = rest.substringBefore('?').substringBefore(';').split(',')
                if (parts.size >= 2 && parts.take(2).all { it.toDoubleOrNull() != null })
                    return draftOf(RecordType.Location, FieldId.Latitude to parts[0], FieldId.Longitude to parts[1])
            }
            "bitcoin", "ethereum", "litecoin" -> return draftOf(RecordType.Crypto, FieldId.Currency to lower.substringBefore(':'),
                FieldId.Address to rest.substringBefore('?'), FieldId.Amount to (query["amount"] ?: query["value"]).orEmpty())
            "http", "https" -> return decodeWeb(uri, query)
        }
        return draftOf(RecordType.CustomUri, FieldId.Uri to uri)
    }

    private fun decodeWeb(uri: String, query: Map<String, String>): Draft {
        val afterScheme = uri.substringAfter("://")
        val host = afterScheme.substringBefore('/').substringBefore('?').lowercase().removePrefix("www.")
        val path = afterScheme.substringAfter('/', "").substringBefore('?').substringBefore('#')
        if (host == "google.com" && path == "search" && !query["q"].isNullOrEmpty()) return draftOf(RecordType.WebSearch, FieldId.Query to query.getValue("q"))
        if (host == "google.com" && path.trimEnd('/') == "maps/dir" && !query["destination"].isNullOrEmpty()) {
            return draftOf(RecordType.Directions, FieldId.Destination to query.getValue("destination"),
                FieldId.TravelMode to (query["travelmode"]?.takeIf { it in listOf("driving", "walking", "bicycling", "transit") } ?: "driving"))
        }
        if (host == "google.com" && path.trimEnd('/') == "maps/search" && !query["query"].isNullOrEmpty())
            return draftOf(RecordType.NearbySearch, FieldId.Query to query.getValue("query"))
        Social.services.entries.firstOrNull { uri.startsWith(it.value) }?.let { (service, start) ->
            val user = uri.removePrefix(start).trimEnd('/')
            if (user.isNotEmpty() && user.none { it in "/?#=" }) return draftOf(RecordType.SocialProfile, FieldId.Service to service, FieldId.Username to percentDecode(user))
        }
        fun hostIn(vararg hosts: String) = hosts.any { host == it || host.endsWith(".$it") }
        val extension = path.substringAfterLast('/').substringAfterLast('.', "").lowercase()
        val type = when {
            hostIn("meet.google.com", "zoom.us", "teams.microsoft.com", "teams.live.com", "meet.jit.si", "whereby.com") -> RecordType.VideoCall
            hostIn("g.page") && path.endsWith("review") || host == "search.google.com" && path == "local/writereview" -> RecordType.ReviewLink
            hostIn("paypal.me", "cash.app", "venmo.com", "revolut.me", "ko-fi.com", "buymeacoffee.com") -> RecordType.PayLink
            hostIn("youtu.be", "vimeo.com") || host == "youtube.com" && path == "watch" || extension in setOf("mp4", "mov", "webm", "mkv") -> RecordType.Video
            hostIn("photos.app.goo.gl", "photos.google.com") || extension in setOf("jpg", "jpeg", "png", "gif", "webp", "avif", "heic") -> RecordType.Photo
            hostIn("drive.google.com", "dropbox.com", "1drv.ms") || extension in setOf("pdf", "zip", "docx", "xlsx", "pptx", "csv", "epub") -> RecordType.FileLink
            else -> RecordType.Link
        }
        return draftOf(type, FieldId.Url to uri)
    }

    /** One line that says what the record holds. Never includes a password. */
    fun summary(d: Draft): String = when (d.type) {
        RecordType.Link, RecordType.VideoCall, RecordType.FileLink, RecordType.Photo, RecordType.Video, RecordType.PayLink,
        RecordType.ReviewLink, RecordType.Webhook -> d[FieldId.Url].removePrefix("https://").removePrefix("www.").trimEnd('/')
        RecordType.Wifi -> d[FieldId.Network]
        RecordType.Contact, RecordType.EmergencyInfo -> d[FieldId.Name]
        RecordType.Text -> d[FieldId.Text]
        RecordType.Email -> d[FieldId.Email]
        RecordType.Message, RecordType.Call -> d[FieldId.Phone]
        RecordType.SocialProfile -> "${d[FieldId.Username]} (${d[FieldId.Service]})"
        RecordType.WebSearch, RecordType.NearbySearch -> d[FieldId.Query]
        RecordType.FromQr -> d[FieldId.Content]
        RecordType.Location -> "${d[FieldId.Latitude]}, ${d[FieldId.Longitude]}"
        RecordType.Address -> d[FieldId.Address]
        RecordType.Directions -> d[FieldId.Destination]
        RecordType.Crypto -> d[FieldId.Address]
        RecordType.CalendarEvent -> d[FieldId.Title]
        RecordType.Bluetooth -> d[FieldId.DeviceName].ifEmpty { d[FieldId.MacAddress] }
        RecordType.OpenApp -> d[FieldId.AppPackage]
        RecordType.Task -> Regex("\"n\"\\s*:\\s*\"([^\"]*)\"").find(d[FieldId.TaskJson])?.groupValues?.get(1).orEmpty()
        RecordType.CustomUri -> d[FieldId.Uri]
        RecordType.Mime -> d[FieldId.MimeType]
    }.replace('\n', ' ').trim()

    fun withScheme(url: String): String {
        val t = url.trim()
        return if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*").matches(t)) t else "https://$t"
    }

    fun isWebAddress(url: String): Boolean {
        val m = Regex("""^https?://([^/\s?#]+)([/?#]\S*)?$""", RegexOption.IGNORE_CASE).matchEntire(url) ?: return false
        val host = m.groupValues[1].substringAfterLast('@').substringBefore(':')
        return host.isNotEmpty() && !host.startsWith('.') && !host.endsWith('.')
    }

    private fun mime(type: String, payload: ByteArray) = NdefRecord(Tnf.MIME, type.encodeToByteArray(), payload)
    private fun external(type: String, payload: ByteArray) = NdefRecord(Tnf.EXTERNAL, type.encodeToByteArray(), payload)
    private fun dial(number: String) = number.filter { it.isDigit() || it in "+*#,;" }

    private fun query(vararg pairs: Pair<String, String>): String {
        val set = pairs.filter { it.second.isNotBlank() }
        return if (set.isEmpty()) "" else set.joinToString("&", prefix = "?") { "${it.first}=${percentEncode(it.second)}" }
    }

    private fun parseQuery(uri: String): Map<String, String> =
        uri.substringAfter('?', "").substringBefore('#').split('&').filter { '=' in it }
            .associate { it.substringBefore('=').lowercase() to percentDecode(it.substringAfter('='), plusIsSpace = uri.startsWith("http")) }
}

/** QR codes carry the same things in slightly different clothes. */
object QrContent {
    fun toDraft(text: String): Draft {
        val t = text.trim()
        if (t.startsWith("WIFI:", ignoreCase = true)) wifi(t.substring(5))?.let { return it }
        VCard.decode(t)?.let { return it }
        Calendar.decode(t)?.let { return it }
        if (t.startsWith("SMSTO:", ignoreCase = true)) {
            val parts = t.substring(6).split(':', limit = 2)
            return draftOf(RecordType.Message, FieldId.Phone to parts[0], FieldId.Body to parts.getOrElse(1) { "" })
        }
        val known = listOf("http://", "https://", "tel:", "mailto:", "sms:", "geo:", "bitcoin:", "ethereum:", "litecoin:")
        if (known.any { t.startsWith(it, ignoreCase = true) } && t.none(Char::isWhitespace)) return RecordCodec.decodeUri(t)
        return draftOf(RecordType.Text, FieldId.Text to text, FieldId.Language to "en")
    }

    /** Null when the record has no sensible QR form. */
    fun fromRecord(record: NdefRecord): String? {
        UriRecord.decode(record)?.let { return it }
        val d = RecordCodec.decode(record) ?: return null
        return when (d.type) {
            RecordType.Wifi -> {
                val open = d[FieldId.Security] == WifiSecurity.OPEN
                "WIFI:T:${if (open) "nopass" else "WPA"};S:${escape(d[FieldId.Network])};" + (if (open) "" else "P:${escape(d[FieldId.Password])};") + ";"
            }
            RecordType.Contact -> VCard.encode(d)
            RecordType.CalendarEvent -> Calendar.encode(d)
            RecordType.Text -> d[FieldId.Text]
            RecordType.EmergencyInfo -> Emergency.encode(d)
            else -> null
        }
    }

    private fun wifi(body: String): Draft? {
        val fields = HashMap<String, String>()
        val current = StringBuilder()
        var i = 0
        fun flush() {
            val s = current.toString(); current.clear()
            if (':' in s) fields[s.substringBefore(':').uppercase()] = s.substringAfter(':')
        }
        while (i < body.length) {
            when {
                body[i] == '\\' && i + 1 < body.length -> { current.append(body[i + 1]); i += 2 }
                body[i] == ';' -> { flush(); i++ }
                else -> current.append(body[i++])
            }
        }
        flush()
        val ssid = fields["S"]?.takeIf { it.isNotEmpty() } ?: return null
        val open = fields["T"].isNullOrEmpty() || fields["T"].equals("nopass", true)
        return draftOf(RecordType.Wifi, FieldId.Network to ssid, FieldId.Password to fields["P"].orEmpty(),
            FieldId.Security to if (open) WifiSecurity.OPEN else WifiSecurity.WPA2)
    }

    private fun escape(s: String) = buildString { s.forEach { if (it in "\\;,\":") append('\\'); append(it) } }
}
