package com.fourteenzones.serveeasy.di

import com.fourteenzones.serveeasy.BuildConfig
import com.fourteenzones.serveeasy.core.data.config.EnvironmentConfig
import com.fourteenzones.serveeasy.core.data.sync.WidgetRefresher
import com.fourteenzones.serveeasy.widget.GlanceWidgetRefresher
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppConfigModule {
    @Provides
    @Singleton
    fun provideEnvironmentConfig(): EnvironmentConfig =
        EnvironmentConfig(
            initialBaseUrl = BuildConfig.BASE_URL,
            initialWebSocketUrl = BuildConfig.WS_URL,
            isMockBuild = BuildConfig.IS_MOCK_BUILD,
            isDebugBuild = BuildConfig.DEBUG,
        )
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AppBindingsModule {
    @Binds
    @Singleton
    abstract fun bindWidgetRefresher(impl: GlanceWidgetRefresher): WidgetRefresher
}
