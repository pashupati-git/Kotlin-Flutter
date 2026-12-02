package com.fourteenzones.serveeasy.core.domain.repository

import com.fourteenzones.serveeasy.core.domain.model.AppResult

interface LocationRepository {
    suspend fun sendStaffLocation(
        latitude: Double,
        longitude: Double,
        bookingId: String,
        recordedAtIso: String,
    ): AppResult<Unit>
}

interface DeviceRepository {
    suspend fun registerFcmToken(token: String): AppResult<Unit>
}
