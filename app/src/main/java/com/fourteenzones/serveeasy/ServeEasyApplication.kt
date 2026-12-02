package com.fourteenzones.serveeasy

import android.app.Application
import android.os.StrictMode
import android.os.Trace
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.fourteenzones.serveeasy.core.data.mock.MockApiServer
import com.fourteenzones.serveeasy.core.data.security.TokenManager
import com.fourteenzones.serveeasy.core.data.telemetry.FcmTokenProvider
import com.fourteenzones.serveeasy.core.domain.repository.DeviceRepository
import com.fourteenzones.serveeasy.flutter.FlutterBridgeManager
import com.fourteenzones.serveeasy.notifications.NotificationChannels
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Application entry point configuring:
 * - Debug [StrictMode] policies (Requirement 4)
 * - Hilt-backed WorkManager [Configuration.Provider]
 * - Notification channels for FCM & foreground location service
 * - In-process [MockApiServer] startup on IO thread for the `mock` flavor
 * - Cached [io.flutter.embedding.engine.FlutterEngine] warm-up for instant catalogue launch
 */
@HiltAndroidApp
class ServeEasyApplication : Application(), Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var mockApiServer: MockApiServer

    @Inject lateinit var flutterBridgeManager: FlutterBridgeManager

    @Inject lateinit var tokenManager: TokenManager

    @Inject lateinit var deviceRepository: DeviceRepository

    @Inject lateinit var fcmTokenProvider: FcmTokenProvider

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() =
            Configuration.Builder()
                .setWorkerFactory(workerFactory)
                .build()

    override fun onCreate() {
        Trace.beginSection("ServeEasyApp.onCreate")
        try {
            if (BuildConfig.DEBUG) {
                enableStrictMode()
            }
            super.onCreate()

            NotificationChannels.createAll(this)

            // Start MockWebServer on Dispatchers.IO (StrictMode-clean)
            mockApiServer.startIfMock()

            // Note: FlutterEngine warm-up is deferred from Application.onCreate() to MainActivity's
            // MessageQueue IdleHandler so cold start reaches Frame #1 without Dart VM init overhead.

            // Register FCM token whenever an authenticated session becomes active
            appScope.launch {
                tokenManager.awaitHydration()
                tokenManager.session
                    .filterNotNull()
                    .distinctUntilChanged { old, new -> old.accessToken == new.accessToken }
                    .collect {
                        syncFcmTokenIfConfigured()
                    }
            }
        } finally {
            Trace.endSection()
        }
    }

    private fun enableStrictMode() {
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectAll()
                .penaltyLog()
                .build(),
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectActivityLeaks()
                .detectLeakedSqlLiteObjects()
                .penaltyLog()
                .build(),
        )
    }

    private suspend fun syncFcmTokenIfConfigured() {
        fcmTokenProvider.getFcmToken()
            .onSuccess { fcmToken ->
                if (BuildConfig.DEBUG) {
                    Log.i("ServeEasyFCM", "FCM Token: $fcmToken")
                }
                deviceRepository.registerFcmToken(fcmToken)
            }
            .onFailure { error ->
                if (BuildConfig.DEBUG) {
                    Log.w("ServeEasyFCM", "Skipping FCM registration: ${error.message}")
                }
            }
    }
}
