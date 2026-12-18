package com.lume.app.ui.components

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.lume.app.data.network.ServerEndpoints
import java.io.ByteArrayInputStream

/**
 * A [WebViewClient] that refuses unsafe schemes (`file:`, `javascript:`, `content:`, etc.) and
 * plain `http://` pages and subresources unless the host is a server the user added, matching
 * the OkHttp client's cleartext policy.
 */
open class GuardedWebViewClient(private val servers: ServerEndpoints) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean =
        !isAllowedNavigationUrl(request?.url?.toString(), servers)

    @Deprecated("Deprecated in Java")
    override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean =
        !isAllowedNavigationUrl(url, servers)

    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
        val url = request?.url?.toString() ?: return null
        if (!isBlockedSubresourceUrl(url, servers)) return null
        return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }
}

internal fun isAllowedNavigationUrl(url: String?, servers: ServerEndpoints): Boolean {
    val trimmed = url?.trim().orEmpty()
    if (trimmed.isEmpty()) return false
    val colon = trimmed.indexOf(':')
    if (colon <= 0) return false
    val scheme = trimmed.substring(0, colon).lowercase()
    if (scheme != "https" && scheme != "http") return false
    return !servers.blocksCleartext(trimmed)
}

internal fun isBlockedSubresourceUrl(url: String, servers: ServerEndpoints): Boolean {
    val trimmed = url.trim()
    val colon = trimmed.indexOf(':')
    if (colon <= 0) return true
    val scheme = trimmed.substring(0, colon).lowercase()
    if (scheme == "file" || scheme == "content" || scheme == "javascript") return true
    return servers.blocksCleartext(trimmed)
}
