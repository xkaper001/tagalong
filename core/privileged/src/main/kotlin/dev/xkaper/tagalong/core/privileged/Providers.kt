package dev.xkaper.tagalong.core.privileged

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import dev.xkaper.tagalong.core.data.SettingsStore
import dev.xkaper.tagalong.core.system.ProviderKind
import dev.xkaper.tagalong.core.system.ProviderStatus
import dev.xkaper.tagalong.core.system.SwitchProvider
import dev.xkaper.tagalong.core.tasks.SystemSwitch
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.File
import javax.inject.Singleton

class ShizukuProvider(private val context: Context) : SwitchProvider {
    override val kind = ProviderKind.Shizuku
    private val lock = Mutex()
    private var service: ISwitchService? = null
    private val args by lazy { Shizuku.UserServiceArgs(ComponentName(context.packageName, SwitchService::class.java.name)).daemon(false).processNameSuffix("switches").version(1) }

    override fun supports(switch: SystemSwitch) = FixedCommand.supports(switch)

    override suspend fun status(): ProviderStatus = when {
        runCatching { Shizuku.pingBinder() }.getOrDefault(false) ->
            if (runCatching { !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)) ProviderStatus.Ready else ProviderStatus.NeedsAccess
        installed() -> ProviderStatus.NotRunning
        else -> ProviderStatus.Missing
    }

    private fun installed() = runCatching { context.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0) }.isSuccess

    override fun requestAccess() { runCatching { if (Shizuku.pingBinder() && !Shizuku.isPreV11()) Shizuku.requestPermission(1) } }

    override suspend fun set(switch: SystemSwitch, on: Boolean): Boolean = lock.withLock {
        val s = service?.takeIf { it.asBinder().pingBinder() } ?: connect() ?: return false
        withContext(Dispatchers.IO) { runCatching { s.run(FixedCommand.of(switch, on).ordinal) }.getOrDefault(false) }
    }

    private suspend fun connect(): ISwitchService? {
        val ready = CompletableDeferred<ISwitchService?>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder?) { ready.complete(binder?.takeIf { it.pingBinder() }?.let(ISwitchService.Stub::asInterface)) }
            override fun onServiceDisconnected(name: ComponentName) { service = null }
        }
        runCatching { Shizuku.bindUserService(args, connection) }.onFailure { return null }
        return withTimeoutOrNull(8_000) { ready.await() }.also { service = it }
    }
}

/** Only for phones that are already rooted, and only after the user turned it on in Settings. */
class RootProvider(private val context: Context, private val settings: SettingsStore) : SwitchProvider {
    override val kind = ProviderKind.Root
    override fun supports(switch: SystemSwitch) = FixedCommand.supports(switch)

    private fun su(): String? = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/debug_ramdisk/su", "/product/bin/su").firstOrNull { File(it).exists() }

    override suspend fun status(): ProviderStatus = when {
        !settings.now().useRoot -> ProviderStatus.TurnedOff
        su() == null -> ProviderStatus.Missing
        else -> ProviderStatus.Ready
    }

    override suspend fun set(switch: SystemSwitch, on: Boolean): Boolean = withContext(Dispatchers.IO) {
        val su = su() ?: return@withContext false
        val command = FixedCommand.of(switch, on)
        if (switch == SystemSwitch.Hotspot) {
            // The path comes from Android, not from the user. Quotes keep it in one piece.
            val apk = context.packageCodePath
            if ('\'' in apk) return@withContext false
            FixedCommand.exec(listOf(su, "-c", "CLASSPATH='$apk' app_process / ${HotspotMain::class.java.name} ${if (on) "on" else "off"}"))
        } else command.waysFor(Build.VERSION.SDK_INT).any { FixedCommand.exec(listOf(su, "-c", it.joinToString(" "))) }
    }
}

@Module
@InstallIn(SingletonComponent::class)
object PrivilegedModule {
    @Provides @Singleton fun shizuku(@ApplicationContext c: Context) = ShizukuProvider(c)
    @Provides @IntoSet fun shizukuSwitch(p: ShizukuProvider): SwitchProvider = p
    @Provides @IntoSet fun root(@ApplicationContext c: Context, s: SettingsStore): SwitchProvider = RootProvider(c, s)
}
