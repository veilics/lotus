package com.dn0ne.player.core.data

import kotlinx.serialization.Serializable

/** OAuth2 credentials issued by Discord's official sign-in. */
@Serializable
data class DiscordCredentials(
    val accessToken: String,
    val refreshToken: String?,
    val expiresAtMs: Long,
    val applicationId: String,
) {
    fun expiresWithin(millis: Long): Boolean =
        expiresAtMs - System.currentTimeMillis() < millis
}
