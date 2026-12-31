package com.calendarsync.app.data.remote.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.calendarsync.app.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Browser-based OAuth 2.0 + PKCE manager using AppAuth-Android.
 * Requires zero Google Play Services dependencies (safe for ColorOS China ROM).
 */
@Singleton
class GoogleAuthManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val json: Json,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val serviceConfig = AuthorizationServiceConfiguration(
        Uri.parse("https://accounts.google.com/o/oauth2/v2/auth"),
        Uri.parse("https://oauth2.googleapis.com/token"),
    )

    private var authState: AuthState = loadAuthState()

    private val _signedInEmail = MutableStateFlow(loadEmailIfAuthorized())
    val signedInEmail: StateFlow<String?> = _signedInEmail.asStateFlow()

    fun buildAuthorizationIntent(clientId: String): Intent {
        val authService = AuthorizationService(context)
        val request = AuthorizationRequest.Builder(
            serviceConfig,
            clientId.trim(),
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

    suspend fun handleAuthorizationResponse(intent: Intent): Result<String?> {
        val response = AuthorizationResponse.fromIntent(intent)
        val exception = AuthorizationException.fromIntent(intent)

        if (exception != null) {
            return Result.failure(exception)
        }
        if (response == null) {
            return Result.failure(IllegalStateException("Authorization was cancelled or returned no response."))
        }

        val state = AuthState(response, null)
        val authService = AuthorizationService(context)
        val tokenResult = try {
            suspendCancellableCoroutine<Result<String?>> { cont ->
                authService.performTokenRequest(response.createTokenExchangeRequest()) { tokenResp, tokenEx ->
                    state.update(tokenResp, tokenEx)
                    if (tokenEx != null) {
                        if (cont.isActive) cont.resume(Result.failure(tokenEx))
                    } else {
                        persistAuthState(state)
                        if (cont.isActive) cont.resume(Result.success(tokenResp?.accessToken))
                    }
                }
            }
        } finally {
            authService.dispose()
        }

        val accessToken = tokenResult.getOrElse { return Result.failure(it) }
        val email = accessToken?.let { fetchUserEmail(it) } ?: "Google Account"
        authState = state
        persistEmail(email)
        _signedInEmail.value = email
        return Result.success(email)
    }

    suspend fun getValidAccessToken(): String? {
        if (!authState.isAuthorized) return null
        val authService = AuthorizationService(context)
        return try {
            suspendCancellableCoroutine { cont ->
                authState.performActionWithFreshTokens(authService) { accessToken, _, ex ->
                    if (ex != null || accessToken.isNullOrBlank()) {
                        if (cont.isActive) cont.resume(null)
                    } else {
                        persistAuthState(authState)
                        if (cont.isActive) cont.resume(accessToken)
                    }
                }
            }
        } finally {
            authService.dispose()
        }
    }

    suspend fun signOut() {
        authState = AuthState()
        prefs.edit().clear().apply()
        _signedInEmail.value = null
    }

    private suspend fun fetchUserEmail(accessToken: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url("https://www.googleapis.com/oauth2/v3/userinfo")
                .header("Authorization", "Bearer $accessToken")
                .build()
            okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body.string()
                json.parseToJsonElement(body).jsonObject["email"]?.jsonPrimitive?.content
            }
        }.getOrNull()
    }

    private fun loadAuthState(): AuthState {
        val raw = prefs.getString(KEY_AUTH_STATE, null) ?: return AuthState()
        return runCatching { AuthState.jsonDeserialize(raw) }.getOrElse { AuthState() }
    }

    private fun loadEmailIfAuthorized(): String? {
        return if (authState.isAuthorized) {
            prefs.getString(KEY_USER_EMAIL, null) ?: "Google Account"
        } else {
            null
        }
    }

    private fun persistAuthState(state: AuthState) {
        prefs.edit().putString(KEY_AUTH_STATE, state.jsonSerializeString()).apply()
    }

    private fun persistEmail(email: String) {
        prefs.edit().putString(KEY_USER_EMAIL, email).apply()
    }

    companion object {
        private const val PREFS_NAME = "auth_state"
        private const val KEY_AUTH_STATE = "appauth_state_json"
        private const val KEY_USER_EMAIL = "user_email"
    }
}
