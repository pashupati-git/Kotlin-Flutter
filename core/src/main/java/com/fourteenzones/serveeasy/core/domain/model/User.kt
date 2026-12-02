package com.fourteenzones.serveeasy.core.domain.model

/**
 * Roles supported by the ServeEasy backend.
 * Per Requirement 3.1, only [ADMIN] and [STAFF] are permitted to sign into ServeEasy Ops.
 */
enum class UserRole {
    ADMIN,
    STAFF,
    CUSTOMER,
    UNKNOWN,
    ;

    companion object {
        fun fromRaw(raw: String?): UserRole = entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNKNOWN
    }
}

/**
 * Authenticated operator identity returned by `POST /auth/login`.
 */
data class User(
    val id: String,
    val name: String,
    val email: String,
    val role: UserRole,
)

/**
 * Active authenticated session persisted securely via [TokenManager] (Keystore + EncryptedSharedPreferences).
 */
data class AuthSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochMillis: Long,
    val user: User,
) {
    fun isExpired(nowMillis: Long = System.currentTimeMillis()): Boolean = nowMillis >= expiresAtEpochMillis
}
