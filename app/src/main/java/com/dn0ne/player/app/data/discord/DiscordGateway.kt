package com.dn0ne.player.app.data.discord

import android.util.Log
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/**
 * Minimal Discord gateway client that keeps a session alive and publishes
 * presence updates (opcode 3) for the logged in user.
 *
 * To keep traffic close to a normal client it:
 * - resumes the existing session after a dropped connection instead of
 *   logging in again (identify),
 * - backs off exponentially when connections fail,
 * - sends at most one presence update every few seconds,
 * - stops completely if Discord rejects the token, instead of retrying.
 */
class DiscordGateway(
    private val scope: CoroutineScope,
    private val onAuthFailed: () -> Unit,
) {
    private val client = HttpClient(CIO) {
        install(WebSockets)
    }
    private val json = Json { ignoreUnknownKeys = true }

    private var job: Job? = null
    private var currentToken: String? = null
    private var applicationId: String = ""

    // Session state used to resume instead of identifying again
    @Volatile private var sessionId: String? = null
    @Volatile private var resumeGatewayUrl: String? = null
    @Volatile private var sequence: Long? = null

    /**
     * Latest activity to show. `JsonNull` clears the presence.
     * `null` means nothing has been requested yet.
     */
    private val activity = MutableStateFlow<JsonElement?>(null)

    val isConnected: Boolean
        get() = job?.isActive == true

    /** [token] is an OAuth2 access token from Discord's official sign-in. */
    fun connect(token: String, applicationId: String) {
        if (job?.isActive == true && currentToken == token && this.applicationId == applicationId) return
        disconnect()
        currentToken = token
        this.applicationId = applicationId
        job = scope.launch { runLoop(token) }
    }

    fun disconnect() {
        job?.cancel()
        job = null
        currentToken = null
        clearSession()
    }

    fun setActivity(activity: JsonObject?) {
        this.activity.value = activity ?: JsonNull
    }

    fun close() {
        disconnect()
        client.close()
    }

    private fun clearSession() {
        sessionId = null
        resumeGatewayUrl = null
        sequence = null
    }

    private class AuthFailedException : Exception()

    private suspend fun runLoop(token: String) {
        var backoffMs = MIN_BACKOFF_MS
        while (scope.isActive) {
            val startedAt = System.currentTimeMillis()
            try {
                runSession(token)
            } catch (e: AuthFailedException) {
                Log.w(TAG, "Discord rejected the access token")
                DiscordStatus.set("Discord rejected the sign-in token (4004)")
                clearSession()
                onAuthFailed()
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Gateway connection failed: ${e.message}")
                DiscordStatus.set("Connection failed: ${e.javaClass.simpleName} ${e.message ?: ""}")
            }

            // A session that stayed up for a while resets the backoff
            if (System.currentTimeMillis() - startedAt > 60_000L) {
                backoffMs = MIN_BACKOFF_MS
            }
            delay(backoffMs + Random.nextLong(0, 1_000))
            backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
        }
    }

    private suspend fun runSession(token: String) {
        val url = resumeGatewayUrl?.let { "$it/?v=10&encoding=json" } ?: GATEWAY_URL

        DiscordStatus.set("Connecting to Discord…")
        client.webSocket(url) {
            val heartbeatAcked = AtomicBoolean(true)
            var established = false
            var heartbeatJob: Job? = null
            var presenceJob: Job? = null
            val sendMutex = Mutex()

            suspend fun sendJson(payload: JsonObject) = sendMutex.withLock {
                send(Frame.Text(payload.toString()))
            }

            fun startPresence() {
                if (presenceJob != null) return
                presenceJob = launch {
                    activity.filterNotNull().collect {
                        sendJson(presenceUpdate(it))
                        DiscordStatus.set(
                            if (it is JsonObject) "Connected, status sent" else "Connected, status cleared"
                        )
                        // Discord allows only a few presence updates per
                        // minute; StateFlow keeps just the latest one meanwhile
                        delay(PRESENCE_MIN_INTERVAL_MS)
                    }
                }
            }

            try {
                for (frame in incoming) {
                    if (frame !is Frame.Text) continue
                    val message = json.parseToJsonElement(frame.readText()).jsonObject

                    message["s"]?.jsonPrimitive?.longOrNull?.let { sequence = it }

                    when (message["op"]?.jsonPrimitive?.intOrNull) {
                        OP_HELLO -> {
                            val interval = message["d"]?.jsonObject
                                ?.get("heartbeat_interval")?.jsonPrimitive?.longOrNull
                                ?: 41_250L

                            heartbeatJob = launch {
                                delay((interval * Random.nextDouble()).toLong())
                                while (isActive) {
                                    if (!heartbeatAcked.getAndSet(false)) {
                                        // Zombie connection: reconnect and resume
                                        this@webSocket.close(
                                            CloseReason(4000, "Heartbeat not acknowledged")
                                        )
                                        return@launch
                                    }
                                    sendJson(heartbeat(sequence))
                                    delay(interval)
                                }
                            }

                            val session = sessionId
                            val seq = sequence
                            if (session != null && seq != null) {
                                sendJson(resume(token, session, seq))
                            } else {
                                sendJson(identify(token))
                            }
                        }

                        OP_DISPATCH -> {
                            when (message["t"]?.jsonPrimitive?.contentOrNull) {
                                "READY" -> {
                                    val data = message["d"]?.jsonObject
                                    established = true
                                    DiscordStatus.set("Connected, waiting for track")
                                    sessionId = data?.get("session_id")
                                        ?.jsonPrimitive?.contentOrNull
                                    resumeGatewayUrl = data?.get("resume_gateway_url")
                                        ?.jsonPrimitive?.contentOrNull
                                    startPresence()
                                }

                                "RESUMED" -> {
                                    established = true
                                    DiscordStatus.set("Connected (resumed)")
                                    startPresence()
                                }
                            }
                        }

                        OP_HEARTBEAT -> sendJson(heartbeat(sequence))

                        OP_HEARTBEAT_ACK -> heartbeatAcked.set(true)

                        OP_RECONNECT -> {
                            // Discord asks us to reconnect; the session is resumable
                            close(CloseReason(4000, "Reconnect requested"))
                        }

                        OP_INVALID_SESSION -> {
                            // Reconnect on a fresh socket; identify again unless
                            // Discord says the session is still resumable
                            val resumable = message["d"]?.jsonPrimitive?.booleanOrNull == true
                            if (!resumable) clearSession()
                            delay(Random.nextLong(1_000, 5_000))
                            established = resumable
                            close(CloseReason(4000, "Invalid session"))
                        }
                    }
                }

                val reason = closeReason.await()
                val code = reason?.code?.toInt()
                Log.d(TAG, "Gateway closed: $reason")
                DiscordStatus.set("Discord closed the connection: ${reason?.code} ${reason?.message ?: ""}")
                if (code == CLOSE_AUTHENTICATION_FAILED) throw AuthFailedException()
                // Only resume after a dropped connection or a reconnect request,
                // and only if this socket actually had a working session.
                // Anything else (e.g. 4003 after a failed resume) starts fresh.
                if (!established || code !in RESUMABLE_CLOSE_CODES) clearSession()
            } finally {
                heartbeatJob?.cancel()
                presenceJob?.cancel()
            }
        }
    }

    private fun heartbeat(sequence: Long?) = buildJsonObject {
        put("op", OP_HEARTBEAT)
        put("d", sequence)
    }

    // OAuth2 (Social SDK) identify, as used by Metrolist and Discord's SDK
    private fun identify(token: String) = buildJsonObject {
        put("op", OP_IDENTIFY)
        put("d", buildJsonObject {
            put("token", "Bearer $token")
            put("intents", 0)
            put("properties", buildJsonObject {
                put("os", "Android")
                put("browser", "Discord Android")
                put("device", applicationId)
            })
            put("compress", false)
        })
    }

    private fun resume(token: String, sessionId: String, sequence: Long) = buildJsonObject {
        put("op", OP_RESUME)
        put("d", buildJsonObject {
            put("token", "Bearer $token")
            put("session_id", sessionId)
            put("seq", sequence)
        })
    }

    private fun presenceUpdate(activity: JsonElement) = buildJsonObject {
        put("op", OP_PRESENCE_UPDATE)
        put("d", buildJsonObject {
            put("since", 0)
            put(
                "activities",
                if (activity is JsonObject) JsonArray(listOf(activity)) else JsonArray(emptyList())
            )
            put("status", "online")
            put("afk", false)
        })
    }

    private companion object {
        const val TAG = "DiscordGateway"
        const val GATEWAY_URL = "wss://gateway.discord.gg/?v=10&encoding=json"

        const val OP_DISPATCH = 0
        const val OP_HEARTBEAT = 1
        const val OP_IDENTIFY = 2
        const val OP_PRESENCE_UPDATE = 3
        const val OP_RESUME = 6
        const val OP_RECONNECT = 7
        const val OP_INVALID_SESSION = 9
        const val OP_HELLO = 10
        const val OP_HEARTBEAT_ACK = 11

        const val CLOSE_AUTHENTICATION_FAILED = 4004
        // null/1006: connection dropped; 1001: server going away; 4000: reconnect
        val RESUMABLE_CLOSE_CODES = setOf<Int?>(null, 1001, 1006, 4000)

        const val MIN_BACKOFF_MS = 5_000L
        const val MAX_BACKOFF_MS = 10 * 60_000L
        const val PRESENCE_MIN_INTERVAL_MS = 5_000L
    }
}
