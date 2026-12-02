package com.fourteenzones.serveeasy.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build

/**
 * Centralizes Android O+ notification channels required by Sections 3.5 and 3.6:
 * - [CHANNEL_NEW_BOOKING]: high-priority alerts for incoming customer bookings
 * - [CHANNEL_BOOKING_CANCELLED]: separate channel for customer-initiated cancellations
 * - [CHANNEL_LOCATION_SHARING]: ongoing silent channel for the foreground GPS sharing service
 */
object NotificationChannels {
    const val CHANNEL_NEW_BOOKING = "serveeasy_new_booking"
    const val CHANNEL_BOOKING_CANCELLED = "serveeasy_booking_cancelled"
    const val CHANNEL_LOCATION_SHARING = "serveeasy_location_sharing"

    fun createAll(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val channels =
            listOf(
                NotificationChannel(
                    CHANNEL_NEW_BOOKING,
                    "New Bookings",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Alerts when a new customer booking arrives."
                },
                NotificationChannel(
                    CHANNEL_BOOKING_CANCELLED,
                    "Booking Cancellations",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Alerts when a booking is cancelled by the customer."
                },
                NotificationChannel(
                    CHANNEL_LOCATION_SHARING,
                    "Field Location Sharing",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Ongoing notification while sharing staff location for an active booking."
                },
            )
        manager.createNotificationChannels(channels)
    }
}
