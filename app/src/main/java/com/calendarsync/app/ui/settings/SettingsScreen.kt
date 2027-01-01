package com.calendarsync.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.calendarsync.app.BuildConfig
import com.calendarsync.app.domain.model.ConflictPolicy
import com.calendarsync.app.ui.updates.UpdateUiState

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    updateState: UpdateUiState = UpdateUiState(),
    onCheckForUpdates: () -> Unit = {},
    onOpenUpdateDialog: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var clientIdInput by remember { mutableStateOf(state.settings.oauthClientIdOverride) }
    var savedBanner by remember { mutableStateOf(false) }

    LaunchedEffect(state.settings.oauthClientIdOverride) {
        if (clientIdInput.isBlank() && state.settings.oauthClientIdOverride.isNotBlank()) {
            clientIdInput = state.settings.oauthClientIdOverride
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        // OAuth Client ID Override
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Google OAuth Client ID", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Paste your Android OAuth 2.0 Client ID from Google Cloud Console (overrides BuildConfig).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = clientIdInput,
                    onValueChange = {
                        clientIdInput = it
                        savedBanner = false
                    },
                    label = { Text("Client ID") },
                    placeholder = { Text("xxxxx.apps.googleusercontent.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        viewModel.saveOAuthClientId(clientIdInput)
                        savedBanner = true
                    },
                ) {
                    Text("Save Client ID")
                }
                if (savedBanner) {
                    Text(
                        "Saved.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // Conflict Tie-Breaker
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Conflict Tie-Breaker (Last-Write-Wins)", style = MaterialTheme.typography.titleMedium)
                listOf(
                    ConflictPolicy.LAST_WRITE_WINS_GOOGLE to "Prefer Google Calendar on tie",
                    ConflictPolicy.LAST_WRITE_WINS_OS to "Prefer OS Calendar on tie",
                ).forEach { (policy, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setConflictPolicy(policy) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = state.settings.conflictPolicy == policy,
                            onClick = { viewModel.setConflictPolicy(policy) },
                        )
                        Text(label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        // Periodic Sync Interval
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Background Sync Interval", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15, 30, 60, 120).forEach { minutes ->
                        FilterChip(
                            selected = state.settings.periodicIntervalMinutes == minutes,
                            onClick = { viewModel.setPeriodicInterval(minutes) },
                            label = { Text("${minutes}m") },
                        )
                    }
                }
            }
        }

        // Sync Time Window
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Sync Time Window", style = MaterialTheme.typography.titleMedium)
                Text("Past months", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 3, 6, 12).forEach { past ->
                        FilterChip(
                            selected = state.settings.pastWindowMonths == past,
                            onClick = { viewModel.setSyncWindow(past, state.settings.futureWindowMonths) },
                            label = { Text("${past}mo") },
                        )
                    }
                }
                Text("Future months", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(6, 12, 24).forEach { future ->
                        FilterChip(
                            selected = state.settings.futureWindowMonths == future,
                            onClick = { viewModel.setSyncWindow(state.settings.pastWindowMonths, future) },
                            label = { Text("${future}mo") },
                        )
                    }
                }
            }
        }

        // App Updates
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("App Updates", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Current version: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Auto-check on launch", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = state.settings.autoCheckUpdates,
                        onCheckedChange = { viewModel.setAutoCheckUpdates(it) },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onCheckForUpdates,
                        enabled = !updateState.isChecking && !updateState.isDownloading,
                    ) {
                        if (updateState.isChecking) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.height(18.dp),
                            )
                        } else {
                            Text("Check for Updates")
                        }
                    }
                    if (updateState.availableUpdate != null) {
                        OutlinedButton(onClick = onOpenUpdateDialog) {
                            Text("Install ${updateState.availableUpdate.tagName}")
                        }
                    }
                }
                updateState.statusMessage?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                updateState.errorMessage?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }

        // Sign Out
        if (state.accountState.isSignedIn) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Account", style = MaterialTheme.typography.titleMedium)
                    Text(state.accountState.email ?: "Google Account", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { viewModel.signOut() }) {
                        Text("Sign Out")
                    }
                }
            }
        }
    }
}
