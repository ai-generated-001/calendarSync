package com.calendarsync.app.domain.repository

import android.content.Intent
import kotlinx.coroutines.flow.Flow

data class AuthAccountState(
    val isSignedIn: Boolean = false,
    val email: String? = null,
)

interface AuthRepository {
    fun observeAccountState(): Flow<AuthAccountState>
    fun buildAuthorizationIntent(clientId: String): Intent
    suspend fun handleAuthorizationResponse(intent: Intent): Result<String?>
    suspend fun getValidAccessToken(): String?
    suspend fun signOut()
}
