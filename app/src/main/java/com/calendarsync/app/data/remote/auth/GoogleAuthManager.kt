package com.calendarsync.app.data.remote.auth

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import com.calendarsync.app.BuildConfig
import com.calendarsync.app.domain.repository.AuthFlowEvent
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Direct browser-based OAuth 2.0 + PKCE manager using Custom Tabs and MainActivity deep-link
 * handling (zero Google Play Services and zero AppAuth trampoline activities).
 *
 * Persisting the PKCE verifier/state in SharedPreferences and receiving the redirect directly in
 * singleTask MainActivity avoids AppAuth's AuthorizationManagementActivity race condition on
 * ColorOS / Android 14+ where closing Chrome Custom Tabs prematurely triggers USER_CANCELED.
 */
@Singleton
class GoogleAuthManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val json: Json,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val tokenMutex = Mutex()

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
            // Only clear the UI spinner; keep the persisted PKCE session intact so a redirect
            // delivered moments after onResume() can still complete seamlessly.
            _authFlowEvent.value = null
        }
    }

    fun startAuthorizationFlow(activity: Activity, clientId: String) {
        val trimmedClientId = clientId.trim()
        val redirectUri = BuildConfig.GOOGLE_OAUTH_REDIRECT_URI.trim()
        val codeVerifier = OAuthPkceHelper.generateCodeVerifier()
        val codeChallenge = OAuthPkceHelper.computeCodeChallenge(codeVerifier)
        val state = OAuthPkceHelper.generateState()

        // Commit synchronously so the PKCE session survives process death while in the browser.
        prefs.edit()
            .putString(KEY_PENDING_STATE, state)
            .putString(KEY_PENDING_CODE_VERIFIER, codeVerifier)
            .putString(KEY_PENDING_CLIENT_ID, trimmedClientId)
            .putString(KEY_PENDING_REDIRECT_URI, redirectUri)
            .commit()

        _authFlowEvent.value = AuthFlowEvent.InProgress

        val authUri = Uri.parse(
            OAuthPkceHelper.buildAuthorizationUrl(
                clientId = trimmedClientId,
                redirectUri = redirectUri,
                codeChallenge = codeChallenge,
                state = state,
            ),
        )

        val customTabsPackage = CustomTabsClient.getPackageName(
            activity,
            PREFERRED_CUSTOM_TABS_PACKAGES,
            true,
        ) ?: CustomTabsClient.getPackageName(activity, null)
        if (customTabsPackage != null) {
            val customTabsIntent = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
            customTabsIntent.intent.setPackage(customTabsPackage)
            customTabsIntent.launchUrl(activity, authUri)
        } else {
            val browserIntent = Intent(Intent.ACTION_VIEW, authUri).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            activity.startActivity(browserIntent)
        }
    }

    suspend fun handleAuthorizationResponse(intent: Intent): Result<String?> {
        intent.putExtra(EXTRA_AUTH_HANDLED, true)
        isExchangingToken = true
        _authFlowEvent.value = AuthFlowEvent.InProgress

        try {
            val uri = intent.data
                ?: return failAuth("OAuth redirect arrived without a URI.")

            val callback = OAuthPkceHelper.parseCallbackQuery(uri.encodedQuery)
            val success = when (callback) {
                is OAuthCallbackResult.Error -> {
                    val desc = callback.errorDescription?.let { ": $it" }.orEmpty()
                    return failAuth("Google sign-in returned error '${callback.error}'$desc.")
                }
                is OAuthCallbackResult.Invalid -> {
                    return failAuth(callback.reason)
                }
                is OAuthCallbackResult.Success -> callback
            }

            val pendingState = prefs.getString(KEY_PENDING_STATE, null)
            val pendingVerifier = prefs.getString(KEY_PENDING_CODE_VERIFIER, null)
            val pendingClientId = prefs.getString(KEY_PENDING_CLIENT_ID, null)
            val pendingRedirectUri = prefs.getString(KEY_PENDING_REDIRECT_URI, null)

            if (pendingState.isNullOrBlank() ||
                pendingVerifier.isNullOrBlank() ||
                pendingClientId.isNullOrBlank() ||
                pendingRedirectUri.isNullOrBlank()
            ) {
                return failAuth("Sign-in session expired or was already completed. Please tap Sign in with Google again.")
            }

            if (success.state != pendingState) {
                return failAuth("OAuth state mismatch. Please try signing in again.")
            }

            clearPendingSession()

            val tokenResult = exchangeCodeForTokens(
                code = success.code,
                codeVerifier = pendingVerifier,
                clientId = pendingClientId,
                redirectUri = pendingRedirectUri,
            )

            val tokens = tokenResult.getOrElse { err ->
                return failAuth(err.message ?: "Token exchange failed.", err)
            }

            val expiresAtMs = System.currentTimeMillis() + tokens.expiresInSeconds * 1000L
            persistTokens(
                accessToken = tokens.accessToken,
                refreshToken = tokens.refreshToken,
                expiresAtMs = expiresAtMs,
                clientId = pendingClientId,
            )

            val email = fetchUserEmail(tokens.accessToken) ?: "Google Account"
            persistEmail(email)
            _signedInEmail.value = email
            _authFlowEvent.value = AuthFlowEvent.Success(email)
            return Result.success(email)
        } finally {
            isExchangingToken = false
        }
    }

    suspend fun getValidAccessToken(): String? = tokenMutex.withLock {
        val currentToken = prefs.getString(KEY_ACCESS_TOKEN, null)
        val expiresAtMs = prefs.getLong(KEY_EXPIRES_AT_MS, 0L)
        if (!currentToken.isNullOrBlank() && System.currentTimeMillis() < expiresAtMs - TOKEN_EXPIRY_BUFFER_MS) {
            return@withLock currentToken
        }

        val refreshToken = prefs.getString(KEY_REFRESH_TOKEN, null)
        val clientId = prefs.getString(KEY_CLIENT_ID, null)
        if (refreshToken.isNullOrBlank() || clientId.isNullOrBlank()) {
            return@withLock null
        }

        val refreshResult = refreshAccessToken(refreshToken = refreshToken, clientId = clientId)
        val refreshed = refreshResult.getOrNull() ?: return@withLock null

        val newExpiresAtMs = System.currentTimeMillis() + refreshed.expiresInSeconds * 1000L
        persistTokens(
            accessToken = refreshed.accessToken,
            refreshToken = refreshed.refreshToken ?: refreshToken,
            expiresAtMs = newExpiresAtMs,
            clientId = clientId,
        )
        return@withLock refreshed.accessToken
    }

    suspend fun signOut() {
        tokenMutex.withLock {
            prefs.edit().clear().apply()
            _signedInEmail.value = null
            _authFlowEvent.value = null
        }
    }

    private suspend fun exchangeCodeForTokens(
        code: String,
        codeVerifier: String,
        clientId: String,
        redirectUri: String,
    ): Result<OAuthTokenResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val formBody = FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("client_id", clientId)
                .add("redirect_uri", redirectUri)
                .add("code_verifier", codeVerifier)
                .build()
            val request = Request.Builder()
                .url(OAuthPkceHelper.GOOGLE_TOKEN_ENDPOINT)
                .post(formBody)
                .build()
            okHttpClient.newCall(request).execute().use { resp ->
                val body = resp.body.string()
                OAuthPkceHelper.parseTokenResponse(resp.code, body, json).getOrThrow()
            }
        }
    }

    private suspend fun refreshAccessToken(
        refreshToken: String,
        clientId: String,
    ): Result<OAuthTokenResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val formBody = FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("refresh_token", refreshToken)
                .add("client_id", clientId)
                .build()
            val request = Request.Builder()
                .url(OAuthPkceHelper.GOOGLE_TOKEN_ENDPOINT)
                .post(formBody)
                .build()
            okHttpClient.newCall(request).execute().use { resp ->
                val body = resp.body.string()
                OAuthPkceHelper.parseTokenResponse(resp.code, body, json).getOrThrow()
            }
        }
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

    private fun failAuth(message: String, cause: Throwable? = null): Result<String?> {
        _authFlowEvent.value = AuthFlowEvent.Error(message)
        return Result.failure(cause ?: IllegalStateException(message))
    }

    private fun hasStoredAuthorization(): Boolean {
        val accessToken = prefs.getString(KEY_ACCESS_TOKEN, null)
        val refreshToken = prefs.getString(KEY_REFRESH_TOKEN, null)
        return !refreshToken.isNullOrBlank() || !accessToken.isNullOrBlank()
    }

    private fun loadEmailIfAuthorized(): String? {
        return if (hasStoredAuthorization()) {
            prefs.getString(KEY_USER_EMAIL, null) ?: "Google Account"
        } else {
            null
        }
    }

    private fun persistTokens(
        accessToken: String,
        refreshToken: String?,
        expiresAtMs: Long,
        clientId: String,
    ) {
        val editor = prefs.edit()
            .putString(KEY_ACCESS_TOKEN, accessToken)
            .putLong(KEY_EXPIRES_AT_MS, expiresAtMs)
            .putString(KEY_CLIENT_ID, clientId)
        if (!refreshToken.isNullOrBlank()) {
            editor.putString(KEY_REFRESH_TOKEN, refreshToken)
        }
        editor.apply()
    }

    private fun persistEmail(email: String) {
        prefs.edit().putString(KEY_USER_EMAIL, email).apply()
    }

    private fun clearPendingSession() {
        prefs.edit()
            .remove(KEY_PENDING_STATE)
            .remove(KEY_PENDING_CODE_VERIFIER)
            .remove(KEY_PENDING_CLIENT_ID)
            .remove(KEY_PENDING_REDIRECT_URI)
            .apply()
    }

    companion object {
        const val EXTRA_AUTH_HANDLED = "com.calendarsync.app.EXTRA_AUTH_HANDLED"
        private const val PREFS_NAME = "auth_state"
        private const val KEY_ACCESS_TOKEN = "oauth_access_token"
        private const val KEY_REFRESH_TOKEN = "oauth_refresh_token"
        private const val KEY_EXPIRES_AT_MS = "oauth_expires_at_ms"
        private const val KEY_CLIENT_ID = "oauth_client_id"
        private const val KEY_USER_EMAIL = "user_email"

        private const val KEY_PENDING_STATE = "pending_oauth_state"
        private const val KEY_PENDING_CODE_VERIFIER = "pending_oauth_code_verifier"
        private const val KEY_PENDING_CLIENT_ID = "pending_oauth_client_id"
        private const val KEY_PENDING_REDIRECT_URI = "pending_oauth_redirect_uri"

        private const val TOKEN_EXPIRY_BUFFER_MS = 60_000L

        private val PREFERRED_CUSTOM_TABS_PACKAGES = listOf(
            "com.android.chrome",
            "com.chrome.beta",
            "com.chrome.dev",
            "com.microsoft.emmx",
            "org.mozilla.firefox",
            "com.brave.browser",
        )

        fun isAuthCallbackIntent(intent: Intent?): Boolean {
            if (intent == null || intent.getBooleanExtra(EXTRA_AUTH_HANDLED, false)) return false
            if (intent.action != Intent.ACTION_VIEW) return false
            val data = intent.data ?: return false
            val expectedScheme = Uri.parse(BuildConfig.GOOGLE_OAUTH_REDIRECT_URI).scheme
            return !expectedScheme.isNullOrBlank() && data.scheme.equals(expectedScheme, ignoreCase = true)
        }
    }
}
