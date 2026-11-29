package io.github.engmohamedhosny.routerpage.ui.components

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.engmohamedhosny.routerpage.ui.app.AppPrefs
import io.github.engmohamedhosny.routerpage.ui.screens.common.RouterArtId
import io.github.engmohamedhosny.routerpage.ui.screens.settings.AppearanceSettingsState
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The 3D routers against the desktop's catalog and files, and the start page's choice of one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class Router3DModelTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    // the unit tests run in mobile-app/app
    private val desktopUi = File("../../browser/src/renderer/ui")
    private val assets = File("src/main/assets/r3d")

    private fun desktopModels(): Map<String, JSONObject> {
        val text = File(desktopUi, "lib/catalog.gen.ts").readText()
        val all = JSONArray(text.substring(text.indexOf("= [") + 2, text.lastIndexOf("];") + 1))
        return (0 until all.length()).map { all.getJSONObject(it) }
            .filter { it.getString("kind") == "glb" }
            .associateBy { it.getString("model") }
    }

    /** The table of `r3d.js`, which is plain JSON. */
    private fun pageModels(): JSONObject {
        val js = File(assets, "r3d.js").readText().replace("\r\n", "\n")
        val start = js.indexOf("var MODELS = ") + "var MODELS = ".length
        return JSONObject(js.substring(start, js.indexOf("\n  };", start)) + "}")
    }

    private fun keys(json: JSONObject): Set<String> = json.keys().asSequence().toSet()

    @Test
    fun thePageFramesEveryModelAsTheDesktopDoes() {
        // the phone carries the owner's pick of the desktop's models (antennas is left out)
        val ids = Router3DModel.entries.map { it.id }.toSet()
        val desktop = desktopModels().filterKeys { it in ids }
        val page = pageModels()
        assertEquals(ids, desktop.keys)
        assertEquals(desktop.keys, keys(page))
        desktop.forEach { (id, item) ->
            val opts = item.getJSONObject("opts")
            val mine = page.getJSONObject(id)
            assertEquals(id, keys(opts), keys(mine) - "url")
            keys(opts).forEach { assertEquals("$id.$it", opts.getDouble(it), mine.getDouble(it), 0.0) }
            assertEquals(id, item.getString("title"), Router3DModel.entries.first { it.id == id }.title)
        }
    }

    @Test
    fun theModelsAndTheirStillsAreTheDesktops() {
        val page = pageModels()
        Router3DModel.entries.forEach { model ->
            val file = page.getJSONObject(model.id).getString("url")
            assertArrayEquals(
                model.id,
                File(desktopUi, "assets3d/${model.id}.glb").readBytes(),
                File(assets, file).readBytes(),
            )
            assertArrayEquals(
                model.id,
                File(desktopUi, "public/assets/hero/${model.id}.webp").readBytes(),
                context.resources.openRawResource(model.twin).use { it.readBytes() },
            )
        }
    }

    @Test
    fun theChosenHeroIsStoredAndDrawnAsItsOwnModel() {
        val store = context.getSharedPreferences("router-3d-model", Context.MODE_PRIVATE)
        listOf(RouterArtId.Rezus, RouterArtId.We).forEach { art ->
            assertTrue(art.is3dHero)
            AppPrefs(store).hero = art
            val read = AppPrefs(store)
            assertEquals(art, read.hero)
            assertEquals(art.model, Router3DModel.ofStill(read.heroImage))
        }
        AppPrefs(store).hero = RouterArtId.Slate2
        val flat = AppPrefs(store)
        assertNull(flat.hero.model)
        assertEquals(RouterImage.Slate2.res, flat.heroImage)
        assertNull(Router3DModel.ofStill(flat.heroImage))
    }

    @Test
    fun theStartPageGridIsTheTwoModelsThenTheOwnersPictures() {
        assertEquals(
            listOf("rezus", "we", "white2c", "black3b", "graphite3", "slate2", "front2", "icon1", "setA3"),
            AppearanceSettingsState.DefaultHeroChoices.map { it.id },
        )
        assertEquals(RouterArtId.Rezus, AppearanceSettingsState().selectedHero)
    }
}
