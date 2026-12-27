package dev.xkaper.tagalong.app

import androidx.compose.runtime.Composable
import dev.xkaper.tagalong.core.nfc.NfcController
import dev.xkaper.tagalong.core.nfc.TagWorkbench

/** Simulated tags exist in debug builds only. */
@Suppress("UNUSED_PARAMETER")
@Composable
fun FakeTaps(bench: TagWorkbench, nfc: NfcController) = Unit
