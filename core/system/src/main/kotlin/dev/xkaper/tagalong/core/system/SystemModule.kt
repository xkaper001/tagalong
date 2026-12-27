package dev.xkaper.tagalong.core.system

import android.content.Context
import dev.xkaper.tagalong.core.tasks.StepExecutor
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object SystemModule {
    @Provides @IntoSet fun legacy(@ApplicationContext c: Context): SwitchProvider = LegacyProvider(c)
    @Provides @Singleton fun launcher(@ApplicationContext c: Context) = Launcher(c)
    @Provides @Singleton fun permissions(@ApplicationContext c: Context) = Permissions(c)
    @Provides @Singleton fun control(@ApplicationContext c: Context, providers: Set<@JvmSuppressWildcards SwitchProvider>, launcher: Launcher) = SystemControl(providers, AndroidSwitchReader(c), AndroidPanels(launcher))
    @Provides @Singleton fun androidExecutor(@ApplicationContext c: Context, control: SystemControl, permissions: Permissions, launcher: Launcher, web: WebAction) = AndroidStepExecutor(c, control, permissions, launcher, web)
    @Provides fun executor(android: AndroidStepExecutor): StepExecutor = android
}
