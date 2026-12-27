package dev.xkaper.tagalong.core.analytics

import android.app.Application
import android.content.pm.ApplicationInfo
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AnalyticsModule {
    @Provides @Singleton
    fun analytics(app: Application): Analytics = if (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) NoAnalytics else PostHogAnalytics(app)
}
