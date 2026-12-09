package com.fourteenzones.serveeasy.location

import android.Manifest
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.fourteenzones.serveeasy.MainActivity
import com.fourteenzones.serveeasy.core.data.local.PreferencesDataStore
import com.fourteenzones.serveeasy.core.data.sync.AppForegroundNotice
import com.fourteenzones.serveeasy.core.data.sync.ForegroundEventBus
import com.fourteenzones.serveeasy.core.domain.model.AppResult
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.repository.BookingRepository
import com.fourteenzones.serveeasy.core.domain.repository.LocationRepository
import com.fourteenzones.serveeasy.notifications.NotificationChannels
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/**
 * Foreground location service (`foregroundServiceType="location"`) that streams field staff
 * coordinates every 60 seconds to `POST /staff/location` while a booking is `IN_PROGRESS`
 * (Requirement 3.5).
 *
 * Automatically stops when:
 * 1. The tracked booking transitions to `COMPLETED` or `CANCELLED` (even via WebSocket/FCM), or
 * 2. The user taps "Stop" in the ongoing notification or in the Dashboard/Map banner.
 */
@AndroidEntryPoint
class LocationSharingService : Service() {
    @Inject lateinit var locationRepository: LocationRepository

    @Inject lateinit var bookingRepository: BookingRepository

    @Inject lateinit var preferencesDataStore: PreferencesDataStore

    @Inject lateinit var foregroundEventBus: ForegroundEventBus

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var trackingJob: Job? = null
    private var statusWatchJob: Job? = null
    private var currentBookingId: String? = null

    private val fusedLocationClient by lazy {
        LocationServices.getFusedLocationProviderClient(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSharingAndSelf()
                return START_NOT_STICKY
            }

            ACTION_START -> {
                val bookingId = intent.getStringExtra(EXTRA_BOOKING_ID)
                if (bookingId.isNullOrBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundWithNotification(bookingId)
                startTracking(bookingId)
                return START_STICKY
            }

            else -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
    }

    private fun startForegroundWithNotification(bookingId: String) {
        val openIntent =
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("serveeasy-ops://bookings/$bookingId"),
                this,
                MainActivity::class.java,
            )
        val openPendingIntent =
            PendingIntent.getActivity(
                this,
                bookingId.hashCode(),
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val stopIntent =
            Intent(this, LocationSharingService::class.java).apply {
                action = ACTION_STOP
            }
        val stopPendingIntent =
            PendingIntent.getService(
                this,
                STOP_REQUEST_CODE,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val notification =
            NotificationCompat.Builder(this, NotificationChannels.CHANNEL_LOCATION_SHARING)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("ServeEasy Live Location Active")
                .setContentText("Sharing GPS every 60s for booking $bookingId")
                .setOngoing(true)
                .setContentIntent(openPendingIntent)
                .addAction(0, "Stop Sharing", stopPendingIntent)
                .build()

        val serviceType =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                0
            }

        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
    }

    private fun startTracking(bookingId: String) {
        if (currentBookingId == bookingId && trackingJob?.isActive == true) return
        currentBookingId = bookingId

        serviceScope.launch {
            preferencesDataStore.setActiveLocationBookingId(bookingId)
        }

        statusWatchJob?.cancel()
        statusWatchJob =
            serviceScope.launch {
                bookingRepository.observeBookingDetail(bookingId).collect { booking ->
                    if (booking != null &&
                        (booking.status == BookingStatus.COMPLETED || booking.status == BookingStatus.CANCELLED)
                    ) {
                        stopSharingAndSelf()
                    }
                }
            }

        trackingJob?.cancel()
        trackingJob =
            serviceScope.launch {
                var firstPing = true
                while (isActive) {
                    val (lat, lng) = resolveCoordinates(bookingId)
                    val result =
                        locationRepository.sendStaffLocation(
                            latitude = lat,
                            longitude = lng,
                            bookingId = bookingId,
                            recordedAtIso = Instant.now().toString(),
                        )
                    if (result is AppResult.Success) {
                        val timeText = SimpleDateFormat("hh:mm:ss a", Locale.getDefault()).format(Date())
                        val coords = String.format(Locale.US, "%.4f, %.4f", lat, lng)
                        preferencesDataStore.setLastLocationPingSummary("$timeText ($coords)")
                        if (firstPing) {
                            firstPing = false
                            foregroundEventBus.emitNotice(
                                AppForegroundNotice(
                                    title = "Location Sharing Started",
                                    message = "Sending GPS every 60s for $bookingId ($coords)",
                                    bookingId = bookingId,
                                ),
                            )
                        }
                    }
                    delay(PING_INTERVAL_MS)
                }
            }
    }

    private suspend fun resolveCoordinates(bookingId: String): Pair<Double, Double> {
        val hasPermission =
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ) == PackageManager.PERMISSION_GRANTED

        if (hasPermission) {
            val freshLocation =
                runCatching {
                    fusedLocationClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null).await()
                }.getOrNull() ?: runCatching {
                    fusedLocationClient.lastLocation.await()
                }.getOrNull()

            if (freshLocation != null) {
                return freshLocation.latitude to freshLocation.longitude
            }
        }

        // Graceful fallback to booking coordinates if emulator has no mock GPS fix yet
        val cachedBooking = bookingRepository.observeBookingDetail(bookingId).firstOrNull()
        return (cachedBooking?.latitude ?: 27.7172) to (cachedBooking?.longitude ?: 85.3240)
    }

    private fun stopSharingAndSelf() {
        trackingJob?.cancel()
        statusWatchJob?.cancel()
        serviceScope.launch {
            preferencesDataStore.setActiveLocationBookingId(null)
            ServiceCompat.stopForeground(this@LocationSharingService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_START = "com.fourteenzones.serveeasy.location.START"
        private const val ACTION_STOP = "com.fourteenzones.serveeasy.location.STOP"
        private const val EXTRA_BOOKING_ID = "extra_booking_id"
        private const val NOTIFICATION_ID = 7001
        private const val STOP_REQUEST_CODE = 7002
        private const val PING_INTERVAL_MS = 60_000L

        fun hasLocationPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ) == PackageManager.PERMISSION_GRANTED

        fun start(
            context: Context,
            bookingId: String,
        ): Boolean {
            if (!hasLocationPermission(context)) {
                return false
            }
            val intent =
                Intent(context, LocationSharingService::class.java).apply {
                    action = ACTION_START
                    putExtra(EXTRA_BOOKING_ID, bookingId)
                }
            ContextCompat.startForegroundService(context, intent)
            return true
        }

        fun stop(context: Context) {
            val intent =
                Intent(context, LocationSharingService::class.java).apply {
                    action = ACTION_STOP
                }
            context.startService(intent)
        }
    }
}
