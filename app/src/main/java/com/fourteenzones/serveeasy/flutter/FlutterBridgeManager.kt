package com.fourteenzones.serveeasy.flutter

import android.content.Context
import android.os.StrictMode
import android.os.Trace
import com.fourteenzones.serveeasy.core.data.config.EnvironmentConfig
import com.fourteenzones.serveeasy.core.data.security.TokenManager
import com.fourteenzones.serveeasy.core.data.telemetry.AnalyticsTracker
import com.fourteenzones.serveeasy.core.data.telemetry.ConnectivityObserver
import com.fourteenzones.serveeasy.core.data.telemetry.CrashReporter
import com.fourteenzones.serveeasy.core.domain.repository.BookingRepository
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.embedding.engine.FlutterEngineCache
import io.flutter.embedding.engine.dart.DartExecutor
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates the cached [FlutterEngine] and custom Kotlin ↔ Flutter channels (Requirement 5):
 *
 * 1. [METHOD_CHANNEL]:
 *    - `getAuthConfig`: returns the current in-memory JWT token, baseUrl, user role, and user name
 *      from Keystore-backed [TokenManager]. Flutter keeps this only in RAM and never persists it.
 *    - `onServiceSaved`: notifies native Kotlin when a service is created/edited/toggled in Flutter
 *      so the native dashboard refreshes and Analytics logs `service_saved`.
 *    - `reportError`: forwards Flutter API failures to Firebase Crashlytics non-fatals.
 *
 * 2. [EVENT_CHANNEL]:
 *    - Streams `{ "isOnline": Boolean, "pendingCount": Int }` continuously into the Flutter module
 *      header whenever connectivity or Room's today-pending count changes.
 */
@Singleton
class FlutterBridgeManager
    @Inject
    constructor(
        private val environmentConfig: EnvironmentConfig,
        private val tokenManager: TokenManager,
        private val connectivityObserver: ConnectivityObserver,
        private val bookingRepository: BookingRepository,
        private val analyticsTracker: AnalyticsTracker,
        private val crashReporter: CrashReporter,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private var headerStreamJob: Job? = null

        private val _serviceSavedSignals = MutableSharedFlow<String>(extraBufferCapacity = 8)
        val serviceSavedSignals: SharedFlow<String> = _serviceSavedSignals.asSharedFlow()

        /**
         * Initializes and caches the single [FlutterEngine] used by [FlutterCatalogueActivity].
         * Uses [StrictMode.allowThreadDiskReads] strictly around engine creation because Flutter's
         * engine bootstrap extracts/checks asset bundles on the main thread (Looper assertion).
         */
        fun getOrCreateCachedEngine(applicationContext: Context): FlutterEngine {
            FlutterEngineCache.getInstance().get(ENGINE_ID)?.let { return it }

            Trace.beginSection("FlutterBridge.createEngine")
            val oldPolicy = StrictMode.allowThreadDiskReads()
            val engine =
                try {
                    FlutterEngine(applicationContext).apply {
                        dartExecutor.executeDartEntrypoint(DartExecutor.DartEntrypoint.createDefault())
                    }
                } finally {
                    StrictMode.setThreadPolicy(oldPolicy)
                    Trace.endSection()
                }

            attachChannels(engine)
            FlutterEngineCache.getInstance().put(ENGINE_ID, engine)
            return engine
        }

        private fun attachChannels(engine: FlutterEngine) {
            val messenger = engine.dartExecutor.binaryMessenger

            MethodChannel(messenger, METHOD_CHANNEL).setMethodCallHandler { call, result ->
                handleMethodCall(call, result)
            }

            EventChannel(messenger, EVENT_CHANNEL).setStreamHandler(
                object : EventChannel.StreamHandler {
                    override fun onListen(
                        arguments: Any?,
                        events: EventChannel.EventSink?,
                    ) {
                        headerStreamJob?.cancel()
                        if (events == null) return

                        val today = LocalDate.now().toString()
                        headerStreamJob =
                            scope.launch {
                                combine(
                                    connectivityObserver.isOnline,
                                    bookingRepository.observeTodayCounts(today),
                                ) { isOnline, counts ->
                                    mapOf(
                                        "isOnline" to isOnline,
                                        "pendingCount" to counts.pending,
                                    )
                                }.collect { payload ->
                                    events.success(payload)
                                }
                            }
                    }

                    override fun onCancel(arguments: Any?) {
                        headerStreamJob?.cancel()
                        headerStreamJob = null
                    }
                },
            )
        }

        private fun handleMethodCall(
            call: MethodCall,
            result: MethodChannel.Result,
        ) {
            when (call.method) {
                "getAuthConfig" -> {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            tokenManager.awaitHydration()
                            environmentConfig.awaitRuntimeReady()
                        }
                        val session = tokenManager.getCurrentSession()
                        result.success(
                            mapOf(
                                "token" to (session?.accessToken ?: ""),
                                "baseUrl" to environmentConfig.baseUrl,
                                "userName" to (session?.user?.name ?: ""),
                                "userRole" to (session?.user?.role?.name ?: ""),
                            ),
                        )
                    }
                }

                "onServiceSaved" -> {
                    val serviceId = call.argument<String>("serviceId") ?: "unknown"
                    val isCreate = call.argument<Boolean>("isCreate") ?: false
                    analyticsTracker.logServiceSaved(serviceId = serviceId, isCreate = isCreate)
                    _serviceSavedSignals.tryEmit(serviceId)
                    result.success(true)
                }

                "reportError" -> {
                    val message = call.argument<String>("message") ?: "Flutter module error"
                    crashReporter.recordNonFatal(IllegalStateException(message), "FlutterCatalogue")
                    result.success(true)
                }

                else -> result.notImplemented()
            }
        }

        companion object {
            const val ENGINE_ID = "serveeasy_catalogue_engine"
            const val METHOD_CHANNEL = "com.fourteenzones.serveeasy/catalogue_bridge"
            const val EVENT_CHANNEL = "com.fourteenzones.serveeasy/live_header"
        }
    }
