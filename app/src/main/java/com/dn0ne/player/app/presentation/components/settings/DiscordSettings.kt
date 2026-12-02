package com.dn0ne.player.app.presentation.components.settings

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dn0ne.player.R
import com.dn0ne.player.app.presentation.components.NoteCard
import com.dn0ne.player.app.presentation.components.snackbar.SnackbarController
import com.dn0ne.player.app.presentation.components.snackbar.SnackbarEvent
import com.dn0ne.player.app.presentation.components.topbar.ColumnWithCollapsibleTopBar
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

        var showLoginDialog by remember { mutableStateOf(false) }

        SettingSwitch(
            title = context.resources.getString(R.string.discord_rich_presence),
            supportingText = context.resources.getString(R.string.discord_rich_presence_explain),
            icon = Icons.Rounded.Podcasts,
            isChecked = isEnabled && isLoggedIn,
            onCheckedChange = {
                if (it && !isLoggedIn) {
                    showLoginDialog = true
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
                    text = context.resources.getString(
                        if (isLoggedIn) R.string.discord_logged_in else R.string.discord_not_logged_in
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            FilledTonalButton(
                onClick = {
                    if (isLoggedIn) {
                        settings.updateDiscordRpcEnabled(false)
                        settings.updateDiscordToken(null)
                        clearDiscordWebSession()
                    } else {
                        showLoginDialog = true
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

        if (showLoginDialog) {
            DiscordLoginDialog(
                onTokenReceived = { newToken ->
                    showLoginDialog = false
                    settings.updateDiscordToken(newToken)
                    settings.updateDiscordRpcEnabled(true)
                    coroutineScope.launch {
                        SnackbarController.sendEvent(
                            SnackbarEvent(message = R.string.discord_login_success)
                        )
                    }
                },
                onDismissRequest = {
                    showLoginDialog = false
                }
            )
        }
    }
}

private fun clearDiscordWebSession() {
    WebStorage.getInstance().deleteAllData()
    CookieManager.getInstance().removeAllCookies(null)
    CookieManager.getInstance().flush()
}

/**
 * Discord removes `window.localStorage` once the app loads, so a fresh one is
 * borrowed from a temporary iframe to read the token after login.
 */
private const val READ_TOKEN_JS = """
(function() {
    if (window.__lotusTokenPoll) return;
    function read() {
        var token = null;
        try {
            var frame = document.createElement('iframe');
            frame.style.display = 'none';
            document.body.appendChild(frame);
            token = frame.contentWindow.localStorage.getItem('token');
            frame.remove();
        } catch (e) {}
        if (!token) {
            try { token = window.localStorage.getItem('token'); } catch (e) {}
        }
        if (token) {
            try { token = JSON.parse(token); } catch (e) {}
            LotusDiscord.onToken(token);
            return true;
        }
        return false;
    }
    if (read()) return;
    var attempts = 0;
    window.__lotusTokenPoll = setInterval(function() {
        if (read() || ++attempts > 30) {
            clearInterval(window.__lotusTokenPoll);
            window.__lotusTokenPoll = null;
        }
    }, 500);
})();
"""

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun DiscordLoginDialog(
    onTokenReceived: (String) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val context = LocalContext.current

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    IconButton(
                        onClick = onDismissRequest,
                        modifier = Modifier.align(Alignment.CenterStart)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = context.resources.getString(R.string.back)
                        )
                    }

                    Text(
                        text = context.resources.getString(R.string.discord_login_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                AndroidView(
                    factory = { viewContext ->
                        // Start from a clean session so the user always sees the login page
                        clearDiscordWebSession()

                        WebView(viewContext).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true

                            val mainHandler = Handler(Looper.getMainLooper())
                            var delivered = false
                            addJavascriptInterface(
                                object {
                                    @JavascriptInterface
                                    fun onToken(token: String?) {
                                        if (token.isNullOrBlank()) return
                                        mainHandler.post {
                                            if (delivered) return@post
                                            delivered = true
                                            stopLoading()
                                            clearDiscordWebSession()
                                            onTokenReceived(token)
                                        }
                                    }
                                },
                                "LotusDiscord"
                            )

                            webViewClient = object : WebViewClient() {
                                private fun tryReadToken(view: WebView, url: String?) {
                                    if (url == null || delivered) return
                                    if (!url.startsWith("https://discord.com/")) return
                                    if (url.contains("/login") || url.contains("/register")) return
                                    view.evaluateJavascript(READ_TOKEN_JS, null)
                                }

                                override fun onPageFinished(view: WebView, url: String?) {
                                    tryReadToken(view, url)
                                }

                                // Discord is a single page app, so navigation after
                                // login happens without a full page load
                                override fun doUpdateVisitedHistory(
                                    view: WebView,
                                    url: String?,
                                    isReload: Boolean
                                ) {
                                    tryReadToken(view, url)
                                }
                            }

                            loadUrl("https://discord.com/login")
                        }
                    },
                    onRelease = { webView ->
                        webView.removeJavascriptInterface("LotusDiscord")
                        webView.destroy()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }
        }
    }
}
