package com.calendarsync.app.ui.dashboard

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.calendarsync.app.data.remote.update.AvailableUpdate
import com.calendarsync.app.domain.model.SyncResult
import com.calendarsync.app.sync.coloros.ColorOsHelper
import com.calendarsync.app.ui.updates.UpdateAvailableBanner
import java.text.DateFormat
import java.util.Date

@Composable
fun DashboardScreen(
    onOpenColorOsGuide: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    availableUpdate: AvailableUpdate? = null,
    onOpenUpdateDialog: () -> Unit = {},
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var hasCalendarPerms by remember { mutableStateOf(hasCalendarPermissions(context)) }
    var isBatteryExempt by remember { mutableStateOf(ColorOsHelper.isIgnoringBatteryOptimizations(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCalendarPerms = hasCalendarPermissions(context)
                isBatteryExempt = ColorOsHelper.isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        hasCalendarPerms = hasCalendarPermissions(context)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("CalendarSync", style = MaterialTheme.typography.headlineMedium)
        Text(
            "OS Calendar ↔ Google Calendar sync for ColorOS 17",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (availableUpdate != null) {
            UpdateAvailableBanner(
                update = availableUpdate,
                onOpenDialog = onOpenUpdateDialog,
            )
        }

        // Permissions Banner
        if (!hasCalendarPerms) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Calendar permissions required",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Text(
                        "Grant Read & Write Calendar access (and Notifications on Android 13+ for sync error alerts).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Button(
                        onClick = {
                            val perms = buildList {
                                add(Manifest.permission.READ_CALENDAR)
                                add(Manifest.permission.WRITE_CALENDAR)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    add(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }.toTypedArray()
                            permLauncher.launch(perms)
                        },
                    ) {
                        Text("Grant Permissions")
                    }
                }
            }
        }

        // Google Account Card
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Google Account", style = MaterialTheme.typography.titleMedium)
                if (state.accountState.isSignedIn) {
                    Text("Signed in as: ${state.accountState.email ?: "Google Account"}")
                } else if (state.effectiveOAuthClientId.isBlank()) {
                    Text(
                        "No OAuth Client ID configured yet. Add your Android OAuth Client ID in Settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    OutlinedButton(onClick = onOpenSettings) {
                        Text("Open Settings")
                    }
                } else {
                    Text(
                        "Browser-based OAuth 2.0 + PKCE (no Google Play Services required).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(
                        onClick = {
                            context.findActivity()?.let { activity ->
                                viewModel.startSignIn(activity)
                            }
                        },
                        enabled = !state.isSigningIn,
                    ) {
                        if (state.isSigningIn) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.height(18.dp),
                            )
                        } else {
                            Text("Sign in with Google")
                        }
                    }
                }
            }
        }

        // Sync Controls Card
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Sync Status", style = MaterialTheme.typography.titleMedium)
                Text("Enabled mappings: ${state.enabledMappingsCount}")
                Text(
                    "Last sync: ${
                        state.lastSyncedAtEpochMs?.let {
                            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))
                        } ?: "Never"
                    }",
                    style = MaterialTheme.typography.bodySmall,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { viewModel.syncNow() },
                        enabled = !state.isSyncing && !state.isPreviewing && hasCalendarPerms && state.accountState.isSignedIn,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (state.isSyncing) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.height(18.dp),
                            )
                        } else {
                            Text("Sync Now")
                        }
                    }

                    OutlinedButton(
                        onClick = { viewModel.runDryRunPreview() },
                        enabled = !state.isSyncing && !state.isPreviewing && hasCalendarPerms && state.accountState.isSignedIn,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (state.isPreviewing) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.height(18.dp),
                            )
                        } else {
                            Text("Dry Run")
                        }
                    }
                }

                state.statusMessage?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                state.errorMessage?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }

        // ColorOS 17 Guide Card
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ColorOS 17 Background Reliability", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (isBatteryExempt) {
                        "Battery optimization: Exempt (good)"
                    } else {
                        "Battery optimization: Restricted (may pause background sync)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isBatteryExempt) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                OutlinedButton(onClick = onOpenColorOsGuide) {
                    Text("Open Setup Guide")
                }
            }
        }
    }

    state.previewResults?.let { results ->
        DryRunPreviewDialog(
            results = results,
            onDismiss = { viewModel.dismissPreview() },
        )
    }
}

@Composable
private fun DryRunPreviewDialog(
    results: List<SyncResult>,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Dry Run Preview (No changes written)") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                results.forEach { r ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(r.mappingName.ifBlank { "Mapping #${r.mappingId}" }, style = MaterialTheme.typography.titleSmall)
                        if (!r.success) {
                            Text(
                                "Error: ${r.errorMessage}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        } else {
                            Text(
                                buildString {
                                    append("OS: +${r.createdLocal} create, ~${r.updatedLocal} update, -${r.deletedLocal} delete\n")
                                    append("Google: +${r.createdRemote} create, ~${r.updatedRemote} update, -${r.deletedRemote} delete\n")
                                    append("Linked existing: ${r.linkedExisting} | Conflicts resolved: ${r.conflictsResolved}")
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

private fun hasCalendarPermissions(context: Context): Boolean {
    val read = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
    val write = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
    return read && write
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
