package com.dn0ne.player.app.presentation.components.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.dn0ne.player.R
import com.dn0ne.player.app.data.discord.DiscordOAuth
import com.dn0ne.player.app.data.discord.DiscordStatus
import com.dn0ne.player.app.presentation.components.NoteCard
import com.dn0ne.player.app.presentation.components.topbar.ColumnWithCollapsibleTopBar
import com.dn0ne.player.core.data.Settings
import io.ktor.client.HttpClient
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.koin.compose.koinInject

private val SNOWFLAKE = Regex("\\d{17,20}")

@Composable
fun DiscordSettings(
    settings: Settings,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var collapseFraction by remember {
        mutableFloatStateOf(0f)
    }

    ColumnWithCollapsibleTopBar(
        topBarContent = {
            IconButton(
                onClick = onBackClick,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowBackIosNew,
                    contentDescription = context.resources.getString(R.string.back)
                )
            }

            Text(
                text = context.resources.getString(R.string.discord),
                fontSize = lerp(
                    MaterialTheme.typography.titleLarge.fontSize,
                    MaterialTheme.typography.displaySmall.fontSize,
                    collapseFraction
                ),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 16.dp)
            )
        },
        collapseFraction = {
            collapseFraction = it
        },
        contentPadding = PaddingValues(horizontal = 28.dp),
        contentHorizontalAlignment = Alignment.CenterHorizontally,
        contentVerticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding()
    ) {
        val coroutineScope = rememberCoroutineScope()
        val httpClient = koinInject<HttpClient>()
        val isEnabled by settings.discordRpcEnabled.collectAsState()
        val credentials by settings.discordCredentials.collectAsState()
        val isLoggedIn = credentials != null
        val loginRejected by settings.discordLoginRejected.collectAsState()
        val username by settings.discordUsername.collectAsState()
        val applicationId by settings.discordApplicationId.collectAsState()
        val hasValidApplicationId = applicationId.matches(SNOWFLAKE)

        val openLogin: () -> Unit = {
            if (!hasValidApplicationId) {
                DiscordStatus.set("Enter your Discord application ID first")
            } else {
                val pending = DiscordOAuth.newPendingLogin(applicationId)
                settings.discordPendingLogin = Json.encodeToString(pending)
                try {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, DiscordOAuth.authorizeUri(pending))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    DiscordStatus.set("Opened Discord sign-in")
                } catch (e: ActivityNotFoundException) {
                    DiscordStatus.set("No browser found to open Discord sign-in")
                }
            }
        }

        SettingSwitch(
            title = context.resources.getString(R.string.discord_rich_presence),
            supportingText = context.resources.getString(R.string.discord_rich_presence_explain),
            icon = Icons.Rounded.Podcasts,
            isChecked = isEnabled && isLoggedIn,
            onCheckedChange = {
                if (it && !isLoggedIn) {
                    openLogin()
                } else {
                    settings.updateDiscordRpcEnabled(it)
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = applicationId,
            onValueChange = { value ->
                settings.updateDiscordApplicationId(value.filter { it.isDigit() })
            },
            label = {
                Text(text = context.resources.getString(R.string.discord_application_id))
            },
            supportingText = {
                Text(text = context.resources.getString(R.string.discord_application_id_explain))
            },
            singleLine = true,
            enabled = !isLoggedIn,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.AccountCircle,
                tint = MaterialTheme.colorScheme.onSurface,
                contentDescription = null
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp)
            ) {
                Text(
                    text = context.resources.getString(R.string.discord_account),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = when {
                        isLoggedIn && loginRejected ->
                            context.resources.getString(R.string.discord_login_rejected)
                        isLoggedIn && username != null ->
                            context.resources.getString(R.string.discord_logged_in_as, username)
                        isLoggedIn -> context.resources.getString(R.string.discord_logged_in)
                        else -> context.resources.getString(R.string.discord_not_logged_in)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            FilledTonalButton(
                enabled = isLoggedIn || hasValidApplicationId,
                onClick = {
                    val current = credentials
                    if (current != null) {
                        settings.updateDiscordRpcEnabled(false)
                        settings.updateDiscordCredentials(null)
                        settings.updateDiscordUsername(null)
                        DiscordStatus.set("Signed out")
                        coroutineScope.launch {
                            DiscordOAuth.revoke(httpClient, current)
                        }
                    } else {
                        openLogin()
                    }
                }
            ) {
                Text(
                    text = context.resources.getString(
                        if (isLoggedIn) R.string.discord_log_out else R.string.discord_log_in
                    )
                )
            }
        }

        val statusLines by DiscordStatus.lines.collectAsState()
        Text(
            text = "Status:\n" + statusLines.joinToString("\n"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth()
        )

        NoteCard(
            label = context.resources.getString(R.string.discord_setup_title),
            leadingIcon = Icons.Rounded.Info,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = context.resources.getString(R.string.discord_setup_steps),
                style = MaterialTheme.typography.bodyMedium
            )
            SelectionContainer {
                Text(
                    text = DiscordOAuth.REDIRECT_URI,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
            Text(
                text = context.resources.getString(R.string.discord_note_text),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}
