package com.dn0ne.player.app.presentation.discord

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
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
    private lateinit var loggingIn: ProgressBar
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
            // Some vendors (e.g. Motorola) build WebView user agents that
            // Discord can't parse, leaving the login page blank. Use a clean
            // mobile Chrome user agent with the device's real Chrome version.
            settings.userAgentString = chromeUserAgent(settings.userAgentString)

            // Timers are paused process-wide when a previous login completed
            resumeTimers()
            addJavascriptInterface(TokenBridge(), "LotusDiscord")

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    progress.progress = newProgress
                    progress.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest
                ): Boolean {
                    if (isLoggedInUrl(request.url.toString())) {
                        onLoggedIn(view)
                        return true
                    }
                    return false
                }

                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                    if (url?.startsWith("https://discord.com/") == true) {
                        view.evaluateJavascript(CAPTURE_LOGIN_JS, null)
                    }
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    if (url?.startsWith("https://discord.com/") == true) {
                        view.evaluateJavascript(CAPTURE_LOGIN_JS, null)
                    }
                    if (isLoggedInUrl(url)) onLoggedIn(view)
                }

                // Discord is a single page app, so the redirect after login
                // usually happens without a full page load
                override fun doUpdateVisitedHistory(
                    view: WebView,
                    url: String?,
                    isReload: Boolean
                ) {
                    if (isLoggedInUrl(url)) onLoggedIn(view)
                }
            }
        }
        loggingIn = ProgressBar(this).apply { visibility = View.GONE }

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
            addView(
                loggingIn,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 0, 1f).apply {
                    gravity = Gravity.CENTER
                }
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

    private fun isLoggedInUrl(url: String?): Boolean {
        if (url == null || !url.startsWith("https://discord.com/")) return false
        val path = url.removePrefix("https://discord.com").substringBefore('?')
        return path == "/app" || path.startsWith("/app/") || path.startsWith("/channels/")
    }

    /**
     * Fallback if the login response wasn't captured: as soon as Discord
     * redirects into the app, stop loading it
     * and hide it, so Discord's web client never starts its own session, then
     * read the token. The page's storage is left untouched.
     */
    private fun onLoggedIn(view: WebView) {
        if (delivered) return
        view.stopLoading()
        view.visibility = View.GONE
        loggingIn.visibility = View.VISIBLE
        view.evaluateJavascript(READ_TOKEN_JS, null)
    }

    private inner class TokenBridge {
        @JavascriptInterface
        fun onToken(token: String?) {
            if (token.isNullOrBlank()) return
            runOnUiThread {
                if (delivered) return@runOnUiThread
                delivered = true
                // Freeze and unload Discord's web app right away so it never
                // connects with this login itself. Its storage is left alone:
                // the web app treats a disappearing token as a logout.
                webView.pauseTimers()
                webView.stopLoading()
                webView.visibility = View.GONE
                webView.loadUrl("about:blank")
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

        private fun chromeUserAgent(defaultUserAgent: String): String {
            val chromeVersion = Regex("Chrome/([\\d.]+)").find(defaultUserAgent)
                ?.groupValues?.get(1)
                ?.substringBefore('.')
                ?.let { "$it.0.0.0" }
                ?: "131.0.0.0"
            return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/$chromeVersion Mobile Safari/537.36"
        }

        fun clearDiscordWebSession() {
            WebStorage.getInstance().deleteAllData()
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }

        /**
         * Captures the token from Discord's login API response (password or
         * 2FA step) and withholds that response from Discord's web app, so
         * the web app never logs in or opens its own connection with it.
         */
        private const val CAPTURE_LOGIN_JS = """
(function() {
    if (window.__lotusHooked) return;
    window.__lotusHooked = true;
    var AUTH = /\/api\/v\d+\/auth\/(login|mfa\/[a-z]+)/;

    function grab(text) {
        try {
            var data = JSON.parse(text);
            if (data && typeof data.token === 'string' && data.token.length > 20) {
                LotusDiscord.onToken(data.token);
                try { window.stop(); } catch (e) {}
                return true;
            }
        } catch (e) {}
        return false;
    }

    var originalFetch = window.fetch;
    if (originalFetch) {
        window.fetch = function(input, init) {
            var url = typeof input === 'string' ? input : (input && input.url) || '';
            var result = originalFetch.apply(this, arguments);
            if (!AUTH.test(url)) return result;
            return result.then(function(response) {
                return response.clone().text().then(function(text) {
                    // Never resolve for Discord's app once the token is ours
                    if (grab(text)) return new Promise(function() {});
                    return response;
                });
            });
        };
    }

    var originalOpen = XMLHttpRequest.prototype.open;
    XMLHttpRequest.prototype.open = function(method, url) {
        var xhr = this;
        if (AUTH.test(String(url || ''))) {
            var captured = false;
            var check = function() {
                if (!captured && xhr.readyState === 4 && grab(xhr.responseText)) captured = true;
                return captured;
            };
            var nativeAdd = xhr.addEventListener;
            ['onreadystatechange', 'onload', 'onloadend'].forEach(function(prop) {
                var handler = xhr[prop];
                xhr[prop] = null;
                Object.defineProperty(xhr, prop, {
                    configurable: true,
                    get: function() { return handler; },
                    set: function(fn) { handler = fn; }
                });
                nativeAdd.call(xhr, prop.slice(2), function(event) {
                    if (check()) return;
                    if (handler) handler.call(xhr, event);
                });
            });
            xhr.addEventListener = function(type, fn, options) {
                if (type === 'readystatechange' || type === 'load' || type === 'loadend') {
                    return nativeAdd.call(xhr, type, function(event) {
                        if (check()) return;
                        if (typeof fn === 'function') fn.call(xhr, event);
                        else if (fn && fn.handleEvent) fn.handleEvent(event);
                    }, options);
                }
                return nativeAdd.apply(xhr, arguments);
            };
        }
        return originalOpen.apply(this, arguments);
    };
})();
"""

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
