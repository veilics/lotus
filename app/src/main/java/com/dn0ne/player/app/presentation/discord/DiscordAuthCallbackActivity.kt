package com.dn0ne.player.app.presentation.discord

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.dn0ne.player.MainActivity
import com.dn0ne.player.app.data.discord.DiscordAccount
import com.dn0ne.player.app.data.discord.DiscordOAuth
import com.dn0ne.player.app.data.discord.DiscordStatus
import com.dn0ne.player.core.data.Settings
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.koin.android.ext.android.get

/**
 * Receives Discord's OAuth2 redirect (lotus-auth://discord/callback),
 * exchanges the code for a token and returns to the app.
 */
class DiscordAuthCallbackActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(
            FrameLayout(this).apply {
                addView(
                    ProgressBar(this@DiscordAuthCallbackActivity),
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER
                    )
                )
            }
        )

        if (savedInstanceState == null) {
            handle(intent)
        }
    }

    private fun handle(intent: Intent?) {
        val settings = get<Settings>()
        val data = intent?.data
        val pending = settings.discordPendingLogin?.let {
            runCatching { Json.decodeFromString<DiscordOAuth.PendingLogin>(it) }.getOrNull()
        }

        if (data == null || pending == null) {
            DiscordStatus.set("Sign-in callback without a pending login, ignored")
            return finishToApp()
        }
        if (data.getQueryParameter("state") != pending.state) {
            DiscordStatus.set("Sign-in failed: state mismatch")
            return finishToApp()
        }
        settings.discordPendingLogin = null

        data.getQueryParameter("error")?.let { error ->
            val description = data.getQueryParameter("error_description") ?: ""
            DiscordStatus.set(
                if (error == "invalid_scope") {
                    "Sign-in failed: invalid_scope. Enable Social SDK for your Discord application"
                } else {
                    "Sign-in failed: $error $description".trim()
                }
            )
            return finishToApp()
        }

        val code = data.getQueryParameter("code")
        if (code.isNullOrBlank()) {
            DiscordStatus.set("Sign-in failed: Discord didn't return a code")
            return finishToApp()
        }

        val client = get<HttpClient>()
        lifecycleScope.launch {
            try {
                DiscordStatus.set("Signed in, getting token…")
                val credentials = DiscordOAuth.exchangeCode(client, pending, code)
                settings.updateDiscordCredentials(credentials)

                when (val user = DiscordAccount.check(client, credentials.accessToken)) {
                    is DiscordAccount.Result.Valid -> {
                        settings.updateDiscordUsername(user.username)
                        DiscordStatus.set("Signed in as ${user.username}")
                    }
                    else -> DiscordStatus.set("Signed in (couldn't read username: $user)")
                }
                settings.updateDiscordRpcEnabled(true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DiscordStatus.set("Sign-in failed: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                finishToApp()
            }
        }
    }

    private fun finishToApp() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }
}
