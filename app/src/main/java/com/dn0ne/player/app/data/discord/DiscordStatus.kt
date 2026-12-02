package com.dn0ne.player.app.data.discord

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.DateFormat
import java.util.Date

/** Human readable connection status, shown in the Discord settings page. */
object DiscordStatus {
    private val _text = MutableStateFlow("Not started")
    val text = _text.asStateFlow()

    fun set(text: String) {
        val time = DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date())
        _text.value = "$text ($time)"
    }
}
