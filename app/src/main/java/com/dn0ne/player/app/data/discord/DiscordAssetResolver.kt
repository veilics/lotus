package com.dn0ne.player.app.data.discord

import android.util.Log
import android.util.LruCache
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Discord can't display local images, so cover art is looked up on Deezer by
 * artist/album and the resulting URL is proxied through Discord's media proxy.
 */
class DiscordAssetResolver(
    private val client: HttpClient
) {
    // key -> cover URL ("" = not found)
    private val coverCache = LruCache<String, String>(200)

    // external URL -> "mp:external/..." asset key
    private val assetCache = LruCache<String, String>(200)

    suspend fun findCoverUrl(artist: String?, album: String?, title: String?): String? {
        if (artist.isNullOrBlank() || (album.isNullOrBlank() && title.isNullOrBlank())) {
            return null
        }

        val key = if (!album.isNullOrBlank()) {
            "album|${artist.lowercase()}|${album.lowercase()}"
        } else {
            "track|${artist.lowercase()}|${title?.lowercase()}"
        }
        coverCache.get(key)?.let { return it.ifEmpty { null } }

        val url = try {
            val albumCover = if (!album.isNullOrBlank()) {
                searchDeezer(
                    endpoint = "album",
                    query = "artist:\"$artist\" album:\"$album\""
                )?.get("cover_big")?.jsonPrimitive?.contentOrNull
            } else null

            albumCover ?: if (!title.isNullOrBlank()) {
                searchDeezer(
                    endpoint = "track",
                    query = "artist:\"$artist\" track:\"$title\""
                )?.get("album")?.jsonObject?.get("cover_big")?.jsonPrimitive?.contentOrNull
            } else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Cover lookup failed: ${e.message}")
            return null // don't cache network failures
        }

        coverCache.put(key, url ?: "")
        return url
    }

    private suspend fun searchDeezer(endpoint: String, query: String): JsonObject? {
        val response = client.get("https://api.deezer.com/search/$endpoint") {
            parameter("q", query)
            parameter("limit", 1)
        }
        if (!response.status.isSuccess()) return null
        return response.body<JsonObject>()["data"]?.jsonArray?.firstOrNull()?.jsonObject
    }

    /**
     * Converts external image URLs into Discord asset keys (`mp:external/...`).
     * Returns only the URLs that were converted successfully.
     */
    suspend fun toDiscordAssets(
        applicationId: String,
        token: String,
        urls: List<String>
    ): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val missing = mutableListOf<String>()
        urls.distinct().forEach { url ->
            val cached = assetCache.get(url)
            if (cached != null) result[url] = cached else missing += url
        }
        if (missing.isEmpty() || applicationId.isBlank()) return result

        try {
            val response = client.post(
                "https://discord.com/api/v10/applications/$applicationId/external-assets"
            ) {
                header(HttpHeaders.Authorization, "Bearer $token")
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {
                    put("urls", JsonArray(missing.map { JsonPrimitive(it) }))
                })
            }
            if (!response.status.isSuccess()) {
                Log.w(TAG, "external-assets request failed: ${response.status}")
                return result
            }

            response.body<JsonArray>().forEach { element ->
                val obj = element.jsonObject
                val url = obj["url"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                val path = obj["external_asset_path"]?.jsonPrimitive?.contentOrNull
                    ?: return@forEach
                val asset = "mp:$path"
                assetCache.put(url, asset)
                result[url] = asset
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "external-assets request failed: ${e.message}")
        }

        return result
    }

    private companion object {
        const val TAG = "DiscordAssetResolver"
    }
}
