package com.dn0ne.player.app.presentation.discord

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback

/**
 * Shows Discord's own login page and returns the account token once the user
 * is signed in. Discord removes `window.localStorage` after its app loads,
 * so the token is read from a temporary iframe's localStorage instead.
 */
class DiscordLoginActivity : ComponentActivity() {

    private lateinit var webView: WebView
    private var delivered = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Start from a clean session so the login page is always shown.
        // Safe here because no Discord page is running yet.
        clearDiscordWebSession()

        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = false
        }

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            // Discord may refuse or hang on the embedded WebView user agent,
            // so present it as regular mobile Chrome
            settings.userAgentString = settings.userAgentString
                .replace("; wv", "")
                .replace(Regex("Version/\\d+\\.\\d+ "), "")

            addJavascriptInterface(TokenBridge(), "LotusDiscord")

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    progress.progress = newProgress
                    progress.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
                }
            }

            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    tryReadToken(view, url)
                }

                // Discord is a single page app, so navigation after login
                // happens without a full page load
                override fun doUpdateVisitedHistory(
                    view: WebView,
                    url: String?,
                    isReload: Boolean
                ) {
                    tryReadToken(view, url)
                }
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(
                progress,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
            addView(
                webView,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            )
        }
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })

        webView.loadUrl(LOGIN_URL)
    }

    private fun tryReadToken(view: WebView, url: String?) {
        if (url == null || delivered) return
        if (!url.startsWith("https://discord.com/")) return
        if (url.contains("/login") || url.contains("/register")) return
        view.evaluateJavascript(READ_TOKEN_JS, null)
    }

    private inner class TokenBridge {
        @JavascriptInterface
        fun onToken(token: String?) {
            if (token.isNullOrBlank()) return
            runOnUiThread {
                if (delivered) return@runOnUiThread
                delivered = true
                // Don't touch the page's storage here: Discord's web app treats
                // a disappearing token as a logout and revokes it server-side.
                webView.stopLoading()
                setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_TOKEN, token))
                finish()
            }
        }
    }

    override fun onDestroy() {
        webView.removeJavascriptInterface("LotusDiscord")
        webView.stopLoading()
        webView.loadUrl("about:blank")
        webView.destroy()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TOKEN = "discord-token"
        private const val LOGIN_URL = "https://discord.com/login"

        fun clearDiscordWebSession() {
            WebStorage.getInstance().deleteAllData()
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }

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
    }
}
