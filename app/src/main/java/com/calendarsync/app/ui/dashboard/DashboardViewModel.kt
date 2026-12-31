package com.calendarsync.app.ui.dashboard

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.calendarsync.app.data.local.prefs.SyncPreferencesDataSource
import com.calendarsync.app.domain.model.SyncResult
import com.calendarsync.app.domain.repository.AuthAccountState
import com.calendarsync.app.domain.repository.AuthRepository
import com.calendarsync.app.domain.repository.MappingRepository
import com.calendarsync.app.sync.engine.CalendarSyncEngine
import com.calendarsync.app.sync.worker.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DashboardUiState(
    val accountState: AuthAccountState = AuthAccountState(),
    val effectiveOAuthClientId: String = "",
    val enabledMappingsCount: Int = 0,
    val lastSyncedAtEpochMs: Long? = null,
    val isSyncing: Boolean = false,
    val isPreviewing: Boolean = false,
    val previewResults: List<SyncResult>? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val mappingRepository: MappingRepository,
    private val prefsDataSource: SyncPreferencesDataSource,
    private val syncEngine: CalendarSyncEngine,
    private val syncScheduler: SyncScheduler,
) : ViewModel() {

    private val isSyncing = MutableStateFlow(false)
    private val isPreviewing = MutableStateFlow(false)
    private val previewResults = MutableStateFlow<List<SyncResult>?>(null)
    private val statusMessage = MutableStateFlow<String?>(null)
    private val errorMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<DashboardUiState> = combine(
        authRepository.observeAccountState(),
        mappingRepository.observeMappings(),
        prefsDataSource.settings,
        combine(isSyncing, isPreviewing, previewResults, statusMessage, errorMessage) { s, p, pr, msg, err ->
            TransientState(s, p, pr, msg, err)
        },
    ) { account, mappings, settings, t ->
        val enabled = mappings.filter { it.enabled }
        val lastSync = mappings.mapNotNull { it.lastSyncedAtEpochMs }.maxOrNull()
        DashboardUiState(
            accountState = account,
            effectiveOAuthClientId = settings.effectiveOAuthClientId,
            enabledMappingsCount = enabled.size,
            lastSyncedAtEpochMs = lastSync,
            isSyncing = t.isSyncing,
            isPreviewing = t.isPreviewing,
            previewResults = t.previewResults,
            statusMessage = t.statusMessage,
            errorMessage = t.errorMessage,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUiState())

    private data class TransientState(
        val isSyncing: Boolean,
        val isPreviewing: Boolean,
        val previewResults: List<SyncResult>?,
        val statusMessage: String?,
        val errorMessage: String?,
    )

    fun buildSignInIntent(): Intent? {
        val clientId = uiState.value.effectiveOAuthClientId
        if (clientId.isBlank()) {
            errorMessage.value = "Set your Google OAuth Client ID in Settings first."
            return null
        }
        errorMessage.value = null
        return authRepository.buildAuthorizationIntent(clientId)
    }

    fun handleAuthResult(intent: Intent?) {
        if (intent == null) {
            statusMessage.value = "Sign-in cancelled."
            return
        }
        viewModelScope.launch {
            errorMessage.value = null
            statusMessage.value = null
            val result = authRepository.handleAuthorizationResponse(intent)
            result.onSuccess { email ->
                statusMessage.value = "Signed in as ${email ?: "Google Account"}"
                syncScheduler.scheduleLocalChangeTrigger()
            }.onFailure { ex ->
                errorMessage.value = ex.message ?: "OAuth sign-in failed."
            }
        }
    }

    fun syncNow() {
        if (isSyncing.value || isPreviewing.value) return
        viewModelScope.launch {
            isSyncing.value = true
            errorMessage.value = null
            statusMessage.value = null
            try {
                val results = syncEngine.syncAllEnabledMappings(dryRun = false)
                when {
                    results.isEmpty() -> statusMessage.value = "No enabled calendar mappings to sync."
                    results.all { it.success } -> {
                        val total = results.sumOf {
                            it.createdLocal + it.updatedLocal + it.deletedLocal +
                                it.createdRemote + it.updatedRemote + it.deletedRemote + it.linkedExisting
                        }
                        statusMessage.value = "Sync complete ($total changes across ${results.size} mapping(s))."
                    }
                    else -> errorMessage.value = results.firstOrNull { !it.success }?.errorMessage ?: "Sync failed."
                }
                syncScheduler.scheduleLocalChangeTrigger()
            } catch (t: Throwable) {
                errorMessage.value = t.message ?: "Sync failed."
            } finally {
                isSyncing.value = false
            }
        }
    }

    fun runDryRunPreview() {
        if (isSyncing.value || isPreviewing.value) return
        viewModelScope.launch {
            isPreviewing.value = true
            errorMessage.value = null
            statusMessage.value = null
            try {
                val results = syncEngine.syncAllEnabledMappings(dryRun = true)
                if (results.isEmpty()) {
                    statusMessage.value = "No enabled calendar mappings to preview."
                } else {
                    previewResults.value = results
                }
            } catch (t: Throwable) {
                errorMessage.value = t.message ?: "Dry run preview failed."
            } finally {
                isPreviewing.value = false
            }
        }
    }

    fun dismissPreview() {
        previewResults.value = null
    }
}
