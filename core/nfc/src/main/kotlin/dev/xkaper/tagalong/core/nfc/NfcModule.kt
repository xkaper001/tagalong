package dev.xkaper.tagalong.core.nfc

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NfcModule {
    @Provides @Singleton
    fun workbench() = TagWorkbench(CoroutineScope(SupervisorJob() + Dispatchers.Default))

    @Provides @Singleton
    fun controller(@ApplicationContext context: Context, workbench: TagWorkbench) = NfcController(context, workbench)
}
