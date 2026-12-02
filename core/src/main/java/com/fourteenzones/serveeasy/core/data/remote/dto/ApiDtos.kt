package com.fourteenzones.serveeasy.core.data.remote.dto

import com.fourteenzones.serveeasy.core.data.local.entity.BookingEntity
import com.fourteenzones.serveeasy.core.data.local.entity.BookingHistoryEntity
import com.fourteenzones.serveeasy.core.domain.model.AuthSession
import com.fourteenzones.serveeasy.core.domain.model.SyncStatus
import com.fourteenzones.serveeasy.core.domain.model.User
import com.fourteenzones.serveeasy.core.domain.model.UserRole
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class LoginRequestDto(
    val email: String,
    val password: String,
)

@Serializable
data class RefreshTokenRequestDto(
    @SerialName("refresh_token") val refreshToken: String,
)

@Serializable
data class UserDto(
    val id: String,
    val name: String,
    val email: String,
    val role: String,
)

@Serializable
data class LoginResponseDto(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String = "",
    @SerialName("expires_in") val expiresInSeconds: Long,
    val user: UserDto,
) {
    fun toDomain(nowMillis: Long = System.currentTimeMillis()): AuthSession =
        AuthSession(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAtEpochMillis = nowMillis + (expiresInSeconds * 1000L),
            user =
                User(
                    id = user.id,
                    name = user.name,
                    email = user.email,
                    role = UserRole.fromRaw(user.role),
                ),
        )
}

@Serializable
data class BookingHistoryDto(
    val id: String,
    @SerialName("from_status") val fromStatus: String? = null,
    @SerialName("to_status") val toStatus: String,
    @SerialName("changed_by") val changedBy: String,
    @SerialName("changed_at") val changedAt: String,
    val note: String? = null,
)

@Serializable
data class BookingDto(
    val id: String,
    @SerialName("customer_name") val customerName: String,
    @SerialName("customer_phone") val customerPhone: String = "",
    @SerialName("service_id") val serviceId: String = "",
    @SerialName("service_name") val serviceName: String,
    @SerialName("scheduled_date") val scheduledDate: String,
    @SerialName("slot_label") val slotLabel: String,
    val address: String,
    val lat: Double,
    val lng: Double,
    val notes: String = "",
    val status: String,
    val version: Int = 1,
    @SerialName("updated_at") val updatedAtEpochMillis: Long = System.currentTimeMillis(),
    val history: List<BookingHistoryDto> = emptyList(),
)

@Serializable
data class PaginatedBookingsResponseDto(
    val items: List<BookingDto>,
    val page: Int,
    @SerialName("page_size") val pageSize: Int,
    @SerialName("total_count") val totalCount: Int,
    @SerialName("has_more") val hasMore: Boolean,
)

@Serializable
data class UpdateBookingStatusRequestDto(
    val status: String,
    @SerialName("expected_version") val expectedVersion: Int? = null,
    val note: String? = null,
)

@Serializable
data class StaffLocationRequestDto(
    val lat: Double,
    val lng: Double,
    @SerialName("booking_id") val bookingId: String,
    @SerialName("recorded_at") val recordedAt: String,
)

@Serializable
data class DeviceRegistrationRequestDto(
    @SerialName("fcm_token") val fcmToken: String,
    val platform: String = "ANDROID",
)

@Serializable
data class ServiceItemDto(
    val id: String,
    val name: String,
    val category: String,
    val description: String,
    @SerialName("price_cents") val priceCents: Int,
    @SerialName("duration_minutes") val durationMinutes: Int,
    @SerialName("is_active") val isActive: Boolean,
    @SerialName("updated_at") val updatedAtIso: String = "",
)

@Serializable
data class PaginatedServicesResponseDto(
    val items: List<ServiceItemDto>,
    val page: Int,
    @SerialName("total_count") val totalCount: Int,
    @SerialName("has_more") val hasMore: Boolean,
)

@Serializable
data class UpsertServiceRequestDto(
    val name: String,
    val category: String,
    val description: String,
    @SerialName("price_cents") val priceCents: Int,
    @SerialName("duration_minutes") val durationMinutes: Int,
    @SerialName("is_active") val isActive: Boolean = true,
)

@Serializable
data class ToggleServiceActiveRequestDto(
    @SerialName("is_active") val isActive: Boolean,
)

@Serializable
data class ApiErrorResponseDto(
    val error: String = "",
    val message: String = "",
    @SerialName("current_status") val currentStatus: String? = null,
    @SerialName("current_version") val currentVersion: Int? = null,
)

@Serializable
data class WebSocketBookingEnvelopeDto(
    // "new_booking" | "status_changed" | "booking_cancelled"
    val type: String,
    val booking: BookingDto,
)

fun BookingDto.toEntity(syncStatus: SyncStatus = SyncStatus.SYNCED): BookingEntity =
    BookingEntity(
        id = id,
        customerName = customerName,
        customerPhone = customerPhone,
        serviceId = serviceId,
        serviceName = serviceName,
        scheduledDate = scheduledDate,
        slotLabel = slotLabel,
        address = address,
        latitude = lat,
        longitude = lng,
        notes = notes,
        status = status,
        version = version,
        updatedAtEpochMillis = updatedAtEpochMillis,
        syncStatus = syncStatus.name,
    )

fun BookingHistoryDto.toEntity(bookingId: String): BookingHistoryEntity =
    BookingHistoryEntity(
        id = id,
        bookingId = bookingId,
        fromStatus = fromStatus,
        toStatus = toStatus,
        changedBy = changedBy,
        changedAtIso = changedAt,
        note = note,
    )
