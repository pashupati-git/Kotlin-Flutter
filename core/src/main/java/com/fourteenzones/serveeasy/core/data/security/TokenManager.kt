package com.fourteenzones.serveeasy.core.data.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.fourteenzones.serveeasy.core.domain.model.AuthSession
import com.fourteenzones.serveeasy.core.domain.model.User
import com.fourteenzones.serveeasy.core.domain.model.UserRole
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages the authenticated JWT session using Android Keystore-backed [EncryptedSharedPreferences].
 *
 * StrictMode-safe design:
 * Keystore master key generation and EncryptedSharedPreferences creation perform disk/crypto I/O.
 * Therefore, initialization runs asynchronously on [Dispatchers.IO] via [hydrationJob], ensuring
 * zero [android.os.StrictMode.ThreadPolicy] DiskRead/DiskWrite violations on the main thread.
 */
@Singleton
class TokenManager
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
        private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

        private val hydrated = CompletableDeferred<Unit>()

        @Volatile
        private var prefs: SharedPreferences? = null

        private val _session = MutableStateFlow<AuthSession?>(null)
        val session: StateFlow<AuthSession?> = _session.asStateFlow()

        private val _isHydrated = MutableStateFlow(false)
        val isHydrated: StateFlow<Boolean> = _isHydrated.asStateFlow()

        private val _unauthorizedEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val unauthorizedEvents: Flow<String> = _unauthorizedEvents.asSharedFlow()

        init {
            scope.launch {
                initializeEncryptedPrefs()
            }
        }

        private fun initializeEncryptedPrefs() {
            try {
                val encrypted = createEncryptedPreferences(context)
                prefs = encrypted
                _session.value = readSessionFromPrefs(encrypted)
            } finally {
                _isHydrated.value = true
                hydrated.complete(Unit)
            }
        }

        /**
         * Suspends until Keystore + EncryptedSharedPreferences hydration finishes.
         */
        suspend fun awaitHydration() {
            hydrated.await()
        }

        /**
         * Returns the current in-memory session; if called from a background OkHttp thread before
         * hydration completes, waits safely off the main thread.
         */
        fun getSessionBlockingForNetwork(): AuthSession? {
            if (!hydrated.isCompleted) {
                runBlocking(ioDispatcher) { hydrated.await() }
            }
            return _session.value
        }

        fun getCurrentSession(): AuthSession? = _session.value

        fun getAccessToken(): String? = getSessionBlockingForNetwork()?.accessToken

        suspend fun saveSession(session: AuthSession) =
            withContext(ioDispatcher) {
                hydrated.await()
                prefs?.edit()?.apply {
                    putString(KEY_ACCESS_TOKEN, session.accessToken)
                    putString(KEY_REFRESH_TOKEN, session.refreshToken)
                    putLong(KEY_EXPIRES_AT, session.expiresAtEpochMillis)
                    putString(KEY_USER_ID, session.user.id)
                    putString(KEY_USER_NAME, session.user.name)
                    putString(KEY_USER_EMAIL, session.user.email)
                    putString(KEY_USER_ROLE, session.user.role.name)
                    apply()
                }
                _session.value = session
            }

        suspend fun clearSession(unauthorizedReason: String? = null) =
            withContext(ioDispatcher) {
                hydrated.await()
                prefs?.edit()?.clear()?.apply()
                _session.value = null
                if (unauthorizedReason != null) {
                    _unauthorizedEvents.tryEmit(unauthorizedReason)
                }
            }

        /**
         * Non-suspending helper for OkHttp Interceptor/Authenticator running on OkHttp's worker threads.
         */
        fun forceSignOutFromNetwork(reason: String) {
            if (_session.value == null) return
            prefs?.edit()?.clear()?.apply()
            _session.value = null
            _unauthorizedEvents.tryEmit(reason)
        }

        private fun createEncryptedPreferences(context: Context): SharedPreferences {
            val masterKey =
                MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()

            return EncryptedSharedPreferences.create(
                context,
                PREFS_FILE_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }

        private fun readSessionFromPrefs(sharedPreferences: SharedPreferences): AuthSession? {
            val token = sharedPreferences.getString(KEY_ACCESS_TOKEN, null) ?: return null
            val refreshToken = sharedPreferences.getString(KEY_REFRESH_TOKEN, "").orEmpty()
            val expiresAt = sharedPreferences.getLong(KEY_EXPIRES_AT, 0L)
            val userId = sharedPreferences.getString(KEY_USER_ID, null) ?: return null
            val userName = sharedPreferences.getString(KEY_USER_NAME, null) ?: return null
            val userEmail = sharedPreferences.getString(KEY_USER_EMAIL, null) ?: return null
            val userRole = UserRole.fromRaw(sharedPreferences.getString(KEY_USER_ROLE, null))

            return AuthSession(
                accessToken = token,
                refreshToken = refreshToken,
                expiresAtEpochMillis = expiresAt,
                user =
                    User(
                        id = userId,
                        name = userName,
                        email = userEmail,
                        role = userRole,
                    ),
            )
        }

        private companion object {
            const val PREFS_FILE_NAME = "serveeasy_secure_auth_prefs"
            const val KEY_ACCESS_TOKEN = "access_token"
            const val KEY_REFRESH_TOKEN = "refresh_token"
            const val KEY_EXPIRES_AT = "expires_at"
            const val KEY_USER_ID = "user_id"
            const val KEY_USER_NAME = "user_name"
            const val KEY_USER_EMAIL = "user_email"
            const val KEY_USER_ROLE = "user_role"
        }
    }
