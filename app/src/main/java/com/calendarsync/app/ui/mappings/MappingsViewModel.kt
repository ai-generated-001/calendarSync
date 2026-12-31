package com.calendarsync.app.ui.mappings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.calendarsync.app.data.local.calendar.LocalCalendarInfo
import com.calendarsync.app.data.local.calendar.OsCalendarGateway
import com.calendarsync.app.data.local.db.dao.SyncedEventDao
import com.calendarsync.app.data.remote.google.GoogleCalendarGateway
import com.calendarsync.app.data.remote.google.dto.GoogleCalendarListItemDto
import com.calendarsync.app.domain.model.CalendarMapping
import com.calendarsync.app.domain.model.SyncDirection
import com.calendarsync.app.domain.repository.AuthRepository
import com.calendarsync.app.domain.repository.MappingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class MappingsUiState(
    val mappings: List<CalendarMapping> = emptyList(),
    val localCalendars: List<LocalCalendarInfo> = emptyList(),
    val googleCalendars: List<GoogleCalendarListItemDto> = emptyList(),
    val showGoogleOsCalendars: Boolean = false,
    val isLoadingCalendars: Boolean = false,
    val isSignedIn: Boolean = false,
    val errorMessage: String? = null,
)

@HiltViewModel
class MappingsViewModel @Inject constructor(
    private val mappingRepository: MappingRepository,
    private val authRepository: AuthRepository,
    private val osCalendarGateway: OsCalendarGateway,
    private val googleCalendarGateway: GoogleCalendarGateway,
    private val syncedEventDao: SyncedEventDao,
) : ViewModel() {

    private val localCalendars = MutableStateFlow<List<LocalCalendarInfo>>(emptyList())
    private val googleCalendars = MutableStateFlow<List<GoogleCalendarListItemDto>>(emptyList())
    private val showGoogleOsCalendars = MutableStateFlow(false)
    private val isLoadingCalendars = MutableStateFlow(false)
    private val errorMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<MappingsUiState> = combine(
        mappingRepository.observeMappings(),
        authRepository.observeAccountState(),
        combine(localCalendars, googleCalendars, showGoogleOsCalendars, isLoadingCalendars, errorMessage) { l, g, s, load, err ->
            PickerState(l, g, s, load, err)
        },
    ) { mappings, account, p ->
        MappingsUiState(
            mappings = mappings,
            localCalendars = p.localCalendars,
            googleCalendars = p.googleCalendars,
            showGoogleOsCalendars = p.showGoogleOsCalendars,
            isLoadingCalendars = p.isLoadingCalendars,
            isSignedIn = account.isSignedIn,
            errorMessage = p.errorMessage,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MappingsUiState())

    private data class PickerState(
        val localCalendars: List<LocalCalendarInfo>,
        val googleCalendars: List<GoogleCalendarListItemDto>,
        val showGoogleOsCalendars: Boolean,
        val isLoadingCalendars: Boolean,
        val errorMessage: String?,
    )

    fun setShowGoogleOsCalendars(show: Boolean) {
        showGoogleOsCalendars.value = show
        loadLocalCalendars()
    }

    fun loadCalendarsForPicker() {
        loadLocalCalendars()
        loadGoogleCalendars()
    }

    private fun loadLocalCalendars() {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    osCalendarGateway.listCalendars(includeGoogleAccounts = showGoogleOsCalendars.value)
                }
            }.onSuccess {
                localCalendars.value = it
            }.onFailure {
                errorMessage.value = "Failed to read OS calendars: ${it.message}"
            }
        }
    }

    private fun loadGoogleCalendars() {
        viewModelScope.launch {
            isLoadingCalendars.value = true
            errorMessage.value = null
            try {
                val token = authRepository.getValidAccessToken()
                if (token.isNullOrBlank()) {
                    googleCalendars.value = emptyList()
                    errorMessage.value = "Sign in to Google on the Home screen to load Google Calendars."
                } else {
                    googleCalendars.value = googleCalendarGateway.listCalendars(token)
                }
            } catch (t: Throwable) {
                errorMessage.value = "Failed to load Google Calendars: ${t.message}"
            } finally {
                isLoadingCalendars.value = false
            }
        }
    }

    fun addMapping(
        localCalendar: LocalCalendarInfo,
        googleCalendar: GoogleCalendarListItemDto,
        direction: SyncDirection,
    ) {
        viewModelScope.launch {
            val email = authRepository.observeAccountState().first().email.orEmpty()
            mappingRepository.upsertMapping(
                CalendarMapping(
                    accountEmail = email,
                    localCalendarId = localCalendar.id,
                    localCalendarName = localCalendar.displayName,
                    googleCalendarId = googleCalendar.id,
                    googleCalendarName = googleCalendar.summary.ifBlank { googleCalendar.id },
                    direction = direction,
                    enabled = true,
                ),
            )
        }
    }

    fun toggleMappingEnabled(mapping: CalendarMapping, enabled: Boolean) {
        viewModelScope.launch {
            mappingRepository.upsertMapping(mapping.copy(enabled = enabled))
        }
    }

    fun updateDirection(mapping: CalendarMapping, direction: SyncDirection) {
        viewModelScope.launch {
            mappingRepository.upsertMapping(mapping.copy(direction = direction))
        }
    }

    /**
     * Deletes only the mapping and Room tracking rows. Existing events on both calendars are kept.
     */
    fun deleteMapping(mappingId: Long) {
        viewModelScope.launch {
            syncedEventDao.deleteByMapping(mappingId)
            mappingRepository.deleteMapping(mappingId)
        }
    }
}
