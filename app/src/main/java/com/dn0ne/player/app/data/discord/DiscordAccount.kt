package com.dn0ne.player.app.data.discord

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

object DiscordAccount {
    sealed interface Result {
        data class Valid(val username: String) : Result
        data object Invalid : Result
        data class Error(val message: String) : Result
    }

    /** Asks Discord who the token belongs to, like Kizzy does after login. */
    suspend fun check(client: HttpClient, token: String): Result = try {
        val response = client.get("https://discord.com/api/v10/users/@me") {
            header(HttpHeaders.Authorization, token)
        }
        when (response.status) {
            HttpStatusCode.OK -> {
                val user = response.body<JsonObject>()
                val name = user["global_name"]?.jsonPrimitive?.contentOrNull
                    ?: user["username"]?.jsonPrimitive?.contentOrNull
                    ?: "?"
                Result.Valid(name)
            }
            HttpStatusCode.Unauthorized -> Result.Invalid
            else -> Result.Error("HTTP ${response.status.value}")
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.Error(e.message ?: e.javaClass.simpleName)
    }
}
