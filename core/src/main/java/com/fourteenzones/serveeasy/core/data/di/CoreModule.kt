package com.fourteenzones.serveeasy.core.data.di

import android.content.Context
import androidx.room.Room
import com.fourteenzones.serveeasy.core.data.config.EnvironmentConfig
import com.fourteenzones.serveeasy.core.data.local.ServeEasyDatabase
import com.fourteenzones.serveeasy.core.data.local.dao.BookingDao
import com.fourteenzones.serveeasy.core.data.local.dao.PendingSyncOpDao
import com.fourteenzones.serveeasy.core.data.remote.ServeEasyApi
import com.fourteenzones.serveeasy.core.data.remote.interceptor.AuthInterceptor
import com.fourteenzones.serveeasy.core.data.remote.interceptor.TokenAuthenticator
import com.fourteenzones.serveeasy.core.data.repository.AuthRepositoryImpl
import com.fourteenzones.serveeasy.core.data.repository.BookingRepositoryImpl
import com.fourteenzones.serveeasy.core.data.repository.DeviceRepositoryImpl
import com.fourteenzones.serveeasy.core.data.repository.LocationRepositoryImpl
import com.fourteenzones.serveeasy.core.data.sync.SyncScheduler
import com.fourteenzones.serveeasy.core.data.sync.WorkManagerSyncScheduler
import com.fourteenzones.serveeasy.core.data.telemetry.AnalyticsTracker
import com.fourteenzones.serveeasy.core.data.telemetry.AndroidConnectivityObserver
import com.fourteenzones.serveeasy.core.data.telemetry.ConnectivityObserver
import com.fourteenzones.serveeasy.core.data.telemetry.CrashReporter
import com.fourteenzones.serveeasy.core.data.telemetry.FcmTokenProvider
import com.fourteenzones.serveeasy.core.data.telemetry.FirebaseAnalyticsTracker
import com.fourteenzones.serveeasy.core.data.telemetry.FirebaseCrashReporter
import com.fourteenzones.serveeasy.core.data.telemetry.FirebaseFcmTokenProvider
import com.fourteenzones.serveeasy.core.domain.repository.AuthRepository
import com.fourteenzones.serveeasy.core.domain.repository.BookingRepository
import com.fourteenzones.serveeasy.core.domain.repository.DeviceRepository
import com.fourteenzones.serveeasy.core.domain.repository.LocationRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object CoreProvidersModule {
    @Provides
    @Singleton
    fun provideJson(): Json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            isLenient = true
        }

    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
    ): ServeEasyDatabase {
        return Room.databaseBuilder(
            context,
            ServeEasyDatabase::class.java,
            "serveeasy_ops.db",
        ).fallbackToDestructiveMigration(dropAllTables = true).build()
    }

    @Provides
    fun provideBookingDao(database: ServeEasyDatabase): BookingDao = database.bookingDao()

    @Provides
    fun providePendingSyncOpDao(database: ServeEasyDatabase): PendingSyncOpDao = database.pendingSyncOpDao()

    @Provides
    @Singleton
    fun provideOkHttpClient(
        authInterceptor: AuthInterceptor,
        tokenAuthenticator: TokenAuthenticator,
        environmentConfig: EnvironmentConfig,
    ): OkHttpClient {
        val logging =
            HttpLoggingInterceptor().apply {
                level =
                    if (environmentConfig.isDebugBuild) {
                        HttpLoggingInterceptor.Level.BODY
                    } else {
                        HttpLoggingInterceptor.Level.NONE
                    }
                // Never leak Authorization tokens into Logcat
                redactHeader("Authorization")
            }
        return OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS) // Keeps WebSocket alive behind NAT
            .addInterceptor(authInterceptor)
            .authenticator(tokenAuthenticator)
            .addInterceptor(logging)
            .build()
    }

    @Provides
    @Singleton
    fun provideRetrofit(
        okHttpClient: OkHttpClient,
        json: Json,
    ): Retrofit {
        // Placeholder host is dynamically rewritten by AuthInterceptor to EnvironmentConfig.baseUrl
        // so the mock build variant can bind MockWebServer to any free port at startup.
        return Retrofit.Builder()
            .baseUrl("http://${AuthInterceptor.PLACEHOLDER_HOST}/")
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
    }

    @Provides
    @Singleton
    fun provideServeEasyApi(retrofit: Retrofit): ServeEasyApi = retrofit.create(ServeEasyApi::class.java)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class CoreBindingsModule {
    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: AuthRepositoryImpl): AuthRepository

    @Binds
    @Singleton
    abstract fun bindBookingRepository(impl: BookingRepositoryImpl): BookingRepository

    @Binds
    @Singleton
    abstract fun bindLocationRepository(impl: LocationRepositoryImpl): LocationRepository

    @Binds
    @Singleton
    abstract fun bindDeviceRepository(impl: DeviceRepositoryImpl): DeviceRepository

    @Binds
    @Singleton
    abstract fun bindSyncScheduler(impl: WorkManagerSyncScheduler): SyncScheduler

    @Binds
    @Singleton
    abstract fun bindConnectivityObserver(impl: AndroidConnectivityObserver): ConnectivityObserver

    @Binds
    @Singleton
    abstract fun bindAnalyticsTracker(impl: FirebaseAnalyticsTracker): AnalyticsTracker

    @Binds
    @Singleton
    abstract fun bindCrashReporter(impl: FirebaseCrashReporter): CrashReporter

    @Binds
    @Singleton
    abstract fun bindFcmTokenProvider(impl: FirebaseFcmTokenProvider): FcmTokenProvider
}
