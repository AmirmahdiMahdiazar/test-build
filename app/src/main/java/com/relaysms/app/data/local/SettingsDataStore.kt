package com.relaysms.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.relaysms.app.data.model.MatchMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.relayDataStore: DataStore<Preferences> by preferencesDataStore(name = "relay_settings")

data class AutomationSettings(
    val adminPhoneNumber: String = "",
    val autoForwardEnabled: Boolean = false,
    val matchMode: MatchMode = MatchMode.FIRST_MATCH,
    val duplicateDetectionEnabled: Boolean = true,
    val duplicateWindowMinutes: Int = 10,
    val retryFailedEnabled: Boolean = true,
    val maxRetryAttempts: Int = 3,
    val preferredSimSubscriptionId: Int = -1
)

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val ADMIN_PHONE = stringPreferencesKey("admin_phone_number")
        val AUTO_FORWARD = booleanPreferencesKey("auto_forward_enabled")
        val MATCH_MODE = stringPreferencesKey("match_mode")
        val DEDUP_ENABLED = booleanPreferencesKey("duplicate_detection_enabled")
        val DEDUP_WINDOW_MIN = intPreferencesKey("duplicate_window_minutes")
        val RETRY_ENABLED = booleanPreferencesKey("retry_failed_enabled")
        val MAX_RETRIES = intPreferencesKey("max_retry_attempts")
        val PREFERRED_SIM_SUB_ID = intPreferencesKey("preferred_sim_subscription_id")
    }

    val settingsFlow: Flow<AutomationSettings> = context.relayDataStore.data.map { prefs ->
        AutomationSettings(
            adminPhoneNumber = prefs[Keys.ADMIN_PHONE] ?: "",
            autoForwardEnabled = prefs[Keys.AUTO_FORWARD] ?: false,
            matchMode = prefs[Keys.MATCH_MODE]?.let {
                runCatching { MatchMode.valueOf(it) }.getOrDefault(MatchMode.FIRST_MATCH)
            } ?: MatchMode.FIRST_MATCH,
            duplicateDetectionEnabled = prefs[Keys.DEDUP_ENABLED] ?: true,
            duplicateWindowMinutes = prefs[Keys.DEDUP_WINDOW_MIN] ?: 10,
            retryFailedEnabled = prefs[Keys.RETRY_ENABLED] ?: true,
            maxRetryAttempts = prefs[Keys.MAX_RETRIES] ?: 3,
            preferredSimSubscriptionId = prefs[Keys.PREFERRED_SIM_SUB_ID] ?: -1
        )
    }

    suspend fun current(): AutomationSettings = settingsFlow.first()

    suspend fun saveAdminPhone(phone: String) {
        context.relayDataStore.edit { it[Keys.ADMIN_PHONE] = phone.trim() }
    }

    suspend fun clearAdminPhone() {
        context.relayDataStore.edit {
            it[Keys.ADMIN_PHONE] = ""
            it[Keys.AUTO_FORWARD] = false
        }
    }

    suspend fun setAutoForwardEnabled(enabled: Boolean) {
        context.relayDataStore.edit { it[Keys.AUTO_FORWARD] = enabled }
    }

    suspend fun setMatchMode(mode: MatchMode) {
        context.relayDataStore.edit { it[Keys.MATCH_MODE] = mode.name }
    }

    suspend fun setDuplicateDetection(enabled: Boolean, windowMinutes: Int) {
        context.relayDataStore.edit {
            it[Keys.DEDUP_ENABLED] = enabled
            it[Keys.DEDUP_WINDOW_MIN] = windowMinutes.coerceIn(1, 1440)
        }
    }

    suspend fun setRetryConfig(enabled: Boolean, maxAttempts: Int) {
        context.relayDataStore.edit {
            it[Keys.RETRY_ENABLED] = enabled
            it[Keys.MAX_RETRIES] = maxAttempts.coerceIn(1, 5)
        }
    }

    suspend fun setPreferredSim(subscriptionId: Int) {
        context.relayDataStore.edit { it[Keys.PREFERRED_SIM_SUB_ID] = subscriptionId }
    }
}
