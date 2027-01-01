package com.calendarsync.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.calendarsync.app.data.local.prefs.SyncPreferencesDataSource
import com.calendarsync.app.data.local.prefs.SyncSettings
import com.calendarsync.app.domain.model.ConflictPolicy
import com.calendarsync.app.domain.repository.AuthAccountState
import com.calendarsync.app.domain.repository.AuthRepository
import com.calendarsync.app.sync.worker.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val settings: SyncSettings = SyncSettings(),
    val accountState: AuthAccountState = AuthAccountState(),
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val prefsDataSource: SyncPreferencesDataSource,
    private val authRepository: AuthRepository,
    private val syncScheduler: SyncScheduler,
) : ViewModel() {

    val uiState: StateFlow<SettingsUiState> = combine(
        prefsDataSource.settings,
        authRepository.observeAccountState(),
    ) { settings, account ->
        SettingsUiState(settings = settings, accountState = account)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    fun saveOAuthClientId(clientId: String) {
        viewModelScope.launch {
            prefsDataSource.updateOAuthClientIdOverride(clientId)
        }
    }

    fun setConflictPolicy(policy: ConflictPolicy) {
        viewModelScope.launch {
            prefsDataSource.updateConflictPolicy(policy)
        }
    }

    fun setPeriodicInterval(minutes: Int) {
        viewModelScope.launch {
            prefsDataSource.updatePeriodicIntervalMinutes(minutes)
            syncScheduler.schedulePeriodicSync(minutes.toLong())
        }
    }

    fun setSyncWindow(pastMonths: Int, futureMonths: Int) {
        viewModelScope.launch {
            prefsDataSource.updateSyncWindow(pastMonths, futureMonths)
        }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        viewModelScope.launch {
            prefsDataSource.updateAutoCheckUpdates(enabled)
        }
    }

    fun signOut() {
        viewModelScope.launch {
            authRepository.signOut()
        }
    }
}
