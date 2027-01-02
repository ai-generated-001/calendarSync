package com.calendarsync.app.data.remote.auth

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

sealed interface OAuthCallbackResult {
    data class Success(val code: String, val state: String?) : OAuthCallbackResult
    data class Error(val error: String, val errorDescription: String?) : OAuthCallbackResult
    data class Invalid(val reason: String) : OAuthCallbackResult
}

data class OAuthTokenResponse(
    val accessToken: String,
    val expiresInSeconds: Long,
    val refreshToken: String?,
)

/**
 * Pure-Kotlin RFC 7636 PKCE and Google OAuth 2.0 URL / callback / token helpers.
 */
object OAuthPkceHelper {
    const val GOOGLE_AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
    const val GOOGLE_TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
    val DEFAULT_SCOPES: List<String> = listOf(
        "openid",
        "email",
        "https://www.googleapis.com/auth/calendar",
    )

    fun generateCodeVerifier(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(64)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun computeCodeChallenge(codeVerifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(codeVerifier.toByteArray(StandardCharsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    fun generateState(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(24)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun buildAuthorizationUrl(
        clientId: String,
        redirectUri: String,
        codeChallenge: String,
        state: String,
        scopes: List<String> = DEFAULT_SCOPES,
    ): String {
        val params = listOf(
            "client_id" to clientId.trim(),
            "redirect_uri" to redirectUri.trim(),
            "response_type" to "code",
            "scope" to scopes.joinToString(" "),
            "code_challenge" to codeChallenge,
            "code_challenge_method" to "S256",
            "state" to state,
            "access_type" to "offline",
            "prompt" to "consent",
        )
        val query = params.joinToString("&") { (k, v) -> "${urlEncode(k)}=${urlEncode(v)}" }
        return "$GOOGLE_AUTH_ENDPOINT?$query"
    }

    fun parseCallbackQuery(encodedQuery: String?): OAuthCallbackResult {
        if (encodedQuery.isNullOrBlank()) {
            return OAuthCallbackResult.Invalid("OAuth redirect returned no query parameters.")
        }
        val params = mutableMapOf<String, String>()
        encodedQuery.split("&").forEach { pair ->
            if (pair.isBlank()) return@forEach
            val idx = pair.indexOf('=')
            if (idx >= 0) {
                val key = urlDecode(pair.substring(0, idx))
                val value = urlDecode(pair.substring(idx + 1))
                params[key] = value
            } else {
                params[urlDecode(pair)] = ""
            }
        }

        val error = params["error"]?.takeIf { it.isNotBlank() }
        if (error != null) {
            return OAuthCallbackResult.Error(
                error = error,
                errorDescription = params["error_description"]?.takeIf { it.isNotBlank() },
            )
        }

        val code = params["code"]?.takeIf { it.isNotBlank() }
            ?: return OAuthCallbackResult.Invalid("OAuth redirect did not include an authorization code.")

        return OAuthCallbackResult.Success(
            code = code,
            state = params["state"]?.takeIf { it.isNotBlank() },
        )
    }

    fun parseTokenResponse(httpCode: Int, body: String, json: Json): Result<OAuthTokenResponse> {
        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        val error = obj?.get("error")?.jsonPrimitive?.contentOrNull
        val errorDescription = obj?.get("error_description")?.jsonPrimitive?.contentOrNull

        if (httpCode !in 200..299 || !error.isNullOrBlank()) {
            val detail = listOfNotNull(error, errorDescription).joinToString(": ").ifBlank {
                "HTTP $httpCode"
            }
            return Result.failure(IllegalStateException("Google token request failed ($detail)."))
        }

        val accessToken = obj?.get("access_token")?.jsonPrimitive?.contentOrNull
        if (accessToken.isNullOrBlank()) {
            return Result.failure(IllegalStateException("Google token response was missing access_token."))
        }
        val expiresIn = obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L
        val refreshToken = obj["refresh_token"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

        return Result.success(
            OAuthTokenResponse(
                accessToken = accessToken,
                expiresInSeconds = expiresIn,
                refreshToken = refreshToken,
            ),
        )
    }

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun urlDecode(value: String): String =
        URLDecoder.decode(value, StandardCharsets.UTF_8.name())
}
