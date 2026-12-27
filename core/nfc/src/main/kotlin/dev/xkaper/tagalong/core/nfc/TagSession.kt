package dev.xkaper.tagalong.core.nfc

import dev.xkaper.tagalong.core.chips.TagIdentity

/** The tag left the field. */
class TagLostException(cause: Throwable? = null) : Exception("The tag moved away", cause)

/** The tag answered "no". After this the tag needs [TagSession.reconnect]. */
class TagRefusedException(message: String = "The tag refused") : Exception(message)

/** A tag that is touching the phone now. Real and simulated tags look the same from here. */
interface TagSession {
    val identity: TagIdentity
    val maxTransceive: Int

    /** Sends raw bytes. Throws [TagLostException] or [TagRefusedException]. */
    suspend fun transceive(command: ByteArray): ByteArray

    /** Wakes the tag again after it refused a command. Password checks have to be repeated. */
    suspend fun reconnect()

    /** Android's own reading and writing of records, for tags without a page map. */
    val ndef: NdefAccess?
    val classic: ClassicAccess?
    val felicaSystemCode: Int? get() = null
    /** Whether the tag still touches the phone. Android reports yes or no, never how strong the signal is. */
    suspend fun isPresent(): Boolean
    fun close()
}

interface NdefAccess {
    val maxSize: Int
    val writable: Boolean
    val canLock: Boolean
    /** False when the tag has to be formatted before it can hold records. */
    val formatted: Boolean
    /** Bytes of the message that was on the tag when the phone found it. Null when there was none. */
    val foundSize: Int?

    /**
     * Android goes on reading [foundSize] bytes for as long as it holds the tag. So after a write that changed the size
     * this gives nothing, a cut message or an old one, and reconnecting does not help.
     * Throws [dev.xkaper.tagalong.core.ndef.NdefFormatException] when the bytes are not a message.
     */
    suspend fun read(): ByteArray?
    suspend fun write(message: ByteArray)
    suspend fun lock()
}

interface ClassicAccess {
    val sectorCount: Int
    suspend fun authenticate(sector: Int, key: ByteArray, keyB: Boolean): Boolean
    suspend fun readBlock(block: Int): ByteArray
    suspend fun writeBlock(block: Int, data: ByteArray)
}
