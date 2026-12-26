package com.tagalong.app

import androidx.compose.runtime.Composable
import com.tagalong.core.nfc.NfcController
import com.tagalong.core.nfc.TagWorkbench

/** Simulated tags exist in debug builds only. */
@Suppress("UNUSED_PARAMETER")
@Composable
fun FakeTaps(bench: TagWorkbench, nfc: NfcController) = Unit
