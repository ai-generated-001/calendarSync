package com.calendarsync.app.data.remote.auth

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class OAuthPkceHelperTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun generateCodeVerifier_producesRfc7636CompliantString() {
        val verifier = OAuthPkceHelper.generateCodeVerifier()
        assertTrue("Expected length in 43..128, got ${verifier.length}", verifier.length in 43..128)
        assertTrue(
            "Verifier must only contain unreserved URL-safe chars",
            verifier.all { it.isLetterOrDigit() || it in "-._~" },
        )
    }

    @Test
    fun computeCodeChallenge_matchesRfc7636AppendixBVector() {
        // RFC 7636 Appendix B test vector
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val expectedChallenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
        assertEquals(expectedChallenge, OAuthPkceHelper.computeCodeChallenge(verifier))
    }

    @Test
    fun buildAuthorizationUrl_containsRequiredGoogleOAuthParams() {
        val url = OAuthPkceHelper.buildAuthorizationUrl(
            clientId = "12345.apps.googleusercontent.com",
            redirectUri = "com.calendarsync.app:/oauth2redirect",
            codeChallenge = "challenge_value",
            state = "state_value",
        )
        val uri = URI.create(url)
        assertEquals("https", uri.scheme)
        assertEquals("accounts.google.com", uri.host)
        assertEquals("/o/oauth2/v2/auth", uri.path)
        assertTrue(url.contains("client_id=12345.apps.googleusercontent.com"))
        assertTrue(url.contains("redirect_uri=com.calendarsync.app%3A%2Foauth2redirect"))
        assertTrue(url.contains("response_type=code"))
        assertTrue(url.contains("code_challenge=challenge_value"))
        assertTrue(url.contains("code_challenge_method=S256"))
        assertTrue(url.contains("state=state_value"))
        assertTrue(url.contains("access_type=offline"))
        assertTrue(url.contains("prompt=consent"))
        assertTrue(url.contains("scope=openid%20email%20https%3A%2F%2Fwww.googleapis.com%2Fauth%2Fcalendar"))
    }

    @Test
    fun parseCallbackQuery_extractsCodeAndState() {
        val result = OAuthPkceHelper.parseCallbackQuery(
            "state=abc_123&code=4%2F0AfJohX_example&scope=email+openid",
        )
        assertTrue(result is OAuthCallbackResult.Success)
        val success = result as OAuthCallbackResult.Success
        assertEquals("4/0AfJohX_example", success.code)
        assertEquals("abc_123", success.state)
    }

    @Test
    fun parseCallbackQuery_extractsErrorAndDescription() {
        val result = OAuthPkceHelper.parseCallbackQuery(
            "error=access_denied&error_description=User+denied+access",
        )
        assertTrue(result is OAuthCallbackResult.Error)
        val err = result as OAuthCallbackResult.Error
        assertEquals("access_denied", err.error)
        assertEquals("User denied access", err.errorDescription)
    }

    @Test
    fun parseCallbackQuery_rejectsBlankOrMissingCode() {
        assertTrue(OAuthPkceHelper.parseCallbackQuery(null) is OAuthCallbackResult.Invalid)
        assertTrue(OAuthPkceHelper.parseCallbackQuery("") is OAuthCallbackResult.Invalid)
        assertTrue(OAuthPkceHelper.parseCallbackQuery("state=only_state") is OAuthCallbackResult.Invalid)
    }

    @Test
    fun parseTokenResponse_parsesSuccessPayload() {
        val body = """
            {
              "access_token": "ya29.test_access",
              "expires_in": 3599,
              "refresh_token": "1//test_refresh",
              "token_type": "Bearer"
            }
        """.trimIndent()
        val result = OAuthPkceHelper.parseTokenResponse(200, body, json)
        assertTrue(result.isSuccess)
        val token = result.getOrThrow()
        assertEquals("ya29.test_access", token.accessToken)
        assertEquals(3599L, token.expiresInSeconds)
        assertEquals("1//test_refresh", token.refreshToken)
    }

    @Test
    fun parseTokenResponse_allowsMissingRefreshTokenOnRefresh() {
        val body = """{"access_token": "ya29.refreshed", "expires_in": 3600}"""
        val result = OAuthPkceHelper.parseTokenResponse(200, body, json)
        assertTrue(result.isSuccess)
        assertNull(result.getOrThrow().refreshToken)
    }

    @Test
    fun parseTokenResponse_surfacesGoogleErrorDetails() {
        val body = """{"error": "invalid_grant", "error_description": "Code was already redeemed."}"""
        val result = OAuthPkceHelper.parseTokenResponse(400, body, json)
        assertTrue(result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue(msg.contains("invalid_grant"))
        assertTrue(msg.contains("Code was already redeemed."))
    }
}
