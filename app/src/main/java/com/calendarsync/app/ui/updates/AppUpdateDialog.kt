package com.calendarsync.app.ui.updates

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.calendarsync.app.BuildConfig
import com.calendarsync.app.data.remote.update.AvailableUpdate
import java.util.Locale

@Composable
fun UpdateAvailableBanner(
    update: AvailableUpdate,
    onOpenDialog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Update available: ${update.tagName}",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                buildString {
                    append("Current: v${BuildConfig.VERSION_NAME}")
                    if (update.sizeBytes > 0L) {
                        append(" • ${formatFileSize(update.sizeBytes)}")
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Button(onClick = onOpenDialog) {
                Text("Download & Install")
            }
        }
    }
}

@Composable
fun AppUpdateDialog(
    state: UpdateUiState,
    onDownloadOrInstall: () -> Unit,
    onOpenInstallPermission: () -> Unit,
    onDismiss: () -> Unit,
) {
    val update = state.availableUpdate ?: return
    val hasDownloadedApk = state.downloadedApk?.exists() == true

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update Available (${update.tagName})") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    buildString {
                        append("v${BuildConfig.VERSION_NAME} → v${update.versionName}")
                        if (update.sizeBytes > 0L) {
                            append(" (${formatFileSize(update.sizeBytes)})")
                        }
                    },
                    style = MaterialTheme.typography.labelLarge,
                )

                Text(
                    update.releaseNotes.ifBlank { "No release notes provided." },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (state.isDownloading) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(
                            progress = { state.downloadProgress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "Downloading APK... ${(state.downloadProgress * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                if (state.needsInstallPermission) {
                    Text(
                        "Permission required: enable \"Install unknown apps\" for CalendarSync, then return here and tap Install Now.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                state.errorMessage?.let { err ->
                    Text(
                        err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            when {
                state.isDownloading -> TextButton(onClick = {}, enabled = false) { Text("Downloading...") }
                state.needsInstallPermission -> TextButton(onClick = onOpenInstallPermission) { Text("Allow Install") }
                hasDownloadedApk -> TextButton(onClick = onDownloadOrInstall) { Text("Install Now") }
                else -> TextButton(onClick = onDownloadOrInstall) { Text("Download & Install") }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isDownloading,
            ) {
                Text("Later")
            }
        },
    )
}

private fun formatFileSize(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}
