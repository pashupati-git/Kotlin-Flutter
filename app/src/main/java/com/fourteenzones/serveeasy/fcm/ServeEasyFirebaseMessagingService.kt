package com.fourteenzones.serveeasy.fcm

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.fourteenzones.serveeasy.MainActivity
import com.fourteenzones.serveeasy.core.data.sync.AppForegroundNotice
import com.fourteenzones.serveeasy.core.data.sync.ForegroundEventBus
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.repository.BookingRepository
import com.fourteenzones.serveeasy.core.domain.repository.DeviceRepository
import com.fourteenzones.serveeasy.notifications.NotificationChannels
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Handles Firebase Cloud Messaging token registration and push messages (Requirement 3.6):
 * - Updates Room directly from FCM `data` payloads so lists are fresh when the app opens.
 * - Routes "new_booking" and "booking_cancelled" to dedicated notification channels.
 * - Attaches deep link `serveeasy-ops://bookings/{id}` so tapping works from foreground,
 *   background, and cold start.
 */
@AndroidEntryPoint
class ServeEasyFirebaseMessagingService : FirebaseMessagingService() {
    @Inject lateinit var bookingRepository: BookingRepository

    @Inject lateinit var deviceRepository: DeviceRepository

    @Inject lateinit var foregroundEventBus: ForegroundEventBus

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.i("ServeEasyFCM", "FCM Token (onNewToken): $token")
        serviceScope.launch {
            deviceRepository.registerFcmToken(token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val bookingId = data["booking_id"] ?: return
        val eventType = data["type"] ?: "new_booking"
        val status =
            data["status"]?.let { BookingStatus.fromRaw(it) }
                ?: if (eventType == "booking_cancelled") BookingStatus.CANCELLED else BookingStatus.PENDING

        serviceScope.launch {
            bookingRepository.applyPushUpdate(
                bookingId = bookingId,
                status = status,
                customerName = data["customer_name"],
                serviceName = data["service_name"],
                scheduledDate = data["scheduled_date"],
                slotLabel = data["slot_label"],
                address = data["address"],
                latitude = data["lat"]?.toDoubleOrNull(),
                longitude = data["lng"]?.toDoubleOrNull(),
            )
        }

        val isCancelled = eventType == "booking_cancelled" || status == BookingStatus.CANCELLED
        val channelId =
            if (isCancelled) {
                NotificationChannels.CHANNEL_BOOKING_CANCELLED
            } else {
                NotificationChannels.CHANNEL_NEW_BOOKING
            }

        val title =
            message.notification?.title
                ?: if (isCancelled) "Booking Cancelled ($bookingId)" else "New Booking ($bookingId)"
        val body =
            message.notification?.body
                ?: data["customer_name"]?.let { "$it · ${data["service_name"] ?: "Service"}" }
                ?: "Tap to view booking details"

        showNotification(
            bookingId = bookingId,
            channelId = channelId,
            title = title,
            body = body,
        )

        // Emit an in-app foreground banner notice so live pushes are immediately visible while app is open
        foregroundEventBus.emitNotice(
            AppForegroundNotice(
                title = title,
                message = body,
                bookingId = bookingId,
                isUrgent = isCancelled,
            ),
        )
    }

    private fun showNotification(
        bookingId: String,
        channelId: String,
        title: String,
        body: String,
    ) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val deepLinkIntent =
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("serveeasy-ops://bookings/$bookingId"),
                this,
                MainActivity::class.java,
            ).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }

        val pendingIntent =
            PendingIntent.getActivity(
                this,
                bookingId.hashCode(),
                deepLinkIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val notification =
            NotificationCompat.Builder(this, channelId)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

        NotificationManagerCompat.from(this).notify(bookingId.hashCode(), notification)
    }
}
