package dev.xkaper.tagalong.core.ndef

/**
 * Wi-Fi Simple Configuration credential (Wi-Fi Alliance WSC 2.0, section 12), the format Android reads from tags.
 *
 * The standard has flags for open and WPA2-Personal networks but none for WPA3. A WPA3 choice is therefore
 * written with the WPA2 flag, and the app says so. Phones use the same name and password either way.
 */
object WifiConfig {
    const val MIME = "application/vnd.wfa.wsc"
    private const val CREDENTIAL = 0x100E
    private const val NETWORK_INDEX = 0x1026
    private const val SSID = 0x1045
    private const val AUTH = 0x1003
    private const val ENCRYPTION = 0x100F
    private const val KEY = 0x1027
    private const val MAC = 0x1020
    private const val AUTH_OPEN = 0x0001
    private const val AUTH_WPA2 = 0x0020

    data class Network(val ssid: String, val password: String, val open: Boolean)

    fun encode(network: Network): ByteArray {
        val auth = if (network.open) AUTH_OPEN else AUTH_WPA2
        val encryption = if (network.open) 0x0001 else 0x0008
        val body = attribute(NETWORK_INDEX, byteArrayOf(1)) +
            attribute(SSID, network.ssid.encodeToByteArray()) +
            attribute(AUTH, short(auth)) +
            attribute(ENCRYPTION, short(encryption)) +
            attribute(KEY, if (network.open) ByteArray(0) else network.password.encodeToByteArray()) +
            attribute(MAC, ByteArray(6) { 0xFF.toByte() })
        return attribute(CREDENTIAL, body)
    }

    fun decode(bytes: ByteArray): Network? {
        val outer = attributes(bytes) ?: return null
        val inner = outer.firstOrNull { it.first == CREDENTIAL }?.let { attributes(it.second) } ?: outer
        val ssid = inner.firstOrNull { it.first == SSID }?.second ?: return null
        val auth = inner.firstOrNull { it.first == AUTH }?.second
        val key = inner.firstOrNull { it.first == KEY }?.second ?: ByteArray(0)
        val open = if (auth != null && auth.size == 2) ((auth[0].u() shl 8) or auth[1].u()) == AUTH_OPEN else key.isEmpty()
        return Network(ssid.decodeToString(), key.decodeToString(), open)
    }

    private fun attributes(bytes: ByteArray): List<Pair<Int, ByteArray>>? {
        val out = ArrayList<Pair<Int, ByteArray>>()
        var p = 0
        while (p < bytes.size) {
            if (p + 4 > bytes.size) return null
            val id = (bytes[p].u() shl 8) or bytes[p + 1].u()
            val length = (bytes[p + 2].u() shl 8) or bytes[p + 3].u()
            if (p + 4 + length > bytes.size) return null
            out += id to bytes.copyOfRange(p + 4, p + 4 + length)
            p += 4 + length
        }
        return out
    }

    private fun attribute(id: Int, value: ByteArray) = short(id) + short(value.size) + value
    private fun short(v: Int) = byteArrayOf((v ushr 8).toByte(), v.toByte())
}

/** Bluetooth out-of-band data (Bluetooth SIG / NFC Forum "Bluetooth Secure Simple Pairing Using NFC"). */
object BluetoothOob {
    const val MIME = "application/vnd.bluetooth.ep.oob"
    private const val SHORT_NAME = 0x08
    private const val FULL_NAME = 0x09

    data class Device(val mac: String, val name: String)

    fun encode(device: Device): ByteArray {
        val mac = requireNotNull(device.mac.hexToBytesOrNull()?.takeIf { it.size == 6 }) { "Bluetooth address" }
        val name = device.name.encodeToByteArray().let { if (it.size > 200) it.copyOf(200) else it }
        val eir = if (name.isEmpty()) ByteArray(0) else byteArrayOf((name.size + 1).toByte(), FULL_NAME.toByte()) + name
        val total = 2 + 6 + eir.size
        return byteArrayOf(total.toByte(), (total ushr 8).toByte()) + mac.reversedArray() + eir
    }

    fun decode(bytes: ByteArray): Device? {
        if (bytes.size < 8) return null
        val total = bytes[0].u() or (bytes[1].u() shl 8)
        if (total < 8 || total > bytes.size) return null
        val mac = bytes.copyOfRange(2, 8).reversedArray().toHex(":")
        var name = ""
        var p = 8
        while (p < total) {
            val length = bytes[p].u()
            if (length == 0) break
            if (p + 1 + length > total) return null
            val kind = bytes[p + 1].u()
            if (kind == FULL_NAME || (kind == SHORT_NAME && name.isEmpty())) name = bytes.copyOfRange(p + 2, p + 1 + length).decodeToString()
            p += 1 + length
        }
        return Device(mac, name)
    }
}

/** The shared line format of vCard (RFC 2426) and iCalendar (RFC 5545). */
internal object ContentLines {
    fun escape(s: String) = s.replace("\\", "\\\\").replace("\r\n", "\n").replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;")

    fun unescape(s: String) = buildString {
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 1 < s.length) {
                append(if (s[i + 1] == 'n' || s[i + 1] == 'N') '\n' else s[i + 1]); i += 2
            } else append(s[i++])
        }
    }

    /** Splits at unescaped semicolons, for N and ADR. */
    fun parts(s: String): List<String> {
        val out = arrayListOf(StringBuilder())
        var i = 0
        while (i < s.length) {
            when {
                s[i] == '\\' && i + 1 < s.length -> { out.last().append(s[i]).append(s[i + 1]); i += 2 }
                s[i] == ';' -> { out += StringBuilder(); i++ }
                else -> out.last().append(s[i++])
            }
        }
        return out.map { unescape(it.toString()) }
    }

    /** Name (without parameters, upper case) to raw value, folded lines joined. */
    fun parse(text: String): List<Pair<String, String>> =
        text.replace("\r\n", "\n").replace("\n ", "").replace("\n\t", "").split('\n').mapNotNull { line ->
            val colon = line.indexOf(':')
            if (colon <= 0) null
            else line.substring(0, colon).substringBefore(';').substringAfterLast('.').uppercase() to line.substring(colon + 1)
        }
}

object VCard {
    const val MIME = "text/vcard"
    val mimes = setOf(MIME, "text/x-vcard")

    fun encode(d: Draft): String = buildString {
        fun line(name: String, value: String) { if (value.isNotBlank()) append(name).append(':').append(ContentLines.escape(value.trim())).append("\r\n") }
        append("BEGIN:VCARD\r\nVERSION:3.0\r\n")
        val name = d[FieldId.Name].trim()
        append("N:").append(ContentLines.escape(name.substringAfterLast(' '))).append(';')
            .append(ContentLines.escape(name.substringBeforeLast(' ', ""))).append(";;;\r\n")
        line("FN", name)
        line("ORG", d[FieldId.Organization]); line("TITLE", d[FieldId.JobTitle])
        line("TEL", d[FieldId.Phone]); line("EMAIL", d[FieldId.Email]); line("URL", d[FieldId.Website])
        if (d[FieldId.Address].isNotBlank()) append("ADR:;;").append(ContentLines.escape(d[FieldId.Address].trim())).append(";;;;\r\n")
        line("NOTE", d[FieldId.Note])
        append("END:VCARD\r\n")
    }

    fun decode(text: String): Draft? {
        if (!text.trimStart().startsWith("BEGIN:VCARD", ignoreCase = true)) return null
        val lines = ContentLines.parse(text)
        fun first(name: String) = lines.firstOrNull { it.first == name }?.second?.let(ContentLines::unescape)?.trim().orEmpty()
        val n = lines.firstOrNull { it.first == "N" }?.second?.let(ContentLines::parts).orEmpty()
        val name = first("FN").ifEmpty { listOfNotNull(n.getOrNull(1), n.getOrNull(0)).filter(String::isNotBlank).joinToString(" ") }
        val address = lines.firstOrNull { it.first == "ADR" }?.second?.let(ContentLines::parts).orEmpty().filter(String::isNotBlank).joinToString(", ")
        return draftOf(
            RecordType.Contact, FieldId.Name to name, FieldId.Organization to first("ORG").trimEnd(';'), FieldId.JobTitle to first("TITLE"),
            FieldId.Phone to first("TEL"), FieldId.Email to first("EMAIL"), FieldId.Website to first("URL"),
            FieldId.Address to address, FieldId.Note to first("NOTE"),
        )
    }
}

/** One event. Times are "2026-03-14T09:30", without a zone, so they mean the reader's local time. */
object Calendar {
    const val MIME = "text/calendar"
    private val local = Regex("""(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})""")
    private val compact = Regex("""(\d{4})(\d{2})(\d{2})(?:T(\d{2})(\d{2})\d{0,2}Z?)?""")

    fun isTime(s: String): Boolean {
        val m = local.matchEntire(s.trim()) ?: return false
        val (_, month, day, hour, minute) = m.destructured
        return month.toInt() in 1..12 && day.toInt() in 1..31 && hour.toInt() in 0..23 && minute.toInt() in 0..59
    }

    fun encode(d: Draft): String = buildString {
        fun time(s: String) = s.trim().replace("-", "").replace(":", "") + "00"
        fun line(name: String, value: String) { if (value.isNotBlank()) append(name).append(':').append(ContentLines.escape(value.trim())).append("\r\n") }
        append("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\n")
        append("DTSTART:").append(time(d[FieldId.Start])).append("\r\n")
        if (d[FieldId.End].isNotBlank()) append("DTEND:").append(time(d[FieldId.End])).append("\r\n")
        line("SUMMARY", d[FieldId.Title]); line("LOCATION", d[FieldId.Place]); line("DESCRIPTION", d[FieldId.Note])
        append("END:VEVENT\r\nEND:VCALENDAR\r\n")
    }

    fun decode(text: String): Draft? {
        if (!text.contains("BEGIN:VEVENT", ignoreCase = true)) return null
        val lines = ContentLines.parse(text.substring(text.indexOf("BEGIN:VEVENT", ignoreCase = true)))
        fun first(name: String) = lines.firstOrNull { it.first == name }?.second?.let(ContentLines::unescape)?.trim().orEmpty()
        fun time(s: String): String {
            val (y, mo, d, h, mi) = compact.matchEntire(s)?.destructured ?: return ""
            return "$y-$mo-${d}T${h.ifEmpty { "00" }}:${mi.ifEmpty { "00" }}"
        }
        return draftOf(
            RecordType.CalendarEvent, FieldId.Title to first("SUMMARY"), FieldId.Start to time(first("DTSTART")),
            FieldId.End to time(first("DTEND")), FieldId.Place to first("LOCATION"), FieldId.Note to first("DESCRIPTION"),
        )
    }
}

/** Emergency info is plain text, so any phone can show it without this app. */
object Emergency {
    private const val HEADING = "EMERGENCY INFO"
    private val labels = listOf(
        FieldId.Name to "Name", FieldId.BloodType to "Blood type", FieldId.Allergies to "Allergies",
        FieldId.Medication to "Medication", FieldId.EmergencyContact to "Contact", FieldId.Note to "Note",
    )

    fun encode(d: Draft): String = (listOf(HEADING) + labels.filter { d[it.first].isNotBlank() }
        .map { (id, label) -> "$label: ${d[id].trim().replace('\n', ' ')}" }).joinToString("\n")

    fun decode(text: String): Draft? {
        val lines = text.lines()
        if (lines.firstOrNull()?.trim() != HEADING) return null
        return Draft(RecordType.EmergencyInfo, labels.mapNotNull { (id, label) ->
            lines.firstOrNull { it.startsWith("$label: ") }?.let { id to it.removePrefix("$label: ") }
        }.toMap())
    }
}

/** Leaves empty values out, so a decoded draft equals the one it was made from. */
internal fun draftOf(type: RecordType, vararg values: Pair<FieldId, String>) = Draft(type, values.filter { it.second.isNotEmpty() }.toMap())
