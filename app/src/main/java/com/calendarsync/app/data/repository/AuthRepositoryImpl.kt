package com.calendarsync.app.data.repository

import android.app.Activity
import android.content.Intent
import com.calendarsync.app.data.remote.auth.GoogleAuthManager
import com.calendarsync.app.domain.repository.AuthAccountState
import com.calendarsync.app.domain.repository.AuthFlowEvent
import com.calendarsync.app.domain.repository.AuthRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val authManager: GoogleAuthManager,
) : AuthRepository {

    override fun observeAccountState(): Flow<AuthAccountState> =
        authManager.signedInEmail.map { email ->
            AuthAccountState(
                isSignedIn = !email.isNullOrBlank(),
                email = email,
            )
        }

    override fun observeAuthFlowEvent(): Flow<AuthFlowEvent?> = authManager.authFlowEvent

    override fun clearAuthFlowEvent() = authManager.clearAuthFlowEvent()

    override fun resetInProgressIfIdle() = authManager.resetInProgressIfIdle()

    override fun startAuthorizationFlow(activity: Activity, clientId: String) =
        authManager.startAuthorizationFlow(activity, clientId)

    override suspend fun handleAuthorizationResponse(intent: Intent): Result<String?> =
        authManager.handleAuthorizationResponse(intent)

    override suspend fun getValidAccessToken(): String? = authManager.getValidAccessToken()

    override suspend fun signOut() = authManager.signOut()
}
