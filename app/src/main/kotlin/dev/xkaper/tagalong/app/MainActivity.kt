package dev.xkaper.tagalong.app

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.xkaper.tagalong.core.analytics.Analytics
import dev.xkaper.tagalong.core.data.ScanDesk
import dev.xkaper.tagalong.core.data.SettingsStore
import dev.xkaper.tagalong.core.data.ThemeMode
import dev.xkaper.tagalong.core.designsystem.Palette
import dev.xkaper.tagalong.core.designsystem.Haptics
import dev.xkaper.tagalong.core.designsystem.LocalHaptics
import dev.xkaper.tagalong.core.designsystem.TagalongTheme
import dev.xkaper.tagalong.core.nfc.NfcController
import dev.xkaper.tagalong.core.nfc.TagWorkbench
import dev.xkaper.tagalong.core.system.Launcher
import dev.xkaper.tagalong.feature.scan.TagFeedback
import dev.xkaper.tagalong.feature.tag.RecordOpener
import dev.xkaper.tagalong.feature.tasks.TaskNotices
import dev.xkaper.tagalong.feature.tasks.TaskRuns
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class TagalongApp : Application() {
    @Inject lateinit var analytics: Analytics
    @Inject lateinit var bench: TagWorkbench
    /** For small work that outlives the screen that started it. */
    val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        background.launch { reportTagJobs(bench, analytics) }
    }
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var nfc: NfcController
    @Inject lateinit var bench: TagWorkbench
    @Inject lateinit var desk: ScanDesk
    @Inject lateinit var settings: SettingsStore
    @Inject lateinit var launcher: Launcher
    @Inject lateinit var opener: RecordOpener
    @Inject lateinit var analytics: Analytics
    @Inject lateinit var runs: TaskRuns

    private val haptics by lazy { Haptics.of(this) }
    /** The task to open: one whose notification was tapped, or one that a tag left for the app to run. */
    private var asked by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Only a fresh start. After a rotation the same intent would read the tag twice.
        if (savedInstanceState == null) open(intent)
        setContent {
            val s by settings.settings.collectAsStateWithLifecycle(null)
            // One frame of plain background until the theme is known, so the wrong one never flashes.
            val now = s ?: return@setContent
            SideEffect { haptics.on = now.buzz }
            val dark = when (now.theme) { ThemeMode.Light -> false; ThemeMode.Dark -> true; ThemeMode.Phone -> isSystemInDarkTheme() }
            TagalongTheme(Palette.entries.firstOrNull { it.name == now.palette } ?: Palette.Fern, dark) {
                CompositionLocalProvider(LocalHaptics provides haptics) {
                    AppFrame(bench, desk, settings, opener, analytics, asked) { asked = null }
                    TagFeedback(bench, settings)
                    FakeTaps(bench, nfc)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); open(intent) }
    private fun open(intent: Intent) {
        if (intent.action != TaskNotices.SHOW) nfc.onIntent(intent)
        else if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) asked = intent.getStringExtra(TaskNotices.EXTRA_TASK)?.let { (if (runs.takeForApp(it)) "tap:" else "live:") + it }
    }
    override fun onResume() { super.onResume(); nfc.onResume(this); launcher.foreground.value = true }
    override fun onPause() { launcher.foreground.value = false; nfc.onPause(this); super.onPause() }
}
