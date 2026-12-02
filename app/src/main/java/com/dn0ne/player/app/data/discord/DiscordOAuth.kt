package com.dn0ne.player.app.data.discord

import android.net.Uri
import android.util.Base64
import com.dn0ne.player.core.data.DiscordCredentials
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.bodyAsText
import io.ktor.http.parameters
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Discord's official OAuth2 sign-in (authorization code + PKCE) with the
 * Social SDK presence scope. The app never sees the user's password or
 * account token; Discord issues a token only for setting presence.
 *
 * Requires a Discord application with Social SDK enabled, "Public Client"
 * turned on under OAuth2, and [REDIRECT_URI] added under OAuth2 → Redirects.
 */
object DiscordOAuth {
    const val REDIRECT_URI = "lotus-auth://discord/callback"
    const val SCOPES = "openid sdk.social_layer_presence"

    private const val AUTHORIZE_URL = "https://discord.com/oauth2/authorize"
    private const val TOKEN_URL = "https://discord.com/api/v10/oauth2/token"

    @Serializable
    data class PendingLogin(
        val applicationId: String,
        val verifier: String,
        val state: String,
    )

    class InvalidGrantException : Exception("Discord refused the sign-in grant")

    class TokenRequestException(message: String) : Exception(message)

    fun newPendingLogin(applicationId: String): PendingLogin {
        val verifier = randomBase64Url(64)
        return PendingLogin(
            applicationId = applicationId,
            verifier = verifier,
            state = randomBase64Url(16),
        )
    }

    fun authorizeUri(pending: PendingLogin): Uri =
        Uri.parse(AUTHORIZE_URL).buildUpon()
            .appendQueryParameter("client_id", pending.applicationId)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("scope", SCOPES)
            .appendQueryParameter("state", pending.state)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challengeFor(pending.verifier))
            .build()

    suspend fun exchangeCode(
        client: HttpClient,
        pending: PendingLogin,
        code: String,
    ): DiscordCredentials = requestToken(
        client = client,
        applicationId = pending.applicationId,
        form = mapOf(
            "grant_type" to "authorization_code",
            "code" to code,
            "redirect_uri" to REDIRECT_URI,
            "code_verifier" to pending.verifier,
        )
    )

    suspend fun refresh(
        client: HttpClient,
        applicationId: String,
        refreshToken: String,
    ): DiscordCredentials = requestToken(
        client = client,
        applicationId = applicationId,
        form = mapOf(
            "grant_type" to "refresh_token",
            "refresh_token" to refreshToken,
        )
    )

    /** Best-effort: tells Discord to invalidate the token on log out. */
    suspend fun revoke(client: HttpClient, credentials: DiscordCredentials) {
        try {
            client.submitForm(
                url = "$TOKEN_URL/revoke",
                formParameters = parameters {
                    append("client_id", credentials.applicationId)
                    append("token", credentials.refreshToken ?: credentials.accessToken)
                    append(
                        "token_type_hint",
                        if (credentials.refreshToken != null) "refresh_token" else "access_token"
                    )
                }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private suspend fun requestToken(
        client: HttpClient,
        applicationId: String,
        form: Map<String, String>,
    ): DiscordCredentials {
        val response = client.submitForm(
            url = TOKEN_URL,
            formParameters = parameters {
                append("client_id", applicationId)
                form.forEach { (name, value) -> append(name, value) }
            }
        )
        val body = response.bodyAsText()
        val json = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()

        if (response.status.value in 200..299 && json != null) {
            val accessToken = json["access_token"]?.jsonPrimitive?.contentOrNull
                ?: throw TokenRequestException("No access token in response")
            val expiresIn = json["expires_in"]?.jsonPrimitive?.longOrNull ?: 604_800L
            return DiscordCredentials(
                accessToken = accessToken,
                refreshToken = json["refresh_token"]?.jsonPrimitive?.contentOrNull,
                expiresAtMs = System.currentTimeMillis() + expiresIn * 1000,
                applicationId = applicationId,
            )
        }

        val error = json?.get("error")?.jsonPrimitive?.contentOrNull
        if (error == "invalid_grant") throw InvalidGrantException()
        val description = json?.get("error_description")?.jsonPrimitive?.contentOrNull
        throw TokenRequestException(
            "HTTP ${response.status.value}: ${error ?: ""} ${description ?: body.take(200)}".trim()
        )
    }

    private fun challengeFor(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return base64Url(digest)
    }

    private fun randomBase64Url(byteCount: Int): String {
        val bytes = ByteArray(byteCount).also { SecureRandom().nextBytes(it) }
        return base64Url(bytes)
    }

    private fun base64Url(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
}
