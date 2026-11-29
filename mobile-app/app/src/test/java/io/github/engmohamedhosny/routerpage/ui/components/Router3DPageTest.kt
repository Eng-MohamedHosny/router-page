package io.github.engmohamedhosny.routerpage.ui.components

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The 3D router's WebView may load its own seven files and nothing else. Every request gets an answer
 * here, so none goes to the network, where the process-wide proxy override would take it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class Router3DPageTest {

    private val page = Router3DPage(ApplicationProvider.getApplicationContext<Application>().assets)

    private fun status(url: String, method: String = "GET") = page.respond(method, Uri.parse(url)).statusCode

    /** The asset loader leaves the code unset on what it serves: WebView reads that as 200. */
    private fun served(url: String): Int {
        val response = page.respond("GET", Uri.parse(url))
        return response.data.use { it.readBytes() }.size
    }

    @Test
    fun servesThePageAndItsFiles() {
        val files = listOf("index.html", "pace.js", "router3d.js", "r3d.js", "router.glb", "we.glb", "antennas.glb")
        for (name in files) {
            assertTrue(name, served("https://appassets.androidplatform.net/r3d/$name") > 0)
        }
        assertTrue(served(Router3DPage.url(dark = true, still = true)) > 0)
    }

    @Test
    fun refusesEverythingElse() {
        val refused = listOf(
            // other files of the app's assets
            "https://appassets.androidplatform.net/signin/models.json",
            "https://appassets.androidplatform.net/r3d/../signin/models.json",
            "https://appassets.androidplatform.net/r3d/%2e%2e/signin/models.json",
            "https://appassets.androidplatform.net/r3d/unknown.js",
            "https://appassets.androidplatform.net/favicon.ico",
            // plain http, another host, a router, the proxy itself
            "http://appassets.androidplatform.net/r3d/index.html",
            "https://example.com/r3d/index.html",
            "https://192.168.1.1/",
            "http://192.168.1.250/html/index.html",
            "http://127.0.0.1:8080/",
            "ws://192.168.1.1/",
        )
        for (url in refused) assertEquals(url, 403, status(url))
    }

    @Test
    fun refusesAnythingButGet() {
        assertEquals(403, status("https://appassets.androidplatform.net/r3d/index.html", method = "POST"))
    }

    @Test
    fun theAddressCarriesTheLook() {
        assertEquals(
            "https://appassets.androidplatform.net/r3d/index.html?model=rezus&theme=light",
            Router3DPage.url(dark = false, still = false),
        )
        assertEquals(
            "https://appassets.androidplatform.net/r3d/index.html?model=rezus&theme=dark&motion=reduce",
            Router3DPage.url(dark = true, still = true),
        )
        assertEquals(
            "https://appassets.androidplatform.net/r3d/index.html?model=we&theme=light",
            Router3DPage.url(dark = false, still = false, model = Router3DModel.We),
        )
    }
}
