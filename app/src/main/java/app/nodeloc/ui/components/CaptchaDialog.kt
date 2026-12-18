package app.nodeloc.ui.components

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.nodeloc.data.DiscourseApi
import app.nodeloc.data.v1.CaptchaConfig

/** The provider widget receives only its public site key. Passwords, the
 * resulting login session and the OAuth verifier stay out of the WebView. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CaptchaDialog(config: CaptchaConfig, onDismiss: () -> Unit, onToken: (String) -> Unit) {
    val (provider, script) = when (config.provider) {
        "turnstile" -> "turnstile" to "https://challenges.cloudflare.com/turnstile/v0/api.js"
        "recaptcha" -> "grecaptcha" to "https://www.google.com/recaptcha/api.js"
        else -> "hcaptcha" to "https://js.hcaptcha.com/1/api.js"
    }
    var failed by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf(true) }
    DisposableEffect(Unit) { onDispose { active = false } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = MaterialTheme.shapes.large, modifier = Modifier.padding(12.dp)) {
            Column(Modifier.padding(vertical = 12.dp)) {
                Text(if (failed) "验证加载失败，请重试或用浏览器登录" else "完成安全验证",
                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp))
                AndroidView(modifier = Modifier.fillMaxWidth().height(480.dp).weight(1f, fill = false),
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                                    request.isForMainFrame
                            }
                            addJavascriptInterface(object {
                                @JavascriptInterface fun done(value: String) {
                                    post {
                                        if (active && value.isNotBlank()) {
                                            active = false
                                            onToken(value)
                                        }
                                    }
                                }
                                @JavascriptInterface fun error() { post { failed = true } }
                            }, "Challenge")
                            val siteKey = config.siteKey.filter { it.isLetterOrDigit() || it in "-_" }
                            val page = """
                                <!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
                                <div id="widget" style="display:flex;justify-content:center"></div>
                                <script>
                                function ready() {
                                    window.$provider.render('widget', {
                                        sitekey: '$siteKey',
                                        callback: function(token) { Challenge.done(token) },
                                        'error-callback': function(){ Challenge.error() }
                                    })
                                }
                                </script>
                                <script src="$script?render=explicit&onload=ready" onerror="Challenge.error()" async defer></script>
                            """.trimIndent()
                            loadDataWithBaseURL("${DiscourseApi.BASE}/", page, "text/html", "utf-8", null)
                        }
                    }, onRelease = { it.removeJavascriptInterface("Challenge"); it.destroy() })
                TextButton(onClick = onDismiss, modifier = Modifier.padding(horizontal = 8.dp)) { Text("取消") }
            }
        }
    }
}
