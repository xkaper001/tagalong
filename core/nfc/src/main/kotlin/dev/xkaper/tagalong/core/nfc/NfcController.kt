package dev.xkaper.tagalong.core.nfc

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.cardemulation.CardEmulation
import android.os.Build
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Turns Android's NFC events into sessions for the workbench. */
class NfcController(private val context: Context, private val workbench: TagWorkbench) {
    private val adapter: NfcAdapter? = NfcAdapter.getDefaultAdapter(context)
    private val _status = MutableStateFlow(currentStatus())
    val status: StateFlow<NfcStatus> = _status.asStateFlow()
    private var activity: Activity? = null

    /** Quick settings can switch NFC while the app stays in front, and then nothing resumes. */
    private val switched = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { refresh(); apply() }
    }

    /** Android cannot act as a tag while the app is reading, so sharing pauses the reader. */
    private val _sharing = MutableStateFlow(false)
    val sharing: StateFlow<Boolean> = _sharing.asStateFlow()

    /** MIFARE Classic needs matching NFC hardware in the phone. Android announces it with this feature. */
    val supportsMifareClassic: Boolean get() = context.packageManager.hasSystemFeature("com.nxp.mifare")
    val canBeATag: Boolean get() = context.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)

    private fun currentStatus() = when (adapter?.isEnabled) { null -> NfcStatus.Missing; true -> NfcStatus.On; false -> NfcStatus.Off }

    fun refresh() { _status.value = currentStatus() }

    fun onResume(activity: Activity) {
        if (this.activity == null) {
            val filter = IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED)
            // Android's NFC service is a system app with an ID of its own, so "not exported" would shut it out. Only the system may send this action.
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(switched, filter, Context.RECEIVER_EXPORTED) else context.registerReceiver(switched, filter)
        }
        this.activity = activity
        refresh()
        apply()
    }

    fun onPause(activity: Activity) {
        adapter?.let { nfc -> runCatching { nfc.disableReaderMode(activity) } }
        if (canBeATag && adapter != null) runCatching { CardEmulation.getInstance(adapter).unsetPreferredService(activity) }
        if (this.activity != null) context.unregisterReceiver(switched)
        this.activity = null
    }

    fun setSharing(on: Boolean) {
        _sharing.value = on
        apply()
    }

    private fun apply() {
        val a = activity ?: return
        val nfc = adapter?.takeIf { it.isEnabled } ?: return
        if (_sharing.value) {
            nfc.disableReaderMode(a)
            if (canBeATag) runCatching { CardEmulation.getInstance(nfc).setPreferredService(a, ComponentName(context, TagHostService::class.java)) }
        } else {
            if (canBeATag) runCatching { CardEmulation.getInstance(nfc).unsetPreferredService(a) }
            val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or
                NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS
            val extras = Bundle().apply { putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 1000) }
            nfc.enableReaderMode(a, { tag -> workbench.onTag(AndroidTagSession(tag)) }, flags, extras)
        }
    }

    /** A tag that opened the app from outside. */
    fun onIntent(intent: Intent): Boolean {
        if (intent.action !in setOf(NfcAdapter.ACTION_NDEF_DISCOVERED, NfcAdapter.ACTION_TECH_DISCOVERED, NfcAdapter.ACTION_TAG_DISCOVERED)) return false
        // Opened again from the recent apps: Android repeats the old intent, but that tag is long gone.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return false
        val tag = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        workbench.onTag(AndroidTagSession(tag ?: return false))
        return true
    }

    /**
     * Where the antenna sits, as fractions of the phone's back seen from behind. Null when the phone does not say.
     * Android measures from the bottom left of the front, so the x value is mirrored for the back view.
     */
    fun antennaSpot(): AntennaSpot? {
        if (Build.VERSION.SDK_INT < 34) return null
        val info = runCatching { adapter?.nfcAntennaInfo }.getOrNull() ?: return null
        val antenna = info.availableNfcAntennas.firstOrNull() ?: return null
        if (info.deviceWidth <= 0 || info.deviceHeight <= 0) return null
        return AntennaSpot(
            (1f - antenna.locationX.toFloat() / info.deviceWidth).coerceIn(0f, 1f),
            (1f - antenna.locationY.toFloat() / info.deviceHeight).coerceIn(0f, 1f),
        )
    }
}

/** 0,0 is the top left corner of the back of the phone. */
data class AntennaSpot(val x: Float, val y: Float)
