package dev.xkaper.tagalong.core.ndef

/** "04 A2 3B" style text. */
fun ByteArray.toHex(separator: String = ""): String =
    joinToString(separator) { (it.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0') }

/** Reads hex digits, ignoring spaces, colons and dashes. Returns null for anything else. */
fun String.hexToBytesOrNull(): ByteArray? {
    val clean = filterNot { it.isWhitespace() || it == ':' || it == '-' }
    if (clean.length % 2 != 0) return null
    val out = ByteArray(clean.length / 2)
    for (i in out.indices) {
        val high = hexDigit(clean[i * 2]) ?: return null
        val low = hexDigit(clean[i * 2 + 1]) ?: return null
        out[i] = ((high shl 4) or low).toByte()
    }
    return out
}

private fun hexDigit(c: Char): Int? = when (c) {
    in '0'..'9' -> c - '0'
    in 'a'..'f' -> c - 'a' + 10
    in 'A'..'F' -> c - 'A' + 10
    else -> null
}

fun Byte.u(): Int = toInt() and 0xFF

/** Percent-encodes everything outside RFC 3986 "unreserved", as UTF-8. */
fun percentEncode(text: String): String = buildString {
    for (b in text.encodeToByteArray()) {
        val c = b.u().toChar()
        if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-._~") append(c)
        else append('%').append(b.u().toString(16).uppercase().padStart(2, '0'))
    }
}

/** Undoes [percentEncode]. Broken escapes are kept as they are instead of failing. */
fun percentDecode(text: String, plusIsSpace: Boolean = false): String {
    val out = ArrayList<Byte>(text.length)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        val hex = if (c == '%' && i + 2 <= text.lastIndex) text.substring(i + 1, i + 3).hexToBytesOrNull() else null
        when {
            hex != null -> { out.add(hex[0]); i += 3 }
            c == '+' && plusIsSpace -> { out.add(' '.code.toByte()); i++ }
            else -> {
                val end = if (c.isHighSurrogate() && i + 1 < text.length) i + 2 else i + 1
                text.substring(i, end).encodeToByteArray().forEach(out::add)
                i = end
            }
        }
    }
    return out.toByteArray().decodeToString()
}
