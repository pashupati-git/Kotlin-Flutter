package com.fourteenzones.serveeasy.core.data.repository

import com.fourteenzones.serveeasy.core.data.remote.ServeEasyApi
import com.fourteenzones.serveeasy.core.data.remote.dto.DeviceRegistrationRequestDto
import com.fourteenzones.serveeasy.core.data.remote.dto.StaffLocationRequestDto
import com.fourteenzones.serveeasy.core.data.telemetry.CrashReporter
import com.fourteenzones.serveeasy.core.domain.model.AppError
import com.fourteenzones.serveeasy.core.domain.model.AppResult
import com.fourteenzones.serveeasy.core.domain.repository.DeviceRepository
import com.fourteenzones.serveeasy.core.domain.repository.LocationRepository
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocationRepositoryImpl
    @Inject
    constructor(
        private val api: ServeEasyApi,
        private val crashReporter: CrashReporter,
    ) : LocationRepository {
        override suspend fun sendStaffLocation(
            latitude: Double,
            longitude: Double,
            bookingId: String,
            recordedAtIso: String,
        ): AppResult<Unit> {
            return try {
                val response =
                    api.postStaffLocation(
                        StaffLocationRequestDto(
                            lat = latitude,
                            lng = longitude,
                            bookingId = bookingId,
                            recordedAt = recordedAtIso,
                        ),
                    )
                if (response.isSuccessful) {
                    AppResult.Success(Unit)
                } else {
                    val msg = "Location ping failed (HTTP ${response.code()})"
                    crashReporter.recordNonFatal(IllegalStateException(msg), "LocationRepository.sendStaffLocation")
                    AppResult.Error(AppError.Server(response.code(), msg))
                }
            } catch (io: IOException) {
                crashReporter.recordNonFatal(io, "LocationRepository.sendStaffLocation IO")
                AppResult.Error(AppError.Network("Network unavailable during location ping."))
            }
        }
    }

@Singleton
class DeviceRepositoryImpl
    @Inject
    constructor(
        private val api: ServeEasyApi,
        private val crashReporter: CrashReporter,
    ) : DeviceRepository {
        override suspend fun registerFcmToken(token: String): AppResult<Unit> {
            return try {
                val response = api.registerDevice(DeviceRegistrationRequestDto(fcmToken = token))
                if (response.isSuccessful) {
                    AppResult.Success(Unit)
                } else {
                    val msg = "Device registration failed (HTTP ${response.code()})"
                    crashReporter.recordNonFatal(IllegalStateException(msg), "DeviceRepository.registerFcmToken")
                    AppResult.Error(AppError.Server(response.code(), msg))
                }
            } catch (io: IOException) {
                crashReporter.recordNonFatal(io, "DeviceRepository.registerFcmToken IO")
                AppResult.Error(AppError.Network("Network error registering device token."))
            }
        }
    }
