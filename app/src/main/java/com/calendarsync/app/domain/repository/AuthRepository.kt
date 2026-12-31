package com.calendarsync.app.domain.repository

import kotlinx.coroutines.flow.Flow

data class AuthAccountState(
    val isSignedIn: Boolean = false,
    val email: String? = null,
)

interface AuthRepository {
    fun observeAccountState(): Flow<AuthAccountState>
    suspend fun getValidAccessToken(): String?
    suspend fun signOut()
}
