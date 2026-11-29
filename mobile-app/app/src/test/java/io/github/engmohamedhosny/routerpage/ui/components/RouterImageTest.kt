package io.github.engmohamedhosny.routerpage.ui.components

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.engmohamedhosny.routerpage.ui.app.AppPrefs
import io.github.engmohamedhosny.routerpage.ui.app.art
import io.github.engmohamedhosny.routerpage.ui.app.image
import io.github.engmohamedhosny.routerpage.ui.screens.common.RouterArtId
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The picture catalog against the desktop's, and what stored names become. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RouterImageTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /** Desktop pictures the phone app leaves out: MOBILE_EXCLUDE in tools/gen-router-art.mjs. */
    private val leftOut = listOf("black3e", "black3a", "black3d")

    private fun desktop(): JSONArray {
        // the unit tests run in mobile-app/app
        val text = File("../../browser/src/renderer/ui/lib/catalog.gen.ts").readText()
        return JSONArray(text.substring(text.indexOf("= [") + 2, text.lastIndexOf("];") + 1))
    }

    @Test
    fun theCatalogIsTheDesktops() {
        val all = desktop().let { list -> (0 until list.length()).map { list.getJSONObject(it) } }
        val desktopFlat = all.filter { it.getString("kind") == "img" || it.getString("kind") == "svg" }
        assertTrue(desktopFlat.map { it.getString("id") }.containsAll(leftOut))
        val flat = desktopFlat.filter { it.getString("id") !in leftOut }
        assertEquals(flat.map { it.getString("id") }, RouterImage.entries.map { it.id })
        assertEquals(19, flat.count { it.getString("kind") == "img" })
        flat.zip(RouterImage.entries).forEach { (item, image) ->
            assertEquals(item.getString("title"), image.title)
            assertEquals(item.getString("group"), image.group.name)
            if (item.getString("kind") == "svg") {
                assertNotNull(image.drawn)
                return@forEach
            }
            assertEquals(image.id, item.getInt("w"), image.width)
            assertEquals(image.id, item.getInt("h"), image.height)
            assertEquals(image.id, item.optString("pat").takeUnless { item.isNull("pat") }, image.pattern?.name?.lowercase())
            val leds = item.getJSONArray("leds")
            assertEquals(image.id, leds.length(), image.leds.size)
            image.leds.forEachIndexed { i, led ->
                val raw = leds.getJSONArray(i)
                assertEquals(raw.getDouble(0).toFloat(), led.x)
                assertEquals(raw.getDouble(1).toFloat(), led.y)
                assertEquals(raw.getDouble(2).toFloat(), led.size)
                assertEquals(raw.getString(3).drop(1).toLong(16) or 0xFF000000, led.on)
                assertEquals(raw.getString(4).drop(1).toLong(16) or 0xFF000000, led.off)
            }
            assertEquals(image.id, item.has("bar"), image.bar != null)
            assertEquals(image.id, item.has("wifi"), image.wifi != null)
        }
    }

    @Test
    fun everyOldNameKeepsItsRouter() {
        val old = mapOf(
            "White2c" to RouterImage.White2c,
            "SetA3" to RouterImage.SetA3,
            "Black3c" to RouterImage.Black3b,
            "SetA6" to RouterImage.SetA6,
            "Graphite3" to RouterImage.Graphite3,
            "Slate2" to RouterImage.Slate2,
            "SetB1" to RouterImage.SetB1,
            // and the desktop's retired ids
            "black3c" to RouterImage.Black3b,
            "white2b" to RouterImage.White2c,
        )
        old.forEach { (name, image) -> assertEquals(name, image, routerImageOf(name)) }
        RouterImage.entries.forEach { assertEquals(it, routerImageOf(it.id)) }
    }

    /** A router or a start page saved with a left-out black router shows the one that stayed. */
    @Test
    fun theLeftOutBlackRoutersBecomeBlack3b() {
        val store = context.getSharedPreferences("router-image-left-out", Context.MODE_PRIVATE)
        leftOut.forEach { id ->
            assertEquals(id, RouterImage.Black3b, findRouterImage(id))
            store.edit().putString("icon.r", id).putString("theme.hero", id).commit()
            val prefs = AppPrefs(store)
            assertEquals(id, RouterImage.Black3b, prefs.icon("r"))
            assertEquals(id, RouterArtId.Black3c, prefs.hero)
        }
        assertTrue(RouterImage.entries.none { it.id in leftOut })
    }

    @Test
    fun anUnknownNameIsTheDefaultAndNeverFails() {
        listOf(null, "", "nope", "glb:we", "rezus", "we", "antennas").forEach {
            assertEquals(RouterImage.White2c, routerImageOf(it))
        }
        assertNull(findRouterImage("nope"))
        assertNull(routerImageForRes(HeroRouterImage))
    }

    @Test
    fun everyPictureHasAnArtIdAndBack() {
        RouterImage.entries.forEach {
            assertEquals(it, it.art().image())
            assertEquals(it.res, it.art().drawableRes)
            assertEquals(it, routerImageForRes(it.res))
        }
        assertEquals(RouterImage.entries.size + 3, RouterArtId.entries.size)
        assertEquals(RouterImage.White2c, RouterArtId.Rezus.image())
    }

    @Test
    fun storedChoicesAreReadBack() {
        val store = context.getSharedPreferences("router-image-test", Context.MODE_PRIVATE)
        store.edit()
            .putString("icon.a", "Black3c")
            .putString("icon.b", "SetB1")
            .putString("icon.c", "something else")
            .putString("theme.hero", "black3c")
            .commit()
        val prefs = AppPrefs(store)
        assertEquals(RouterImage.Black3b, prefs.icon("a"))
        assertEquals(RouterImage.SetB1, prefs.icon("b"))
        assertEquals(RouterImage.White2c, prefs.icon("c"))
        assertEquals(RouterImage.White2c, prefs.icon("none"))
        assertEquals(RouterArtId.Black3c, prefs.hero)

        prefs.setIcon("a", RouterImage.SvgApp)
        assertEquals("svg:app", store.getString("icon.a", null))
        assertEquals(RouterImage.SvgApp, prefs.icon("a"))

        store.edit().putString("theme.hero", "gone").commit()
        assertEquals(RouterArtId.Rezus, AppPrefs(store).hero)
    }
}
