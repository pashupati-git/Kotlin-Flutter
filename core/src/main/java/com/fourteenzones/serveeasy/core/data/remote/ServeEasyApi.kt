package com.fourteenzones.serveeasy.core.data.remote

import com.fourteenzones.serveeasy.core.data.remote.dto.BookingDto
import com.fourteenzones.serveeasy.core.data.remote.dto.DeviceRegistrationRequestDto
import com.fourteenzones.serveeasy.core.data.remote.dto.LoginRequestDto
import com.fourteenzones.serveeasy.core.data.remote.dto.LoginResponseDto
import com.fourteenzones.serveeasy.core.data.remote.dto.PaginatedBookingsResponseDto
import com.fourteenzones.serveeasy.core.data.remote.dto.RefreshTokenRequestDto
import com.fourteenzones.serveeasy.core.data.remote.dto.StaffLocationRequestDto
import com.fourteenzones.serveeasy.core.data.remote.dto.UpdateBookingStatusRequestDto
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Retrofit contract matching Section 3.7 of the ServeEasy Ops specification.
 * (`/services` endpoints are defined in the same mock server and consumed by the Flutter module.)
 */
interface ServeEasyApi {
    @POST("auth/login")
    suspend fun login(
        @Body request: LoginRequestDto,
    ): Response<LoginResponseDto>

    @POST("auth/refresh")
    suspend fun refreshToken(
        @Body request: RefreshTokenRequestDto,
    ): Response<LoginResponseDto>

    @GET("admin/bookings")
    suspend fun getBookings(
        @Query("status") status: String? = null,
        @Query("from") from: String? = null,
        @Query("to") to: String? = null,
        @Query("q") query: String? = null,
        @Query("page") page: Int = 1,
    ): Response<PaginatedBookingsResponseDto>

    @GET("admin/bookings/{id}")
    suspend fun getBookingDetail(
        @Path("id") id: String,
    ): Response<BookingDto>

    @PATCH("admin/bookings/{id}/status")
    suspend fun updateBookingStatus(
        @Path("id") id: String,
        @Body request: UpdateBookingStatusRequestDto,
    ): Response<BookingDto>

    @POST("staff/location")
    suspend fun postStaffLocation(
        @Body request: StaffLocationRequestDto,
    ): Response<Unit>

    @POST("devices")
    suspend fun registerDevice(
        @Body request: DeviceRegistrationRequestDto,
    ): Response<Unit>
}
