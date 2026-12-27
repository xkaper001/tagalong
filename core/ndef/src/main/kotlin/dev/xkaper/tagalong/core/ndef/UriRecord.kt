package dev.xkaper.tagalong.core.ndef

/** NFC Forum URI record type definition, table 3: one byte stands for a common beginning. */
object UriRecord {
    val prefixes = listOf(
        "", "http://www.", "https://www.", "http://", "https://", "tel:", "mailto:",
        "ftp://anonymous:anonymous@", "ftp://ftp.", "ftps://", "sftp://", "smb://", "nfs://", "ftp://", "dav://",
        "news:", "telnet://", "imap:", "rtsp://", "urn:", "pop:", "sip:", "sips:", "tftp:", "btspp://", "btl2cap://",
        "btgoep://", "tcpobex://", "irdaobex://", "file://", "urn:epc:id:", "urn:epc:tag:", "urn:epc:pat:",
        "urn:epc:raw:", "urn:epc:", "urn:nfc:",
    )
    private val type = "U".encodeToByteArray()

    fun encode(uri: String): NdefRecord {
        val code = prefixes.indices.filter { uri.startsWith(prefixes[it]) }.maxBy { prefixes[it].length }
        return NdefRecord(Tnf.WELL_KNOWN, type, byteArrayOf(code.toByte()) + uri.substring(prefixes[code].length).encodeToByteArray())
    }

    fun decode(record: NdefRecord): String? = when {
        record.tnf == Tnf.WELL_KNOWN && record.type.contentEquals(type) && record.payload.isNotEmpty() ->
            prefixes.getOrElse(record.payload[0].u()) { "" } + record.payload.copyOfRange(1, record.payload.size).decodeToString()
        record.tnf == Tnf.ABSOLUTE_URI -> record.type.decodeToString()
        else -> null
    }
}

/** NFC Forum Text record type definition. */
object TextRecord {
    private val type = "T".encodeToByteArray()

    fun encode(text: String, language: String = "en"): NdefRecord {
        val lang = language.ifBlank { "en" }.encodeToByteArray().let { if (it.size > 63) it.copyOf(63) else it }
        return NdefRecord(Tnf.WELL_KNOWN, type, byteArrayOf(lang.size.toByte()) + lang + text.encodeToByteArray())
    }

    /** Text and its language, or null when this is not a readable text record. */
    fun decode(record: NdefRecord): Pair<String, String>? {
        if (record.tnf != Tnf.WELL_KNOWN || !record.type.contentEquals(type) || record.payload.isEmpty()) return null
        val status = record.payload[0].u()
        val langLength = status and 0x3F
        if (1 + langLength > record.payload.size) return null
        val language = record.payload.copyOfRange(1, 1 + langLength).decodeToString()
        val body = record.payload.copyOfRange(1 + langLength, record.payload.size)
        return (if (status and 0x80 != 0) decodeUtf16(body) else body.decodeToString()) to language
    }

    private fun decodeUtf16(bytes: ByteArray): String {
        var start = 0
        var little = false
        if (bytes.size >= 2) {
            val mark = (bytes[0].u() shl 8) or bytes[1].u()
            if (mark == 0xFEFF) start = 2
            if (mark == 0xFFFE) { start = 2; little = true }
        }
        return buildString {
            var i = start
            while (i + 1 < bytes.size) {
                val a = bytes[i].u(); val b = bytes[i + 1].u()
                append((if (little) (b shl 8) or a else (a shl 8) or b).toChar())
                i += 2
            }
        }
    }
}
