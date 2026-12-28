package com.lume.app.ui.components

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.lume.app.LocalAppContainer
import com.lume.app.R
import com.lume.app.data.network.AntiBot
import com.lume.app.ui.theme.AppColors
import java.net.URI

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CloudflareChallengeOverlay(
    uri: URI,
    onDismiss: () -> Unit,
    onSolved: () -> Unit,
) {
    val http = LocalAppContainer.current.http
    val siteReady = remember { mutableStateOf(value = false) }
    val sawChallenge = remember { mutableStateOf(value = false) }
    val finished = remember { mutableStateOf(value = false) }
    fun finish() {
        if (finished.value) return
        finished.value = true
        // The host dismisses the overlay first and syncs cookies / reloads once the WebView has left composition.
        onSolved()
    }
    val hint = if (siteReady.value) {
        stringResource(R.string.cf_ready_hint)
    } else {
        stringResource(R.string.cf_wait_hint)
    }
    val origin = "${uri.scheme}://${uri.host}/"

    var web by remember { mutableStateOf<WebView?>(null) }
    BackHandler {
        val w = web
        if (w != null && w.canGoBack()) w.goBack() else onDismiss()
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.background)
            // Swallow taps so they don't reach the app underneath.
            .pointerInput(Unit) { detectTapGestures { } }
            .systemBarsPadding()
            .imePadding(),
    ) {
        Text(
            text = stringResource(R.string.cf_title),
            color = AppColors.textPrimary,
            fontSize = 20.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(16.dp),
        )
        Text(
            text = hint,
            color = AppColors.textSecondary,
            fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        val released = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
        var autoContinueRunnable by remember { mutableStateOf<Runnable?>(null) }
        AndroidView(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(top = 8.dp),
            onRelease = {
                released.set(true)
                autoContinueRunnable?.let { r -> it.removeCallbacks(r) }
                autoContinueRunnable = null
                it.stopLoading()
                it.webViewClient = WebViewClient()
                it.destroy()
            },
            factory = { context ->
                WebView(context).apply {
                    web = this
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    // cf_clearance is bound to the UA that solved it: use the app's UA, not the WebView's.
                    settings.userAgentString = http.userAgent
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : GuardedWebViewClient(http.servers) {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (released.get()) return
                            if (AntiBot.isChallengePageTitle(view?.title) || AntiBot.isChallengeUrl(url)) {
                                sawChallenge.value = true
                                return
                            }
                            siteReady.value = true
                            // The challenge redirected to the real site: clearance cookie is set.
                            if (sawChallenge.value) {
                                autoContinueRunnable?.let { r -> view?.removeCallbacks(r) }
                                val r = Runnable { if (!released.get()) finish() }
                                autoContinueRunnable = r
                                view?.postDelayed(r, AUTO_CONTINUE_DELAY_MS)
                            }
                        }
                    }
                    if (isAllowedNavigationUrl(origin, http.servers)) {
                        loadUrl(origin)
                    }
                }
            },
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
        ) {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel), color = AppColors.textSecondary)
            }
            Button(
                onClick = { finish() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.accent,
                    contentColor = AppColors.onAccent,
                ),
            ) { Text(stringResource(R.string.action_continue)) }
        }
    }
}

private const val AUTO_CONTINUE_DELAY_MS = 800L
