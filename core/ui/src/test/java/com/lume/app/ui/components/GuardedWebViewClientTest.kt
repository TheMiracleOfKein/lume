package com.lume.app.ui.components

import com.lume.app.data.network.ServerEndpoints
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardedWebViewClientTest {
    @Test
    fun allowsHttpsAndAddedHttpServers() {
        val servers = ServerEndpoints()
        servers.register("http://192.168.1.50:25600")

        assertTrue(isAllowedNavigationUrl("https://example.com/login", servers))
        assertTrue(isAllowedNavigationUrl("http://192.168.1.50:25600/opds", servers))
        assertFalse(isAllowedNavigationUrl("http://untrusted.example.com/login", servers))
    }

    @Test
    fun rejectsUnsafeSchemesForNavigationAndSubresources() {
        val servers = ServerEndpoints()

        assertFalse(isAllowedNavigationUrl("file:///etc/passwd", servers))
        assertFalse(isAllowedNavigationUrl("javascript:alert(1)", servers))
        assertFalse(isAllowedNavigationUrl("content://com.example/secret", servers))
        assertFalse(isAllowedNavigationUrl("", servers))
        assertFalse(isAllowedNavigationUrl(null, servers))

        assertTrue(isBlockedSubresourceUrl("file:///sdcard/test.html", servers))
        assertTrue(isBlockedSubresourceUrl("content://media/external/images/1", servers))
        assertTrue(isBlockedSubresourceUrl("javascript:void(0)", servers))
        assertTrue(isBlockedSubresourceUrl("http://untrusted.example.com/img.png", servers))
        assertFalse(isBlockedSubresourceUrl("https://example.com/img.png", servers))
    }
}
