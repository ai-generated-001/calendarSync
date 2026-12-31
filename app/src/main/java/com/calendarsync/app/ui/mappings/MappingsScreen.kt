package com.calendarsync.app.ui.mappings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.calendarsync.app.data.local.calendar.LocalCalendarInfo
import com.calendarsync.app.data.remote.google.dto.GoogleCalendarListItemDto
import com.calendarsync.app.domain.model.CalendarMapping
import com.calendarsync.app.domain.model.SyncDirection

@Composable
fun MappingsScreen(
    modifier: Modifier = Modifier,
    viewModel: MappingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showAddDialog by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<CalendarMapping?>(null) }
    var editingDirection by remember { mutableStateOf<CalendarMapping?>(null) }

    Scaffold(
        modifier = modifier,
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    viewModel.loadCalendarsForPicker()
                    showAddDialog = true
                },
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add mapping")
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text("Calendar Mappings", style = MaterialTheme.typography.headlineSmall)
            if (state.mappings.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "No calendar mappings yet. Tap + to pair an OS calendar with Google Calendar.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.mappings, key = { it.id }) { mapping ->
                        MappingCard(
                            mapping = mapping,
                            onToggleEnabled = { viewModel.toggleMappingEnabled(mapping, it) },
                            onEditDirection = { editingDirection = mapping },
                            onDelete = { pendingDelete = mapping },
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddMappingDialog(
            state = state,
            onToggleShowGoogleOs = { viewModel.setShowGoogleOsCalendars(it) },
            onRefresh = { viewModel.loadCalendarsForPicker() },
            onDismiss = { showAddDialog = false },
            onConfirm = { localCal, googleCal, direction ->
                viewModel.addMapping(localCal, googleCal, direction)
                showAddDialog = false
            },
        )
    }

    editingDirection?.let { mapping ->
        AlertDialog(
            onDismissRequest = { editingDirection = null },
            title = { Text("Sync Direction") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SyncDirection.entries.forEach { dir ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.updateDirection(mapping, dir)
                                    editingDirection = null
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = mapping.direction == dir,
                                onClick = {
                                    viewModel.updateDirection(mapping, dir)
                                    editingDirection = null
                                },
                            )
                            Text(directionLabel(dir), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editingDirection = null }) { Text("Close") }
            },
        )
    }

    pendingDelete?.let { mapping ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Remove Mapping?") },
            text = {
                Text(
                    "Removing \"${mapping.localCalendarName} ↔ ${mapping.googleCalendarName}\" only clears the sync link and tracking history. All existing events on both calendars will be kept.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteMapping(mapping.id)
                        pendingDelete = null
                    },
                ) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun MappingCard(
    mapping: CalendarMapping,
    onToggleEnabled: (Boolean) -> Unit,
    onEditDirection: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onEditDirection() },
                ) {
                    Text(
                        "${mapping.localCalendarName} ↔ ${mapping.googleCalendarName}",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        "${directionLabel(mapping.direction)} • Tap to change",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Switch(checked = mapping.enabled, onCheckedChange = onToggleEnabled)
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = "Remove mapping")
                }
            }
        }
    }
}

@Composable
private fun AddMappingDialog(
    state: MappingsUiState,
    onToggleShowGoogleOs: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (LocalCalendarInfo, GoogleCalendarListItemDto, SyncDirection) -> Unit,
) {
    var selectedLocal by remember { mutableStateOf<LocalCalendarInfo?>(null) }
    var selectedGoogle by remember { mutableStateOf<GoogleCalendarListItemDto?>(null) }
    var selectedDirection by remember { mutableStateOf(SyncDirection.TWO_WAY) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Calendar Mapping") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Show Google OS calendars", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = state.showGoogleOsCalendars,
                        onCheckedChange = onToggleShowGoogleOs,
                    )
                }

                Text("1. OS Calendar", style = MaterialTheme.typography.titleSmall)
                if (state.localCalendars.isEmpty()) {
                    Text("No writable OS calendars found.", style = MaterialTheme.typography.bodySmall)
                } else {
                    state.localCalendars.forEach { cal ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedLocal = cal },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selectedLocal?.id == cal.id,
                                onClick = { selectedLocal = cal },
                            )
                            Column {
                                Text(cal.displayName, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${cal.accountName.ifBlank { "Local" }} (${cal.accountType})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("2. Google Calendar", style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = onRefresh) { Text("Refresh") }
                }
                if (state.isLoadingCalendars) {
                    CircularProgressIndicator()
                } else if (state.errorMessage != null) {
                    Text(
                        state.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else if (state.googleCalendars.isEmpty()) {
                    Text("No Google Calendars loaded.", style = MaterialTheme.typography.bodySmall)
                } else {
                    state.googleCalendars.forEach { gcal ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedGoogle = gcal },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selectedGoogle?.id == gcal.id,
                                onClick = { selectedGoogle = gcal },
                            )
                            Text(
                                gcal.summary.ifBlank { gcal.id },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }

                Text("3. Sync Direction", style = MaterialTheme.typography.titleSmall)
                SyncDirection.entries.forEach { dir ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedDirection = dir },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selectedDirection == dir,
                            onClick = { selectedDirection = dir },
                        )
                        Text(directionLabel(dir), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selectedLocal != null && selectedGoogle != null,
                onClick = {
                    val l = selectedLocal ?: return@TextButton
                    val g = selectedGoogle ?: return@TextButton
                    onConfirm(l, g, selectedDirection)
                },
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

private fun directionLabel(direction: SyncDirection): String = when (direction) {
    SyncDirection.TWO_WAY -> "Two-Way (OS ↔ Google)"
    SyncDirection.OS_TO_GOOGLE -> "One-Way (OS → Google)"
    SyncDirection.GOOGLE_TO_OS -> "One-Way (Google → OS)"
}
