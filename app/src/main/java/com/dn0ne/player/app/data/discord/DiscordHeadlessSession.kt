package com.dn0ne.player.app.data.discord

import android.util.Log
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Publishes the user's activity through Discord's headless sessions API, the
 * HTTP endpoint made for the Social SDK OAuth grant. Unlike a gateway
 * connection, nothing imitates a Discord client: each update is one
 * authorized request on behalf of the Lotus application.
 *
 * - A session lasts 20 minutes, so it is renewed every [KEEPALIVE_MS].
 * - Updates are coalesced and sent at most once every [MIN_INTERVAL_MS]
 *   (Discord allows about 5 per 20 seconds), honoring 429 Retry-After.
 * - Clearing deletes the session instead of leaving it to expire.
 */
class DiscordHeadlessSession(
    private val scope: CoroutineScope,
    private val client: HttpClient,
    private val onAuthFailed: () -> Unit,
) {
    private data class Request(
        val accessToken: String,
        val applicationId: String,
        val activity: JsonObject?,
    )

    private val desired = MutableStateFlow<Request?>(null)

    @Volatile private var sessionToken: String? = null
    @Volatile private var lastAccessToken: String? = null
    @Volatile private var lastSentAt = 0L
    @Volatile private var blockedUntil = 0L

    private var accessToken: String? = null
    private var applicationId: String = ""

    val isConnected: Boolean
        get() = sessionToken != null

    init {
        scope.launch {
            desired.collectLatest { request ->
                if (request?.activity == null) {
                    deleteSession()
                    return@collectLatest
                }
                // Keep the session alive while this activity is current
                while (true) {
                    waitForTurn()
                    val delayMs = publish(request)
                    delay(delayMs)
                }
            }
        }
    }

    fun connect(accessToken: String, applicationId: String) {
        this.accessToken = accessToken
        this.applicationId = applicationId
    }

    fun setActivity(activity: JsonObject?) {
        val token = accessToken
        desired.value = if (activity == null || token == null) {
            Request(token ?: lastAccessToken.orEmpty(), applicationId, null)
        } else {
            Request(token, applicationId, activity)
        }
    }

    fun disconnect() {
        setActivity(null)
    }

    fun close() {
        // Best effort: clear the status before the scope goes away
        val token = sessionToken ?: return
        val access = lastAccessToken ?: return
        // Own scope: the caller cancels its scope right after this
        CoroutineScope(Dispatchers.IO).launch { runCatching { delete(access, token) } }
    }

    private suspend fun waitForTurn() {
        val now = System.currentTimeMillis()
        val wait = maxOf(lastSentAt + MIN_INTERVAL_MS, blockedUntil) - now
        if (wait > 0) delay(wait)
    }

    /** Sends the activity; returns how long to wait before the next send. */
    private suspend fun publish(request: Request): Long {
        lastSentAt = System.currentTimeMillis()
        lastAccessToken = request.accessToken
        return try {
            var response = post(request, sessionToken)
            if (response.status.value in 400..499 &&
                response.status != HttpStatusCode.Unauthorized &&
                response.status != HttpStatusCode.TooManyRequests &&
                sessionToken != null
            ) {
                // The session probably expired: start a new one
                sessionToken = null
                response = post(request, null)
            }

            when {
                response.status.isSuccess() -> {
                    val body = Json.parseToJsonElement(response.bodyAsText()).jsonObject
                    body["token"]?.jsonPrimitive?.contentOrNull?.let { sessionToken = it }
                    DiscordStatus.set("Status sent")
                    KEEPALIVE_MS
                }

                response.status == HttpStatusCode.TooManyRequests -> {
                    val retryMs = retryAfterMs(response)
                    blockedUntil = System.currentTimeMillis() + retryMs
                    DiscordStatus.set("Discord asked to slow down, retrying in ${retryMs / 1000}s")
                    retryMs
                }

                response.status == HttpStatusCode.Unauthorized -> {
                    sessionToken = null
                    DiscordStatus.set("Discord rejected the sign-in (401)")
                    onAuthFailed()
                    KEEPALIVE_MS
                }

                else -> {
                    DiscordStatus.set(
                        "Couldn't send status: HTTP ${response.status.value} ${response.bodyAsText().take(120)}"
                    )
                    ERROR_RETRY_MS
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Headless session request failed: ${e.message}")
            DiscordStatus.set("Couldn't reach Discord: ${e.message ?: e.javaClass.simpleName}")
            ERROR_RETRY_MS
        }
    }

    private suspend fun post(request: Request, token: String?): HttpResponse =
        client.post("$API/users/@me/headless-sessions") {
            header(HttpHeaders.Authorization, "Bearer ${request.accessToken}")
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("activities", JsonArray(listOf(withRequiredFields(request))))
                token?.let { put("token", it) }
            })
        }

    private fun withRequiredFields(request: Request): JsonObject =
        JsonObject(request.activity!!.toMutableMap().apply {
            put("application_id", JsonPrimitive(request.applicationId))
            put("platform", JsonPrimitive("android"))
        })

    private suspend fun deleteSession() {
        val token = sessionToken ?: return
        val access = lastAccessToken ?: accessToken ?: return
        waitForTurn()
        lastSentAt = System.currentTimeMillis()
        try {
            delete(access, token)
            DiscordStatus.set("Status cleared")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't delete headless session: ${e.message}")
        } finally {
            sessionToken = null
        }
    }

    private suspend fun delete(accessToken: String, token: String) {
        client.post("$API/users/@me/headless-sessions/delete") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("token", token) })
        }
    }

    private suspend fun retryAfterMs(response: HttpResponse): Long {
        val fromBody = runCatching {
            Json.parseToJsonElement(response.bodyAsText()).jsonObject["retry_after"]
                ?.jsonPrimitive?.doubleOrNull
        }.getOrNull()
        val fromHeader = response.headers[HttpHeaders.RetryAfter]?.toDoubleOrNull()
        val seconds = fromBody ?: fromHeader ?: 10.0
        return (seconds * 1000).toLong().coerceIn(1_000L, 10 * 60_000L) + 250
    }

    private companion object {
        const val TAG = "DiscordHeadlessSession"
        const val API = "https://discord.com/api/v10"

        /** Sessions expire after 20 minutes; renew well before that. */
        const val KEEPALIVE_MS = 9 * 60_000L
        const val MIN_INTERVAL_MS = 5_000L
        const val ERROR_RETRY_MS = 60_000L
    }
}
