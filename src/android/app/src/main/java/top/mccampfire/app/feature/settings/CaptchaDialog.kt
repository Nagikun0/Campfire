package top.mccampfire.app.feature.settings

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.zeroui.kit.components.DialogButtons
import com.zeroui.kit.components.ManagedDialog
import com.zeroui.kit.theme.LocalIsDark
import top.mccampfire.app.R
import top.mccampfire.app.data.CampfireService

private fun captchaPage(siteKey: String, action: String, dark: Boolean): String = """
<!DOCTYPE html>
<html><head>
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;padding:0;background:transparent;overflow:hidden}body{padding-top:8px;text-align:center}#w{display:inline-block;width:100%}</style>
</head><body><div id="w"></div>
<script>
function ready(){
  turnstile.render('#w',{
    sitekey:'$siteKey',
    action:'$action',
    theme:'${if (dark) "dark" else "light"}',
    size:'flexible',
    callback:function(t){Android.onToken(t)},
    'error-callback':function(){Android.onError();return true},
    'timeout-callback':function(){Android.onError()},
    'expired-callback':function(){turnstile.reset()}
  });
}
</script>
<script src="https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit&onload=ready" onerror="Android.onError()" async defer></script>
</body></html>
""".trimIndent()

private class CaptchaBridge(private val token: (String) -> Unit, private val error: () -> Unit) {
    @JavascriptInterface
    fun onToken(value: String) = token(value)

    @JavascriptInterface
    fun onError() = error()
}

/** Opens links of the verification widget in the system browser; the page itself stays. */
private class CaptchaClient : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (!request.isForMainFrame) return false
        if (request.url.scheme == "https") runCatching { view.context.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
        return true
    }
}

/** Human verification dialog: passes the one-time token to [onToken] and closes itself. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun CaptchaDialog(siteKey: String, action: String, onToken: (String) -> Unit, onDismiss: () -> Unit) {
    val dark = LocalIsDark.current
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val latestToken by rememberUpdatedState(onToken)
    ManagedDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.account_captcha_title),
        summary = stringResource(if (failed) R.string.account_captcha_error else R.string.account_captcha_summary),
    ) {
        val closer = this
        key(attempt) {
            AndroidView(
                modifier = Modifier.fillMaxWidth().height(88.dp),
                factory = { context ->
                    WebView(context).apply {
                        setBackgroundColor(Color.TRANSPARENT)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        webViewClient = CaptchaClient()
                        addJavascriptInterface(
                            CaptchaBridge(
                                token = { token -> post { closer.close { latestToken(token) } } },
                                error = { post { failed = true } },
                            ),
                            "Android",
                        )
                        loadDataWithBaseURL("${CampfireService.baseUrl}/", captchaPage(siteKey, action, dark), "text/html", "utf-8", null)
                    }
                },
                onRelease = { it.destroy() },
            )
        }
        Spacer(Modifier.height(16.dp))
        DialogButtons(
            confirmText = stringResource(R.string.account_retry),
            onConfirm = {
                failed = false
                attempt++
            },
            onCancel = { closer.close(onDismiss) },
        )
    }
}
