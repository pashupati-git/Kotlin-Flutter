package com.fourteenzones.serveeasy

import android.app.Application
import android.os.StrictMode
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.fourteenzones.serveeasy.core.data.mock.MockApiServer
import com.fourteenzones.serveeasy.core.data.security.TokenManager
import com.fourteenzones.serveeasy.core.domain.repository.DeviceRepository
import com.fourteenzones.serveeasy.flutter.FlutterBridgeManager
import com.fourteenzones.serveeasy.notifications.NotificationChannels
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() =
            Configuration.Builder()
                .setWorkerFactory(workerFactory)
                .build()

    override fun onCreate() {
        if (BuildConfig.DEBUG) {
            enableStrictMode()
        }
        super.onCreate()

        NotificationChannels.createAll(this)

        // Start MockWebServer on Dispatchers.IO (StrictMode-clean)
        mockApiServer.startIfMock()

        // Pre-warm the cached FlutterEngine so opening Service Catalogue is instantaneous
        flutterBridgeManager.getOrCreateCachedEngine(this)

        // Ensure Keystore-backed session hydration begins off the main thread
        appScope.launch {
            tokenManager.awaitHydration()
            syncFcmTokenIfConfigured()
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

    private fun syncFcmTokenIfConfigured() {
        if (FirebaseApp.getApps(this).isEmpty()) return
        runCatching {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { fcmToken ->
                if (!fcmToken.isNullOrBlank()) {
                    appScope.launch {
                        deviceRepository.registerFcmToken(fcmToken)
                    }
                }
            }
        }
    }
}
