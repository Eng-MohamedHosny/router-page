package io.github.engmohamedhosny.routerpage.web

import io.github.engmohamedhosny.routerpage.web.NavigationPolicy.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationPolicyTest {

    @Test
    fun `dangerous and non-http schemes are always blocked`() {
        val blockedSchemes = listOf("intent", "file", "content", "javascript", "android-app", "tel", "mailto", "data", "blob", null, "")
        for (scheme in blockedSchemes) {
            assertTrue(
                "expected $scheme blocked",
                NavigationPolicy.evaluate(scheme, "192.168.1.1", isMainFrame = true) is Decision.Block,
            )
        }
    }

    @Test
    fun `private and local IP navigations stay in WebView`() {
        val localIps = listOf("192.168.1.1", "10.0.2.2", "172.16.0.1", "100.64.0.1", "[fd00::1]", "[::ffff:192.168.1.1]", "127.0.0.1", "169.254.1.1")
        for (ip in localIps) {
            assertEquals(Decision.Allow, NavigationPolicy.evaluate("http", ip, isMainFrame = true))
            assertEquals(Decision.Allow, NavigationPolicy.evaluate("https", ip, isMainFrame = false))
        }
    }

    @Test
    fun `public IP links trigger external confirmation on main frame and block on subframes`() {
        val publicIps = listOf("8.8.8.8", "1.1.1.1", "[2001:4860:4860::8888]", "[::ffff:8.8.8.8]")
        for (ip in publicIps) {
            assertEquals(Decision.ExternalLink, NavigationPolicy.evaluate("https", ip, isMainFrame = true))
            assertTrue(NavigationPolicy.evaluate("https", ip, isMainFrame = false) is Decision.Block)
        }
    }

    @Test
    fun `public hostname links trigger external confirmation on main frame and block on subframes`() {
        assertEquals(Decision.ExternalLink, NavigationPolicy.evaluate("https", "example.com", isMainFrame = true, currentHost = "192.168.1.1"))
        assertEquals(Decision.ExternalLink, NavigationPolicy.evaluate("http", "support.huawei.com", isMainFrame = true, currentHost = "192.168.1.250"))
        assertTrue(NavigationPolicy.evaluate("https", "example.com", isMainFrame = false, currentHost = "192.168.1.1") is Decision.Block)
    }

    @Test
    fun `local hostnames and same-host navigations stay in WebView`() {
        val localNames = listOf("router", "modem", "myrouter.local", "gw.lan", "admin.home", "box.home.arpa", "localhost")
        for (name in localNames) {
            assertEquals("name=$name", Decision.Allow, NavigationPolicy.evaluate("http", name, isMainFrame = true, currentHost = "192.168.1.1"))
        }
        // Same-host navigation on a vendor router domain stays in WebView, while navigating away prompts.
        assertEquals(Decision.Allow, NavigationPolicy.evaluate("https", "tplinkwifi.net", isMainFrame = true, currentHost = "tplinkwifi.net"))
        assertEquals(Decision.ExternalLink, NavigationPolicy.evaluate("https", "example.com", isMainFrame = true, currentHost = "tplinkwifi.net"))
    }
}
