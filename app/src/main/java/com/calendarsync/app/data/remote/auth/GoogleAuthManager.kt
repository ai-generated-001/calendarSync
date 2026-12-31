package com.calendarsync.app.data.remote.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.calendarsync.app.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Browser-based OAuth 2.0 + PKCE manager using AppAuth-Android.
 * Requires zero Google Play Services dependencies (safe for ColorOS China ROM).
 */
@Singleton
class GoogleAuthManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val serviceConfig = AuthorizationServiceConfiguration(
        Uri.parse("https://accounts.google.com/o/oauth2/v2/auth"),
        Uri.parse("https://oauth2.googleapis.com/token"),
    )

    private val _signedInEmail = MutableStateFlow<String?>(null)
    val signedInEmail: StateFlow<String?> = _signedInEmail.asStateFlow()

    fun buildAuthorizationIntent(clientId: String): Intent {
        val authService = AuthorizationService(context)
        val request = AuthorizationRequest.Builder(
            serviceConfig,
            clientId,
            ResponseTypeValues.CODE,
            Uri.parse(BuildConfig.GOOGLE_OAUTH_REDIRECT_URI),
        )
            .setScopes(
                "openid",
                "email",
                "https://www.googleapis.com/auth/calendar",
            )
            .build()
        return authService.getAuthorizationRequestIntent(request)
    }

    suspend fun getValidAccessToken(): String? {
        // TODO(M1): Persist AuthState securely and perform fresh token refresh via AppAuth.
        return null
    }

    suspend fun signOut() {
        // TODO(M1): Clear persisted AuthState.
        _signedInEmail.value = null
    }
}
