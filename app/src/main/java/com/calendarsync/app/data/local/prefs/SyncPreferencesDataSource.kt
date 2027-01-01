package com.calendarsync.app.data.local.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.calendarsync.app.BuildConfig
import com.calendarsync.app.domain.model.ConflictPolicy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.syncPrefsDataStore by preferencesDataStore(name = "sync_preferences")

data class SyncSettings(
    val pastWindowMonths: Int = 3,
    val futureWindowMonths: Int = 12,
    val periodicIntervalMinutes: Int = 30,
    val conflictPolicy: ConflictPolicy = ConflictPolicy.LAST_WRITE_WINS_GOOGLE,
    val oauthClientIdOverride: String = "",
    val autoCheckUpdates: Boolean = true,
) {
    val effectiveOAuthClientId: String
        get() = oauthClientIdOverride.ifBlank { BuildConfig.GOOGLE_OAUTH_CLIENT_ID }
}

interface SyncSettingsProvider {
    val settings: Flow<SyncSettings>
}

@Singleton
class SyncPreferencesDataSource @Inject constructor(
    @ApplicationContext private val context: Context,
) : SyncSettingsProvider {
    private object Keys {
        val PAST_WINDOW_MONTHS = intPreferencesKey("past_window_months")
        val FUTURE_WINDOW_MONTHS = intPreferencesKey("future_window_months")
        val PERIODIC_INTERVAL_MINUTES = intPreferencesKey("periodic_interval_minutes")
        val CONFLICT_POLICY = stringPreferencesKey("conflict_policy")
        val OAUTH_CLIENT_ID_OVERRIDE = stringPreferencesKey("oauth_client_id_override")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
    }

    override val settings: Flow<SyncSettings> = context.syncPrefsDataStore.data.map { prefs ->
        val policyName = prefs[Keys.CONFLICT_POLICY]
        val policy = ConflictPolicy.entries.firstOrNull { it.name == policyName }
            ?: ConflictPolicy.LAST_WRITE_WINS_GOOGLE
        SyncSettings(
            pastWindowMonths = prefs[Keys.PAST_WINDOW_MONTHS] ?: 3,
            futureWindowMonths = prefs[Keys.FUTURE_WINDOW_MONTHS] ?: 12,
            periodicIntervalMinutes = prefs[Keys.PERIODIC_INTERVAL_MINUTES] ?: 30,
            conflictPolicy = policy,
            oauthClientIdOverride = prefs[Keys.OAUTH_CLIENT_ID_OVERRIDE].orEmpty(),
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
        )
    }

    suspend fun updateOAuthClientIdOverride(clientId: String) {
        context.syncPrefsDataStore.edit { it[Keys.OAUTH_CLIENT_ID_OVERRIDE] = clientId.trim() }
    }

    suspend fun updateConflictPolicy(policy: ConflictPolicy) {
        context.syncPrefsDataStore.edit { it[Keys.CONFLICT_POLICY] = policy.name }
    }

    suspend fun updatePeriodicIntervalMinutes(minutes: Int) {
        context.syncPrefsDataStore.edit { it[Keys.PERIODIC_INTERVAL_MINUTES] = minutes.coerceAtLeast(15) }
    }

    suspend fun updateSyncWindow(pastMonths: Int, futureMonths: Int) {
        context.syncPrefsDataStore.edit {
            it[Keys.PAST_WINDOW_MONTHS] = pastMonths.coerceIn(1, 24)
            it[Keys.FUTURE_WINDOW_MONTHS] = futureMonths.coerceIn(1, 36)
        }
    }

    suspend fun updateAutoCheckUpdates(enabled: Boolean) {
        context.syncPrefsDataStore.edit { it[Keys.AUTO_CHECK_UPDATES] = enabled }
    }
}
