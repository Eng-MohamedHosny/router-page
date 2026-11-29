package io.github.engmohamedhosny.routerpage.ui.components

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** One locked-down WebView for every 3D router, handed from screen to screen and then destroyed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi", application = Application::class)
class Router3DViewTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var first by mutableStateOf(true)
    private var second by mutableStateOf(false)

    private fun content(lowRam: Boolean = false) = composeRule.setContent {
        RouterPageTheme(isLowRamOverride = lowRam) {
            Column {
                if (first) Router3DView(Modifier.size(100.dp))
                if (second) Router3DView(Modifier.size(100.dp))
            }
        }
    }

    private fun webViews(): List<WebView> {
        val found = ArrayList<WebView>()
        fun walk(view: View) {
            if (view is WebView) found += view
            if (view is ViewGroup) (0 until view.childCount).forEach { walk(view.getChildAt(it)) }
        }
        composeRule.runOnUiThread { walk(composeRule.activity.window.decorView) }
        return found
    }

    private fun letTheGraceEnd() {
        composeRule.waitForIdle()
        composeRule.runOnUiThread { shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(1)) }
        composeRule.waitForIdle()
    }

    @Test
    fun theSameViewMovesToTheNewestSlotAndBack() {
        content()
        composeRule.waitForIdle()
        val web = webViews().single()
        val home = web.parent

        second = true
        composeRule.waitForIdle()
        assertSame(web, webViews().single())
        assertNotSame(home, web.parent)

        second = false
        composeRule.waitForIdle()
        assertSame(web, webViews().single())
        assertSame(home, web.parent)
        assertFalse(shadowOf(web).wasDestroyCalled())
    }

    @Test
    fun aHandOffKeepsItAndTheLastExitDestroysIt() {
        content()
        composeRule.waitForIdle()
        val web = webViews().single()

        // one screen leaves as the next arrives
        composeRule.runOnUiThread {
            first = false
            second = true
        }
        letTheGraceEnd()
        assertSame(web, webViews().single())
        assertFalse(shadowOf(web).wasDestroyCalled())

        second = false
        letTheGraceEnd()
        assertEquals(emptyList<WebView>(), webViews())
        assertTrue(shadowOf(web).wasDestroyCalled())
    }

    @Test
    fun itIsLockedDown() {
        content()
        composeRule.waitForIdle()
        val web = webViews().single()
        composeRule.runOnUiThread {
            assertTrue(web.settings.javaScriptEnabled)
            assertTrue(web.settings.blockNetworkLoads)
            assertFalse(web.settings.allowFileAccess)
            assertFalse(web.settings.allowContentAccess)
            assertFalse(web.settings.domStorageEnabled)
        }
        assertTrue(shadowOf(web).lastLoadedUrl.startsWith("https://appassets.androidplatform.net/r3d/index.html"))
    }

    @Test
    fun theStartPagesHeroLoadsItsOwnModelAndFollowsAChange() {
        var hero by mutableStateOf(Router3DModel.We.still)
        composeRule.setContent {
            RouterPageTheme(isLowRamOverride = false) { Router3DHero(hero, Modifier.size(100.dp)) }
        }
        composeRule.waitForIdle()
        val web = webViews().single()
        assertTrue(shadowOf(web).lastLoadedUrl.contains("?model=we&"))

        hero = Router3DModel.Antennas.still
        composeRule.waitForIdle()
        assertSame(web, webViews().single())
        assertTrue(shadowOf(web).lastLoadedUrl.contains("?model=antennas&"))

        // a 2D picture is drawn as a picture
        hero = RouterImage.Slate2.res
        letTheGraceEnd()
        assertEquals(emptyList<WebView>(), webViews())
    }

    @Test
    fun aLowRamPhoneGetsTheStillAndNoWebView() {
        content(lowRam = true)
        composeRule.waitForIdle()
        assertEquals(emptyList<WebView>(), webViews())
    }
}
