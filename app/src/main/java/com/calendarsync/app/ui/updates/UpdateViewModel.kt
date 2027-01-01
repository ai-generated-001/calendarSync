package com.calendarsync.app.ui.updates

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.calendarsync.app.data.local.prefs.SyncPreferencesDataSource
import com.calendarsync.app.data.remote.update.AppUpdateManager
import com.calendarsync.app.data.remote.update.AvailableUpdate
import com.calendarsync.app.data.remote.update.UpdateCheckResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class UpdateUiState(
    val isChecking: Boolean = false,
    val availableUpdate: AvailableUpdate? = null,
    val showDialog: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadedApk: File? = null,
    val needsInstallPermission: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val updateManager: AppUpdateManager,
    private val prefsDataSource: SyncPreferencesDataSource,
) : ViewModel() {

    private val _uiState = MutableStateFlow(UpdateUiState())
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val autoCheck = prefsDataSource.settings.first().autoCheckUpdates
            if (autoCheck && updateManager.shouldAutoCheckThisSession()) {
                performCheck(userInitiated = false)
            }
        }
    }

    fun checkForUpdates() {
        if (_uiState.value.isChecking || _uiState.value.isDownloading) return
        viewModelScope.launch {
            performCheck(userInitiated = true)
        }
    }

    private suspend fun performCheck(userInitiated: Boolean) {
        _uiState.update {
            it.copy(
                isChecking = true,
                statusMessage = null,
                errorMessage = null,
            )
        }

        when (val result = updateManager.checkForUpdate()) {
            is UpdateCheckResult.UpdateAvailable -> {
                val sameUpdateAlreadyDownloaded =
                    _uiState.value.availableUpdate?.tagName == result.update.tagName &&
                        _uiState.value.downloadedApk?.exists() == true
                _uiState.update {
                    it.copy(
                        isChecking = false,
                        availableUpdate = result.update,
                        showDialog = userInitiated,
                        downloadedApk = if (sameUpdateAlreadyDownloaded) it.downloadedApk else null,
                        needsInstallPermission = false,
                        statusMessage = "Update available: ${result.update.tagName}",
                        errorMessage = null,
                    )
                }
            }
            is UpdateCheckResult.UpToDate -> {
                _uiState.update {
                    it.copy(
                        isChecking = false,
                        availableUpdate = null,
                        downloadedApk = null,
                        statusMessage = if (userInitiated) "You're up to date (v${result.currentVersion})." else null,
                    )
                }
            }
            is UpdateCheckResult.NoReleases -> {
                _uiState.update {
                    it.copy(
                        isChecking = false,
                        statusMessage = if (userInitiated) "No published GitHub releases yet." else null,
                    )
                }
            }
            is UpdateCheckResult.Error -> {
                _uiState.update {
                    it.copy(
                        isChecking = false,
                        errorMessage = if (userInitiated) result.message else null,
                    )
                }
            }
        }
    }

    fun openUpdateDialog() {
        if (_uiState.value.availableUpdate != null) {
            _uiState.update {
                it.copy(
                    showDialog = true,
                    errorMessage = null,
                    needsInstallPermission = it.downloadedApk?.exists() == true && !updateManager.canInstallPackages(),
                )
            }
        }
    }

    fun dismissDialog() {
        if (_uiState.value.isDownloading) return
        _uiState.update { it.copy(showDialog = false, errorMessage = null) }
    }

    fun refreshInstallPermission() {
        if (_uiState.value.downloadedApk?.exists() == true && updateManager.canInstallPackages()) {
            _uiState.update { it.copy(needsInstallPermission = false) }
        }
    }

    fun downloadAndInstall(
        onLaunchInstaller: (File) -> Unit,
    ) {
        val update = _uiState.value.availableUpdate ?: return
        val existingApk = _uiState.value.downloadedApk
        if (existingApk != null && existingApk.exists()) {
            triggerInstall(existingApk, onLaunchInstaller)
            return
        }
        if (_uiState.value.isDownloading) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDownloading = true,
                    downloadProgress = 0f,
                    errorMessage = null,
                    needsInstallPermission = false,
                )
            }

            val result = updateManager.downloadApk(update) { progress ->
                _uiState.update { it.copy(downloadProgress = progress) }
            }

            result.onSuccess { file ->
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgress = 1f,
                        downloadedApk = file,
                    )
                }
                triggerInstall(file, onLaunchInstaller)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgress = 0f,
                        errorMessage = err.message ?: "Download failed.",
                    )
                }
            }
        }
    }

    private fun triggerInstall(
        apkFile: File,
        onLaunchInstaller: (File) -> Unit,
    ) {
        if (!updateManager.canInstallPackages()) {
            _uiState.update { it.copy(needsInstallPermission = true) }
            return
        }
        _uiState.update { it.copy(needsInstallPermission = false) }
        onLaunchInstaller(apkFile)
    }

    fun getInstallIntent(apkFile: File) = updateManager.createInstallIntent(apkFile)

    fun getUnknownSourcesSettingsIntent() = updateManager.createUnknownSourcesSettingsIntent()
}
