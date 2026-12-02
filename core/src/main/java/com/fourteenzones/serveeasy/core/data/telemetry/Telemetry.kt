package com.fourteenzones.serveeasy.core.data.telemetry

import android.content.Context
import android.os.Bundle
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.google.firebase.messaging.FirebaseMessaging
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Domain-friendly telemetry contract for Firebase Analytics events (Requirement 3.6).
 */
interface AnalyticsTracker {
    fun logEvent(
        name: String,
        params: Map<String, String> = emptyMap(),
    )

    fun logBookingStatusChanged(
        bookingId: String,
        fromStatus: String,
        toStatus: String,
    ) {
        logEvent(
            "booking_status_changed",
            mapOf(
                "booking_id" to bookingId,
                "from_status" to fromStatus,
                "to_status" to toStatus,
            ),
        )
    }

    fun logMapOpened(markerCount: Int) {
        logEvent("map_opened", mapOf("marker_count" to markerCount.toString()))
    }

    fun logServiceSaved(
        serviceId: String,
        isCreate: Boolean,
    ) {
        logEvent(
            "service_saved",
            mapOf("service_id" to serviceId, "mode" to if (isCreate) "create" else "update"),
        )
    }
}

/**
 * Contract for reporting non-fatal API exceptions and triggering debug-only Crashlytics test crashes.
 */
interface CrashReporter {
    fun recordNonFatal(
        throwable: Throwable,
        contextMessage: String? = null,
    )

    fun triggerTestCrash()
}

@Singleton
class FirebaseAnalyticsTracker
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : AnalyticsTracker {
        override fun logEvent(
            name: String,
            params: Map<String, String>,
        ) {
            Log.d(TAG, "Analytics event [$name]: $params")
            if (FirebaseApp.getApps(context).isEmpty()) return

            runCatching {
                val bundle =
                    Bundle().apply {
                        params.forEach { (key, value) -> putString(key, value) }
                    }
                FirebaseAnalytics.getInstance(context).logEvent(name, bundle)
            }
        }

        private companion object {
            const val TAG = "ServeEasyAnalytics"
        }
    }

@Singleton
class FirebaseCrashReporter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : CrashReporter {
        override fun recordNonFatal(
            throwable: Throwable,
            contextMessage: String?,
        ) {
            Log.w(TAG, "Non-fatal [${contextMessage.orEmpty()}]: ${throwable.message}", throwable)
            if (FirebaseApp.getApps(context).isEmpty()) return

            runCatching {
                val crashlytics = FirebaseCrashlytics.getInstance()
                if (!contextMessage.isNullOrBlank()) {
                    crashlytics.log(contextMessage)
                }
                crashlytics.recordException(throwable)
            }
        }

        override fun triggerTestCrash() {
            throw RuntimeException("ServeEasy Ops Debug Test Crash (Crashlytics verification)")
        }

        private companion object {
            const val TAG = "ServeEasyCrash"
        }
    }

interface FcmTokenProvider {
    suspend fun getFcmToken(): Result<String>
}

@Singleton
class FirebaseFcmTokenProvider
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : FcmTokenProvider {
        override suspend fun getFcmToken(): Result<String> {
            if (FirebaseApp.getApps(context).isEmpty()) {
                return Result.failure(IllegalStateException("Firebase is not configured (add app/google-services.json)."))
            }
            return suspendCancellableCoroutine { continuation ->
                FirebaseMessaging.getInstance().token
                    .addOnSuccessListener { token ->
                        if (continuation.isActive) {
                            Log.i(TAG, "FCM Token: $token")
                            continuation.resume(Result.success(token))
                        }
                    }
                    .addOnFailureListener { error ->
                        if (continuation.isActive) {
                            Log.e(TAG, "Failed to fetch FCM token", error)
                            continuation.resume(Result.failure(error))
                        }
                    }
            }
        }

        private companion object {
            const val TAG = "ServeEasyFCM"
        }
    }
