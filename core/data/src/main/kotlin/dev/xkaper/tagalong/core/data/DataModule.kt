package dev.xkaper.tagalong.core.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import dev.xkaper.tagalong.core.nfc.TagWorkbench
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides @Singleton fun vault(): Vault = KeystoreVault()
    @Provides @Singleton fun database(@ApplicationContext c: Context): TagalongDatabase = Room.databaseBuilder(c, TagalongDatabase::class.java, "tagalong.db").addMigrations(*TagalongDatabase.migrations).build()
    @Provides fun dao(db: TagalongDatabase): LibraryDao = db.dao()
    @Provides @Singleton fun library(dao: LibraryDao, vault: Vault) = Library(dao, vault)
    @Provides @Singleton fun secrets(dao: LibraryDao, vault: Vault) = Secrets(dao, vault)
    @Provides @Singleton fun backup(dao: LibraryDao, vault: Vault, library: Library, secrets: Secrets) = Backup(dao, vault, library, secrets)
    @Provides @Singleton fun settings(@ApplicationContext c: Context) = SettingsStore(PreferenceDataStoreFactory.create { c.preferencesDataStoreFile("settings") })
    @Provides @Singleton fun transport(): WebTransport = KtorTransport()
    @Provides @Singleton fun webhooks(@ApplicationContext c: Context, dao: LibraryDao, vault: Vault, transport: WebTransport) = WebhookQueue(dao, vault, transport, JobWebhookSchedule(c))
    @Provides @Singleton fun desk(workbench: TagWorkbench, library: Library, secrets: Secrets, settings: SettingsStore, webhooks: WebhookQueue) = ScanDesk(workbench, library, secrets, settings, webhooks)
}
