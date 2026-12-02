package com.dn0ne.player.app.data.discord

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.DateFormat
import java.util.Date

/** Recent connection events (newest first), shown in the Discord settings page. */
object DiscordStatus {
    private const val MAX_LINES = 8

    private val _lines = MutableStateFlow(listOf("Not started"))
    val lines = _lines.asStateFlow()

    fun set(text: String) {
        val time = DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date())
        val line = "$time  $text"
        _lines.update { current ->
            // Don't repeat the same event back to back
            if (current.firstOrNull()?.substringAfter("  ") == text) {
                listOf(line) + current.drop(1)
            } else {
                (listOf(line) + current).take(MAX_LINES)
            }
        }
    }
}
