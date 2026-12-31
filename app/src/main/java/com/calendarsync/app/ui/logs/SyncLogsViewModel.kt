package com.calendarsync.app.ui.logs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.calendarsync.app.domain.repository.SyncLogEntry
import com.calendarsync.app.domain.repository.SyncLogRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class SyncLogsViewModel @Inject constructor(
    syncLogRepository: SyncLogRepository,
) : ViewModel() {
    val logs: StateFlow<List<SyncLogEntry>> = syncLogRepository
        .observeRecentLogs(50)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}
