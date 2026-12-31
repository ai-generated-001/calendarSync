package com.calendarsync.app.data.repository

import com.calendarsync.app.data.remote.auth.GoogleAuthManager
import com.calendarsync.app.domain.repository.AuthAccountState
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

    override suspend fun getValidAccessToken(): String? = authManager.getValidAccessToken()

    override suspend fun signOut() = authManager.signOut()
}
