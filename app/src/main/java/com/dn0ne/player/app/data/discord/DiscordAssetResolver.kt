package com.dn0ne.player.app.data.discord

import android.util.Log
import android.util.LruCache
import java.security.MessageDigest
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Discord can't display local images, so cover art is looked up online
 * (Deezer, then iTunes) or, if the user allows it, the track's own cover is
 * uploaded to a temporary host. The URL is then proxied through Discord.
 */
class DiscordAssetResolver(
    private val client: HttpClient
) {
    // key -> cover URL ("" = not found)
    private val coverCache = LruCache<String, String>(200)

    // artwork hash -> (uploaded URL, upload time)
    private val uploadCache = LruCache<String, Pair<String, Long>>(100)

    // external URL -> "mp:external/..." asset key
    private val assetCache = LruCache<String, String>(200)

    suspend fun findCoverUrl(artist: String?, album: String?, title: String?): String? {
        if (artist.isNullOrBlank() || (album.isNullOrBlank() && title.isNullOrBlank())) {
            return null
        }

        val key = "${artist.lowercase()}|${album?.lowercase()}|${title?.lowercase()}"
        coverCache.get(key)?.let { return it.ifEmpty { null } }

        var networkFailed = false
        suspend fun attempt(lookup: suspend () -> String?): String? = try {
            lookup()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Cover lookup failed: ${e.message}")
            networkFailed = true
            null
        }

        // Most specific first, then looser searches and a second catalog
        val url = (if (!album.isNullOrBlank()) attempt { deezerAlbum(artist, album) } else null)
            ?: (if (!title.isNullOrBlank()) attempt { deezerTrack(artist, title) } else null)
            ?: attempt { deezerLoose(artist, title ?: album!!) }
            ?: attempt { itunes(artist, title ?: album!!) }

        // Don't remember a miss caused by a network error
        if (url != null || !networkFailed) coverCache.put(key, url ?: "")
        return url
    }

    private suspend fun deezerAlbum(artist: String, album: String): String? =
        getJson("https://api.deezer.com/search/album", "artist:\"$artist\" album:\"$album\"")
            ?.get("data")?.jsonArray
            ?.firstOrNull { artistMatches(it.jsonObject["artist"]?.jsonObject?.get("name"), artist) }
            ?.jsonObject?.get("cover_big")?.jsonPrimitive?.contentOrNull

    private suspend fun deezerTrack(artist: String, title: String): String? =
        getJson("https://api.deezer.com/search/track", "artist:\"$artist\" track:\"$title\"")
            ?.get("data")?.jsonArray
            ?.firstOrNull { artistMatches(it.jsonObject["artist"]?.jsonObject?.get("name"), artist) }
            ?.jsonObject?.get("album")?.jsonObject?.get("cover_big")?.jsonPrimitive?.contentOrNull

    private suspend fun deezerLoose(artist: String, title: String): String? =
        getJson("https://api.deezer.com/search/track", "$artist $title")
            ?.get("data")?.jsonArray
            ?.firstOrNull { artistMatches(it.jsonObject["artist"]?.jsonObject?.get("name"), artist) }
            ?.jsonObject?.get("album")?.jsonObject?.get("cover_big")?.jsonPrimitive?.contentOrNull

    private suspend fun itunes(artist: String, title: String): String? {
        val response = client.get("https://itunes.apple.com/search") {
            parameter("term", "$artist $title")
            parameter("media", "music")
            parameter("entity", "song")
            parameter("limit", 10)
        }
        if (!response.status.isSuccess()) return null
        return Json.parseToJsonElement(response.bodyAsText()).jsonObject["results"]?.jsonArray
            ?.firstOrNull { artistMatches(it.jsonObject["artistName"], artist) }
            ?.jsonObject?.get("artworkUrl100")?.jsonPrimitive?.contentOrNull
            ?.replace("100x100bb", "600x600bb")
    }

    private suspend fun getJson(url: String, query: String): JsonObject? {
        val response = client.get(url) {
            parameter("q", query)
            parameter("limit", 10)
        }
        if (!response.status.isSuccess()) return null
        return Json.parseToJsonElement(response.bodyAsText()).jsonObject
    }

    private fun artistMatches(element: kotlinx.serialization.json.JsonElement?, artist: String): Boolean {
        val found = (element as? JsonPrimitive)?.contentOrNull ?: return false
        val a = normalize(found)
        val b = normalize(artist)
        return a.isNotEmpty() && b.isNotEmpty() && (a == b || a.contains(b) || b.contains(a))
    }

    private fun normalize(text: String): String =
        text.lowercase().filter { it.isLetterOrDigit() }

    /**
     * Uploads the track's own cover to litterbox.catbox.moe (files expire
     * after 72 hours) and returns its public URL. Only used when the user
     * enables it in settings.
     */
    suspend fun uploadArtwork(jpeg: ByteArray): String? {
        val hash = MessageDigest.getInstance("SHA-1").digest(jpeg)
            .joinToString("") { "%02x".format(it) }
        uploadCache.get(hash)?.let { (url, uploadedAt) ->
            if (System.currentTimeMillis() - uploadedAt < UPLOAD_REUSE_MS) return url
        }

        return try {
            val response = client.submitFormWithBinaryData(
                url = "https://litterbox.catbox.moe/resources/internals/api.php",
                formData = formData {
                    append("reqtype", "fileupload")
                    append("time", "72h")
                    append("fileToUpload", jpeg, Headers.build {
                        append(HttpHeaders.ContentType, "image/jpeg")
                        append(HttpHeaders.ContentDisposition, "filename=\"cover.jpg\"")
                    })
                }
            )
            val url = response.bodyAsText().trim()
            if (response.status.isSuccess() && url.startsWith("https://")) {
                uploadCache.put(hash, url to System.currentTimeMillis())
                url
            } else {
                Log.w(TAG, "Artwork upload failed: ${response.status} $url")
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Artwork upload failed: ${e.message}")
            null
        }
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
        // Re-upload before litterbox's 72 h expiry
        const val UPLOAD_REUSE_MS = 48 * 60 * 60_000L
    }
}
