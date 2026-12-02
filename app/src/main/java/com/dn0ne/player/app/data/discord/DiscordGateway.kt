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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

/**
 * Minimal Discord gateway client that keeps a session alive and publishes
 * presence updates (opcode 3) for the logged in user.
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

    /**
     * Latest activity to show. `JsonNull` clears the presence.
     * `null` means nothing has been requested yet.
     */
    private val activity = MutableStateFlow<JsonElement?>(null)

    val isConnected: Boolean
        get() = job?.isActive == true

    fun connect(token: String) {
        if (job?.isActive == true && currentToken == token) return
        disconnect()
        currentToken = token
        job = scope.launch { runLoop(token) }
    }

    fun disconnect() {
        job?.cancel()
        job = null
        currentToken = null
    }

    fun setActivity(activity: JsonObject?) {
        this.activity.value = activity ?: JsonNull
    }

    fun close() {
        disconnect()
        client.close()
    }

    private class AuthFailedException : Exception()

    private suspend fun runLoop(token: String) {
        var backoffMs = 5_000L
        while (scope.isActive) {
            try {
                runSession(token)
                backoffMs = 5_000L
            } catch (e: AuthFailedException) {
                Log.w(TAG, "Discord token was rejected")
                onAuthFailed()
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Gateway connection failed: ${e.message}")
            }
            delay(backoffMs)
            backoffMs = (backoffMs * 2).coerceAtMost(5 * 60_000L)
        }
    }

    private suspend fun runSession(token: String) {
        client.webSocket(GATEWAY_URL) {
            val sequence = AtomicReference<Long?>(null)
            val heartbeatAcked = AtomicBoolean(true)
            var heartbeatJob: Job? = null
            var presenceJob: Job? = null
            val sendMutex = Mutex()

            suspend fun sendJson(payload: JsonObject) = sendMutex.withLock {
                send(Frame.Text(payload.toString()))
            }

            try {
                for (frame in incoming) {
                    if (frame !is Frame.Text) continue
                    val message = json.parseToJsonElement(frame.readText()).jsonObject

                    message["s"]?.jsonPrimitive?.longOrNull?.let { sequence.set(it) }

                    when (message["op"]?.jsonPrimitive?.intOrNull) {
                        OP_HELLO -> {
                            val interval = message["d"]?.jsonObject
                                ?.get("heartbeat_interval")?.jsonPrimitive?.longOrNull
                                ?: 41_250L

                            heartbeatJob = launch {
                                delay((interval * Random.nextDouble()).toLong())
                                while (isActive) {
                                    if (!heartbeatAcked.getAndSet(false)) {
                                        // Zombie connection, force a reconnect
                                        this@webSocket.close(
                                            CloseReason(4000, "Heartbeat not acknowledged")
                                        )
                                        return@launch
                                    }
                                    sendJson(heartbeat(sequence.get()))
                                    delay(interval)
                                }
                            }

                            sendJson(identify(token))
                        }

                        OP_DISPATCH -> {
                            val type = message["t"]?.jsonPrimitive?.contentOrNull
                            if (type == "READY" && presenceJob == null) {
                                presenceJob = launch {
                                    activity.filterNotNull().collect {
                                        sendJson(presenceUpdate(it))
                                    }
                                }
                            }
                        }

                        OP_HEARTBEAT -> sendJson(heartbeat(sequence.get()))

                        OP_HEARTBEAT_ACK -> heartbeatAcked.set(true)

                        OP_RECONNECT -> {
                            close(CloseReason(CloseReason.Codes.NORMAL, "Reconnect requested"))
                        }

                        OP_INVALID_SESSION -> {
                            delay(Random.nextLong(1_000, 5_000))
                            close(CloseReason(CloseReason.Codes.NORMAL, "Invalid session"))
                        }
                    }
                }

                val reason = closeReason.await()
                if (reason?.code == CLOSE_AUTHENTICATION_FAILED.toShort()) {
                    throw AuthFailedException()
                }
                Log.d(TAG, "Gateway closed: $reason")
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

    private fun identify(token: String) = buildJsonObject {
        put("op", OP_IDENTIFY)
        put("d", buildJsonObject {
            put("token", token)
            put("compress", false)
            put("properties", buildJsonObject {
                put("os", "Android")
                put("browser", "Discord Android")
                put("device", "Lotus")
            })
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
        const val OP_RECONNECT = 7
        const val OP_INVALID_SESSION = 9
        const val OP_HELLO = 10
        const val OP_HEARTBEAT_ACK = 11

        const val CLOSE_AUTHENTICATION_FAILED = 4004
    }
}
