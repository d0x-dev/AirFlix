package dev.airflix.nativeapp.ui.screens

import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.background
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.collectAsState
import dev.airflix.nativeapp.ProviderHttp
import dev.airflix.nativeapp.ProviderRuntime

@Composable
internal fun ProviderChallengeDialog(runtime: ProviderRuntime) {
    val context = LocalContext.current
    val request by runtime.activeChallenge.collectAsState()
    val challenge = request ?: return
    var pageLoaded by remember(challenge.url) { mutableStateOf(false) }
    var currentUrl by remember(challenge.url) { mutableStateOf(challenge.url) }
    var document by remember(challenge.url) { mutableStateOf("") }
    var cookies by remember(challenge.url) { mutableStateOf("") }
    var failure by remember(challenge.url) { mutableStateOf("") }
    var webView by remember(challenge.url) { mutableStateOf<WebView?>(null) }
    val cookieManager = remember { CookieManager.getInstance() }
    Dialog(
        onDismissRequest = runtime::cancelChallenge,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().background(MaterialTheme.colorScheme.background).padding(horizontal = 14.dp, vertical = 8.dp)) {
            Text(challenge.title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
            Text(
                challenge.description,
                Modifier.padding(top = 5.dp, bottom = 10.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                factory = { viewContext ->
                    WebView(viewContext).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        settings.userAgentString = challenge.userAgent
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val address = request.url.toString()
                                val uri = Uri.parse(address)
                                if (uri.scheme !in setOf("https", "http") || uri.userInfo != null) return true
                                return runCatching { !ProviderHttp.isPublicDestination(address) }.getOrDefault(true)
                            }

                            override fun onPageFinished(view: WebView, url: String) {
                                val uri = Uri.parse(url)
                                if (uri.scheme !in setOf("https", "http") || uri.userInfo != null) {
                                    failure = "The verification page navigated to an unsupported URL."
                                    return
                                }
                                currentUrl = url
                                pageLoaded = true
                                cookies = cookieManager.getCookie(url).orEmpty()
                                view.evaluateJavascript("document.documentElement ? document.documentElement.outerHTML : ''") { raw ->
                                    document = runCatching {
                                        (org.json.JSONTokener(raw).nextValue() as? String).orEmpty()
                                    }.getOrDefault("").take(2_000_000)
                                }
                            }

                            override fun onReceivedError(
                                view: WebView,
                                request: WebResourceRequest,
                                error: android.webkit.WebResourceError,
                            ) {
                                if (request.isForMainFrame) {
                                    failure = "Could not load the verification page. Check your connection and retry."
                                }
                            }
                        }
                        webView = this
                        loadUrl(challenge.url)
                    }
                },
                update = {},
                onRelease = { it.stopLoading(); it.destroy() },
            )
            if (failure.isNotBlank()) Text(failure, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.error)
            if (challenge.waitForCookie != null && cookies.split(';').none {
                    it.substringBefore('=').trim() == challenge.waitForCookie && it.substringAfter('=', "").isNotBlank()
                }) {
                Text("Complete the check on the page to continue.", Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = runtime::cancelChallenge) { Text("Cancel") }
                TextButton(onClick = {
                    pageLoaded = false
                    failure = ""
                    webView?.reload()
                }) { Text("Reload") }
                Button(
                    enabled = pageLoaded && document.isNotBlank() &&
                        (challenge.waitForCookie == null || cookies.split(';').any {
                            it.substringBefore('=').trim() == challenge.waitForCookie && it.substringAfter('=', "").isNotBlank()
                        }),
                    onClick = {
                        runtime.completeChallenge(
                            mapOf(
                                "data" to document,
                                "cookies" to cookies,
                                "cookie" to cookies,
                                "cookieMap" to cookies.split(';').mapNotNull { part ->
                                    val name = part.substringBefore('=').trim()
                                    val value = part.substringAfter('=', "").trim()
                                    name.takeIf { it.isNotBlank() }?.let { it to value }
                                }.toMap(),
                                "userAgent" to challenge.userAgent,
                                "url" to currentUrl,
                            ),
                        )
                    },
                    modifier = Modifier.padding(start = 8.dp),
                ) { Text("Continue") }
            }
            if (!pageLoaded && failure.isBlank()) Box(Modifier.fillMaxWidth().height(18.dp), Alignment.Center) {
                CircularProgressIndicator(Modifier.height(18.dp))
            }
        }
    }
}
