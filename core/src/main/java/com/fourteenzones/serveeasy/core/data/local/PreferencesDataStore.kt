package com.fourteenzones.serveeasy.core.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.serveEasyDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "serveeasy_ops_preferences",
)

enum class ThemePreference {
    SYSTEM,
    LIGHT,
    DARK,
}

/**
 * Jetpack DataStore wrapper for non-sensitive operational preferences:
 * - Last successful booking sync timestamp (Requirement 3.2)
 * - Notification permission prompt tracking (Requirement 3.6)
 * - Theme preference & active location-sharing booking ID
 */
@Singleton
class PreferencesDataStore
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        val lastSyncedAt: Flow<Long?> =
            context.serveEasyDataStore.data.map { prefs ->
                prefs[KEY_LAST_SYNCED_AT]
            }

        val activeLocationBookingId: Flow<String?> =
            context.serveEasyDataStore.data.map { prefs ->
                prefs[KEY_ACTIVE_LOCATION_BOOKING_ID]
            }

        val lastLocationPingSummary: Flow<String?> =
            context.serveEasyDataStore.data.map { prefs ->
                prefs[KEY_LAST_LOCATION_PING_SUMMARY]
            }

        val hasAskedNotificationPermission: Flow<Boolean> =
            context.serveEasyDataStore.data.map { prefs ->
                prefs[KEY_ASKED_NOTIF_PERMISSION] ?: false
            }

        val themePreference: Flow<ThemePreference> =
            context.serveEasyDataStore.data.map { prefs ->
                val raw = prefs[KEY_THEME_MODE]
                ThemePreference.entries.firstOrNull { it.name == raw } ?: ThemePreference.SYSTEM
            }

        suspend fun setLastSyncedAt(epochMillis: Long) {
            context.serveEasyDataStore.edit { prefs ->
                prefs[KEY_LAST_SYNCED_AT] = epochMillis
            }
        }

        suspend fun setActiveLocationBookingId(bookingId: String?) {
            context.serveEasyDataStore.edit { prefs ->
                if (bookingId == null) {
                    prefs.remove(KEY_ACTIVE_LOCATION_BOOKING_ID)
                    prefs.remove(KEY_LAST_LOCATION_PING_SUMMARY)
                } else {
                    prefs[KEY_ACTIVE_LOCATION_BOOKING_ID] = bookingId
                }
            }
        }

        suspend fun setLastLocationPingSummary(summary: String?) {
            context.serveEasyDataStore.edit { prefs ->
                if (summary == null) {
                    prefs.remove(KEY_LAST_LOCATION_PING_SUMMARY)
                } else {
                    prefs[KEY_LAST_LOCATION_PING_SUMMARY] = summary
                }
            }
        }

        suspend fun markNotificationPermissionAsked() {
            context.serveEasyDataStore.edit { prefs ->
                prefs[KEY_ASKED_NOTIF_PERMISSION] = true
            }
        }

        suspend fun setThemePreference(preference: ThemePreference) {
            context.serveEasyDataStore.edit { prefs ->
                prefs[KEY_THEME_MODE] = preference.name
            }
        }

        suspend fun clearOperationalState() {
            context.serveEasyDataStore.edit { prefs ->
                prefs.remove(KEY_LAST_SYNCED_AT)
                prefs.remove(KEY_ACTIVE_LOCATION_BOOKING_ID)
                prefs.remove(KEY_LAST_LOCATION_PING_SUMMARY)
            }
        }

        private companion object {
            val KEY_LAST_SYNCED_AT = longPreferencesKey("last_synced_at")
            val KEY_ACTIVE_LOCATION_BOOKING_ID = stringPreferencesKey("active_location_booking_id")
            val KEY_LAST_LOCATION_PING_SUMMARY = stringPreferencesKey("last_location_ping_summary")
            val KEY_ASKED_NOTIF_PERMISSION = booleanPreferencesKey("asked_notif_permission")
            val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        }
    }
