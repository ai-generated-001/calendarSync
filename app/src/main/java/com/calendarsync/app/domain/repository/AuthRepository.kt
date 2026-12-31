package com.calendarsync.app.domain.repository

import android.app.Activity
import android.content.Intent
import kotlinx.coroutines.flow.Flow

data class AuthAccountState(
    val isSignedIn: Boolean = false,
    val email: String? = null,
)

sealed interface AuthFlowEvent {
    data object InProgress : AuthFlowEvent
    data class Success(val email: String) : AuthFlowEvent
    data class Error(val message: String) : AuthFlowEvent
}

interface AuthRepository {
    fun observeAccountState(): Flow<AuthAccountState>
    fun observeAuthFlowEvent(): Flow<AuthFlowEvent?>
    fun clearAuthFlowEvent()
    fun resetInProgressIfIdle()
    fun startAuthorizationFlow(activity: Activity, clientId: String)
    suspend fun handleAuthorizationResponse(intent: Intent): Result<String?>
    suspend fun getValidAccessToken(): String?
    suspend fun signOut()
}
