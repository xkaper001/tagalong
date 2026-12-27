package dev.xkaper.tagalong.app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.xkaper.tagalong.core.chips.ChipModel
import dev.xkaper.tagalong.core.designsystem.*
import dev.xkaper.tagalong.core.designsystem.R as D
import dev.xkaper.tagalong.core.ndef.*
import dev.xkaper.tagalong.core.nfc.*

/** Tags made of bytes, for phones and emulators without NFC. They keep what is written to them until the app closes. */
private object Samples {
    private fun tag(chip: ChipModel, n: Int, vararg drafts: Draft): FakeTag {
        val t = FakeTag(chip, byteArrayOf(4, 0x51, n.toByte(), 0x22, 0x33, 0x44, 0x55))
        if (drafts.isEmpty()) return t
        val message = NdefCodec.encode(drafts.map(RecordCodec::encode))
        val tlv = (if (message.size < 255) byteArrayOf(3, message.size.toByte()) else byteArrayOf(3, -1, (message.size shr 8).toByte(), message.size.toByte())) + message + 0xFE.toByte()
        tlv.copyInto(t.memory, 16)
        return t
    }
    val all: List<Pair<String, FakeTag>> = listOf(
        "Link and Wi-Fi, NTAG215" to tag(ChipModel.Ntag215, 1, Draft.of(RecordType.Link, FieldId.Url to "https://example.com/hello"), Draft.of(RecordType.Wifi, FieldId.Network to "Test network", FieldId.Password to "example-password")),
        "Text, NTAG213" to tag(ChipModel.Ntag213, 2, Draft.of(RecordType.Text, FieldId.Text to "Hello from a test tag")),
        "Empty, NTAG216" to tag(ChipModel.Ntag216, 3),
        "Empty, NTAG213" to tag(ChipModel.Ntag213, 4),
        "Locked, NTAG213" to tag(ChipModel.Ntag213, 5, Draft.of(RecordType.Text, FieldId.Text to "This one is locked")).also { it.memory[10] = -1; it.memory[11] = -1; it.memory[15] = 0x0F; it.memory[160] = -1; it.memory[161] = -1 },
    )
}

/** Shows only while the phone's own NFC is missing or off. */
@Composable
fun FakeTaps(bench: TagWorkbench, nfc: NfcController) {
    val status by nfc.status.collectAsStateWithLifecycle()
    if (status == NfcStatus.On) return
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = 128.dp, end = 12.dp), Alignment.BottomEnd) {
        PillButton("Test tag", { open = true }, icon = D.drawable.ic_nfc, tone = Tones.pink)
    }
    if (open) Sheet({ open = false }, "Touch a test tag") {
        Segments(Samples.all) { (name, tag), shape -> ItemRow(name, shape, onClick = { open = false; bench.onTag(FakeTagSession(tag, delayMs = 25)) }, leading = { RowIcon(D.drawable.ic_nfc) }) }
        ItemRow("Pull away halfway", androidx.compose.foundation.shape.RoundedCornerShape(24.dp), subtitle = "The first tag, gone after 8 commands", onClick = { open = false; bench.onTag(FakeTagSession(Samples.all[0].second, loseAfter = 8, delayMs = 25)) }, leading = { RowIcon(D.drawable.ic_warning) })
    }
}
