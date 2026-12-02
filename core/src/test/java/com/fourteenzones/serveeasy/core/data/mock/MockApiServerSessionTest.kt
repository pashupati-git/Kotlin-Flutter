package com.fourteenzones.serveeasy.core.data.mock

import com.fourteenzones.serveeasy.core.data.config.EnvironmentConfig
import com.fourteenzones.serveeasy.core.data.remote.dto.LoginRequestDto
import com.fourteenzones.serveeasy.core.data.remote.dto.LoginResponseDto
import com.fourteenzones.serveeasy.core.data.remote.dto.RefreshTokenRequestDto
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Test

class MockApiServerSessionTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient()

    @Test
    fun `token issued before app termination remains valid on fresh MockApiServer instance`() {
        val env1 = EnvironmentConfig("http://127.0.0.1:8080/", "ws://127.0.0.1:8080/ws/admin/bookings", true, true)
        val server1 = MockApiServer(env1, json)
        val base1 = server1.startSyncForTests()

        val loginBody = json.encodeToString(LoginRequestDto.serializer(), LoginRequestDto("admin@serveeasy.app", "admin123"))
        val loginResp =
            client.newCall(
                Request.Builder()
                    .url("${base1}auth/login")
                    .post(loginBody.toRequestBody("application/json".toMediaType()))
                    .build(),
            ).execute()
        assertEquals(200, loginResp.code)
        val session = json.decodeFromString(LoginResponseDto.serializer(), loginResp.body!!.string())
        server1.shutdown()

        // Simulate process restart with a brand new MockApiServer instance
        val env2 = EnvironmentConfig("http://127.0.0.1:8080/", "ws://127.0.0.1:8080/ws/admin/bookings", true, true)
        val server2 = MockApiServer(env2, json)
        val base2 = server2.startSyncForTests()

        val bookingsResp =
            client.newCall(
                Request.Builder()
                    .url("${base2}admin/bookings?page=1")
                    .header("Authorization", "Bearer ${session.accessToken}")
                    .build(),
            ).execute()
        assertEquals(200, bookingsResp.code)

        // armSessionRevoked401 rejects both protected call and refresh endpoint
        server2.armSessionRevoked401()
        val revokedBookings =
            client.newCall(
                Request.Builder()
                    .url("${base2}admin/bookings?page=1")
                    .header("Authorization", "Bearer ${session.accessToken}")
                    .build(),
            ).execute()
        assertEquals(401, revokedBookings.code)

        val refreshBody = json.encodeToString(RefreshTokenRequestDto.serializer(), RefreshTokenRequestDto(session.refreshToken))
        val revokedRefresh =
            client.newCall(
                Request.Builder()
                    .url("${base2}auth/refresh")
                    .post(refreshBody.toRequestBody("application/json".toMediaType()))
                    .build(),
            ).execute()
        assertEquals(401, revokedRefresh.code)

        server2.shutdown()
    }
}
