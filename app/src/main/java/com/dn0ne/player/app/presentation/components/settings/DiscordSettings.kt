package com.dn0ne.player.app.presentation.components.settings

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.dn0ne.player.R
import com.dn0ne.player.app.data.discord.DiscordAccount
import com.dn0ne.player.app.data.discord.DiscordStatus
import io.ktor.client.HttpClient
import org.koin.compose.koinInject
import com.dn0ne.player.app.presentation.components.NoteCard
import com.dn0ne.player.app.presentation.components.snackbar.SnackbarController
import com.dn0ne.player.app.presentation.components.snackbar.SnackbarEvent
import com.dn0ne.player.app.presentation.components.topbar.ColumnWithCollapsibleTopBar
import com.dn0ne.player.app.presentation.discord.DiscordLoginActivity
import com.dn0ne.player.core.data.Settings
import kotlinx.coroutines.launch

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
        val isEnabled by settings.discordRpcEnabled.collectAsState()
        val token by settings.discordToken.collectAsState()
        val isLoggedIn = !token.isNullOrBlank()
        val loginRejected by settings.discordLoginRejected.collectAsState()

        val httpClient = koinInject<HttpClient>()
        val username by settings.discordUsername.collectAsState()
        val loginLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            val newToken = result.data?.getStringExtra(DiscordLoginActivity.EXTRA_TOKEN)
            if (result.resultCode == Activity.RESULT_OK && !newToken.isNullOrBlank()) {
                coroutineScope.launch {
                    DiscordStatus.set("Got login, checking it with Discord…")
                    when (val check = DiscordAccount.check(httpClient, newToken)) {
                        is DiscordAccount.Result.Invalid -> {
                            DiscordStatus.set("Discord says the new login is invalid")
                            return@launch
                        }
                        is DiscordAccount.Result.Valid -> {
                            DiscordStatus.set("Login OK: ${check.username}")
                            settings.updateDiscordUsername(check.username)
                        }
                        is DiscordAccount.Result.Error -> {
                            DiscordStatus.set("Couldn't check login (${check.message}), saving anyway")
                        }
                    }
                    settings.updateDiscordToken(newToken)
                    settings.updateDiscordRpcEnabled(true)
                    SnackbarController.sendEvent(
                        SnackbarEvent(message = R.string.discord_login_success)
                    )
                }
            }
        }
        val openLogin = {
            loginLauncher.launch(Intent(context, DiscordLoginActivity::class.java))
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
                onClick = {
                    if (isLoggedIn) {
                        settings.updateDiscordRpcEnabled(false)
                        settings.updateDiscordToken(null)
                        settings.updateDiscordUsername(null)
                        DiscordLoginActivity.clearDiscordWebSession()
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

        val applicationId by settings.discordApplicationId.collectAsState()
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
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )

        NoteCard(
            label = context.resources.getString(R.string.discord_note),
            leadingIcon = Icons.Rounded.Info,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = context.resources.getString(R.string.discord_note_text),
                style = MaterialTheme.typography.bodyMedium
            )
        }

    }
}
