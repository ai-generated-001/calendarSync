package com.calendarsync.app.data.remote.auth

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.calendarsync.app.BuildConfig
import com.calendarsync.app.domain.repository.AuthFlowEvent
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
 * Browser-based OAuth 2.0 + PKCE manager using AppAuth-Android's PendingIntent flow.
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
    private var activeAuthService: AuthorizationService? = null
    @Volatile
    private var isExchangingToken: Boolean = false

    private val _signedInEmail = MutableStateFlow(loadEmailIfAuthorized())
    val signedInEmail: StateFlow<String?> = _signedInEmail.asStateFlow()

    private val _authFlowEvent = MutableStateFlow<AuthFlowEvent?>(null)
    val authFlowEvent: StateFlow<AuthFlowEvent?> = _authFlowEvent.asStateFlow()

    fun clearAuthFlowEvent() {
        _authFlowEvent.value = null
    }

    fun resetInProgressIfIdle() {
        if (!isExchangingToken && _authFlowEvent.value is AuthFlowEvent.InProgress) {
            _authFlowEvent.value = null
            disposeActiveAuthService()
        }
    }

    private fun disposeActiveAuthService() {
        activeAuthService?.let { service ->
            runCatching { service.dispose() }
        }
        activeAuthService = null
    }

    fun startAuthorizationFlow(activity: Activity, clientId: String) {
        disposeActiveAuthService()
        _authFlowEvent.value = AuthFlowEvent.InProgress
        val authService = AuthorizationService(activity)
        activeAuthService = authService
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

        val completeIntent = Intent(activity, activity::class.java).apply {
            action = ACTION_AUTH_COMPLETE
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val cancelIntent = Intent(activity, activity::class.java).apply {
            action = ACTION_AUTH_CANCELLED
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }

        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        val completePendingIntent = PendingIntent.getActivity(activity, REQ_CODE_COMPLETE, completeIntent, flags)
        val cancelPendingIntent = PendingIntent.getActivity(activity, REQ_CODE_CANCEL, cancelIntent, flags)

        authService.performAuthorizationRequest(request, completePendingIntent, cancelPendingIntent)
    }

    suspend fun handleAuthorizationResponse(intent: Intent): Result<String?> {
        disposeActiveAuthService()
        intent.putExtra(EXTRA_AUTH_HANDLED, true)
        val response = AuthorizationResponse.fromIntent(intent)
        val exception = AuthorizationException.fromIntent(intent)

        if (exception != null) {
            val message = if (exception.code == AuthorizationException.GeneralErrors.USER_CANCELED_AUTH_FLOW.code) {
                "Sign-in was cancelled before returning to the app. If you completed Google sign-in, try using Chrome or a browser that allows custom-scheme redirects (com.calendarsync.app:/oauth2redirect)."
            } else {
                exception.errorDescription ?: exception.message ?: "OAuth sign-in failed (${exception.code})."
            }
            _authFlowEvent.value = AuthFlowEvent.Error(message)
            return Result.failure(exception)
        }
        if (response == null) {
            val msg = if (intent.action == ACTION_AUTH_CANCELLED) {
                "Sign-in was cancelled before returning to the app."
            } else {
                "Authorization returned no response."
            }
            _authFlowEvent.value = AuthFlowEvent.Error(msg)
            return Result.failure(IllegalStateException(msg))
        }

        val state = AuthState(response, null)
        val authService = AuthorizationService(context)
        isExchangingToken = true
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
            isExchangingToken = false
            authService.dispose()
        }

        val accessToken = tokenResult.getOrElse { err ->
            val msg = err.message ?: "Token exchange failed."
            _authFlowEvent.value = AuthFlowEvent.Error(msg)
            return Result.failure(err)
        }
        val email = accessToken?.let { fetchUserEmail(it) } ?: "Google Account"
        authState = state
        persistEmail(email)
        _signedInEmail.value = email
        _authFlowEvent.value = AuthFlowEvent.Success(email)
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
        disposeActiveAuthService()
        authState = AuthState()
        prefs.edit().clear().apply()
        _signedInEmail.value = null
        _authFlowEvent.value = null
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
        const val ACTION_AUTH_COMPLETE = "com.calendarsync.app.ACTION_AUTH_COMPLETE"
        const val ACTION_AUTH_CANCELLED = "com.calendarsync.app.ACTION_AUTH_CANCELLED"
        const val EXTRA_AUTH_HANDLED = "com.calendarsync.app.EXTRA_AUTH_HANDLED"
        private const val REQ_CODE_COMPLETE = 9001
        private const val REQ_CODE_CANCEL = 9002
        private const val PREFS_NAME = "auth_state"
        private const val KEY_AUTH_STATE = "appauth_state_json"
        private const val KEY_USER_EMAIL = "user_email"

        fun isAuthCallbackIntent(intent: Intent?): Boolean {
            if (intent == null || intent.getBooleanExtra(EXTRA_AUTH_HANDLED, false)) return false
            return intent.action == ACTION_AUTH_COMPLETE ||
                intent.action == ACTION_AUTH_CANCELLED ||
                AuthorizationResponse.fromIntent(intent) != null ||
                AuthorizationException.fromIntent(intent) != null
        }
    }
}
