package dev.xkaper.tagalong.core.nfc

import android.nfc.NdefMessage
import android.nfc.Tag
import android.nfc.TagLostException as PlatformTagLost
import android.nfc.tech.IsoDep
import android.nfc.tech.MifareClassic
import android.nfc.tech.MifareUltralight
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.nfc.tech.NfcA
import android.nfc.tech.NfcB
import android.nfc.tech.NfcF
import android.nfc.tech.NfcV
import android.nfc.tech.TagTechnology
import dev.xkaper.tagalong.core.chips.TagIdentity
import dev.xkaper.tagalong.core.chips.Tech
import dev.xkaper.tagalong.core.chips.UltralightKind
import dev.xkaper.tagalong.core.ndef.NdefFormatException
import dev.xkaper.tagalong.core.ndef.u
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** A real tag. Android allows one open technology at a time, so [use] closes the last one first. */
class AndroidTagSession(private val tag: Tag, private val io: CoroutineDispatcher = Dispatchers.IO) : TagSession {
    private val techs: Set<Tech> = tag.techList.mapNotNull { name ->
        when (name) {
            NfcA::class.java.name -> Tech.NfcA
            NfcB::class.java.name -> Tech.NfcB
            NfcF::class.java.name -> Tech.NfcF
            NfcV::class.java.name -> Tech.NfcV
            IsoDep::class.java.name -> Tech.IsoDep
            Ndef::class.java.name -> Tech.Ndef
            NdefFormatable::class.java.name -> Tech.NdefFormatable
            MifareClassic::class.java.name -> Tech.MifareClassic
            MifareUltralight::class.java.name -> Tech.MifareUltralight
            else -> null
        }
    }.toSet()

    override val identity: TagIdentity = NfcA.get(tag).let { a ->
        TagIdentity(
            uid = tag.id ?: ByteArray(0), techs = techs, atqa = a?.atqa ?: ByteArray(0), sak = a?.sak?.toInt()?.and(0xFF),
            classicSize = MifareClassic.get(tag)?.size,
            ultralightType = when (MifareUltralight.get(tag)?.type) {
                MifareUltralight.TYPE_ULTRALIGHT -> UltralightKind.Plain
                MifareUltralight.TYPE_ULTRALIGHT_C -> UltralightKind.C
                else -> UltralightKind.NotReported
            },
        )
    }

    private val rawTech: TagTechnology? = IsoDep.get(tag) ?: NfcA.get(tag) ?: NfcV.get(tag) ?: NfcF.get(tag) ?: NfcB.get(tag)
    private var open: TagTechnology? = null

    override val maxTransceive: Int = ifCurrent(253) { when (val t = rawTech) {
        is NfcA -> t.maxTransceiveLength; is IsoDep -> t.maxTransceiveLength; is NfcV -> t.maxTransceiveLength
        is NfcF -> t.maxTransceiveLength; is NfcB -> t.maxTransceiveLength; else -> 253
    } }
    override val felicaSystemCode: Int? = NfcF.get(tag)?.systemCode?.takeIf { it.size == 2 }?.let { (it[0].u() shl 8) or it[1].u() }

    /**
     * These questions go to the NFC service, which refuses them once the tag has left or was touched again, for example
     * while the user picked an app. This session must still open then: its first command reports the tag as lost.
     */
    private inline fun <T> ifCurrent(otherwise: T, ask: () -> T): T = try { ask() } catch (_: SecurityException) { otherwise }

    private fun use(tech: TagTechnology) {
        if (open === tech && tech.isConnected) return
        runCatching { open?.close() }
        open = tech
        try { tech.connect() } catch (e: IOException) { throw TagLostException(e) }
    }

    override suspend fun transceive(command: ByteArray): ByteArray = onTag {
        val tech = rawTech ?: throw TagProblemException(Problem.Unsupported)
        use(tech)
        val answer = when (tech) {
            is NfcA -> tech.transceive(command); is IsoDep -> tech.transceive(command); is NfcV -> tech.transceive(command)
            is NfcF -> tech.transceive(command); is NfcB -> tech.transceive(command); else -> throw TagProblemException(Problem.Unsupported)
        }
        // Many phones report a refusal as one byte holding the 4 bit answer. A means yes.
        if (tech is NfcA && answer.size <= 1 && (answer.isEmpty() || answer[0].u() and 0x0F != 0x0A)) throw TagRefusedException()
        answer
    }

    override suspend fun reconnect() = onTag {
        runCatching { open?.close() }
        open = null
        use(rawTech ?: throw TagProblemException(Problem.Unsupported))
    }

    override suspend fun isPresent(): Boolean = withContext(io) { try { rawTech?.let { use(it); it.isConnected } == true } catch (_: Exception) { false } }

    override val ndef: NdefAccess? = if (Tech.Ndef in techs || Tech.NdefFormatable in techs) AndroidNdef() else null
    override val classic: ClassicAccess? = MifareClassic.get(tag)?.let(::AndroidClassic)

    override fun close() { runCatching { open?.close() } }

    /**
     * Android throws the same kind of error for "refused" and for "gone", except for its own TagLostException.
     * A quick reconnect tells them apart.
     */
    private suspend fun <T> onTag(block: () -> T): T = withContext(io) {
        try {
            block()
        } catch (e: PlatformTagLost) {
            throw if (stillThere()) TagRefusedException() else TagLostException(e)
        } catch (e: IOException) {
            throw if (stillThere()) TagRefusedException() else TagLostException(e)
        } catch (e: SecurityException) {
            // Android 13 and later: the tag object is out of date because the tag was touched again.
            throw TagLostException(e)
        } catch (e: android.nfc.FormatException) {
            throw TagProblemException(Problem.CheckFailed)
        }
    }

    private fun stillThere(): Boolean {
        val tech = rawTech ?: return false
        runCatching { open?.close() }
        open = null
        return try { tech.connect(); open = tech; tech.isConnected } catch (_: Exception) { runCatching { tech.close() }; false }
    }

    private inner class AndroidNdef : NdefAccess {
        private val ndef = Ndef.get(tag)
        override val formatted = ndef != null
        override val maxSize = ndef?.maxSize ?: 0
        override val writable = ndef?.isWritable ?: true
        override val canLock = ifCurrent(false) { ndef?.canMakeReadOnly() ?: false }

        override val foundSize = ndef?.cachedNdefMessage?.byteArrayLength

        override suspend fun read(): ByteArray? = onTag {
            try { ndef?.let { use(it); it.ndefMessage?.toByteArray() } } catch (_: android.nfc.FormatException) { throw NdefFormatException("Android could not read the message") }
        }

        override suspend fun write(message: ByteArray) = onTag {
            val platform = NdefMessage(message)
            if (ndef != null) { use(ndef); ndef.writeNdefMessage(platform) }
            else NdefFormatable.get(tag).let { use(it); it.format(platform) }
        }

        override suspend fun lock() = onTag {
            val n = ndef ?: throw TagProblemException(Problem.Unsupported)
            use(n)
            if (!n.makeReadOnly()) throw TagProblemException(Problem.Refused)
        }
    }

    private inner class AndroidClassic(private val card: MifareClassic) : ClassicAccess {
        override val sectorCount = card.sectorCount
        override suspend fun authenticate(sector: Int, key: ByteArray, keyB: Boolean): Boolean = onTag {
            use(card)
            if (keyB) card.authenticateSectorWithKeyB(sector, key) else card.authenticateSectorWithKeyA(sector, key)
        }
        override suspend fun readBlock(block: Int): ByteArray = onTag { use(card); card.readBlock(block) }
        override suspend fun writeBlock(block: Int, data: ByteArray) = onTag { use(card); card.writeBlock(block, data) }
    }
}
