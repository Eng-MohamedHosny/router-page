package io.github.engmohamedhosny.routerpage.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import io.github.engmohamedhosny.routerpage.R

/*
 * The router pictures. The list itself, [RouterImage], is generated from the desktop catalog
 * (RouterArtCatalog.kt); [RouterArt] draws one with its lights.
 */

/** One light: [x] and [y] in % of the picture, [size] in % of its width, ARGB colours. */
@Immutable
data class Led(val x: Float, val y: Float, val size: Float, val on: Long, val off: Long)

enum class LedPattern { Boot, Chase, Traffic }

/** A light bar: centre [x], [y] and [width], in % of the picture. */
@Immutable
data class LightBar(val x: Float, val y: Float, val width: Float)

/** Where the Wi-Fi sign glows, in % of the picture. */
@Immutable
data class WifiGlow(val x: Float, val y: Float)

/** The pictures drawn in code instead of from a bitmap. */
enum class DrawnRouter { Front, App }

/** What a router with no picture of its own, or an unknown one, shows. */
val DefaultRouterImage: RouterImage get() = RouterImage.White2c

/** Names this app stored before it had the desktop catalog, where they are not catalog ids. */
private val LegacyNames = mapOf("Black3c" to "black3c")

/** The picture stored as [stored] (a catalog id or an older name), or null if there is none. */
fun findRouterImage(stored: String?): RouterImage? {
    if (stored == null) return null
    val known = LegacyNames[stored] ?: stored
    val id = RouterImage.Retired[known] ?: known
    return RouterImage.entries.firstOrNull { it.id == id }
        // the old enum names (White2c, SetA3, ...) were stored as they stood
        ?: RouterImage.entries.firstOrNull { it.name == id }
}

/** Like [findRouterImage], never failing: anything unknown is [DefaultRouterImage]. */
fun routerImageOf(stored: String?): RouterImage = findRouterImage(stored) ?: DefaultRouterImage

/** The catalog picture behind a drawable, or null when the drawable is not one. */
fun routerImageForRes(@DrawableRes res: Int): RouterImage? = RouterImage.entries.firstOrNull { it.res == res }

/**
 * The 4-antenna gaming router of the start page.
 * TODO(plan §8): replace this still with pre-rendered turntable frames of `glb:rezus` (at most two
 * decoded at a time, <= 384x384); low-RAM phones keep the single still.
 */
@DrawableRes
val HeroRouterImage: Int = R.drawable.router_hero_rezus

/** A plain still picture, with no lights drawn over it. */
@Composable
fun RouterPicture(
    @DrawableRes res: Int,
    modifier: Modifier = Modifier,
    alpha: Float = 1f,
) {
    Image(
        painter = painterResource(res),
        contentDescription = null,
        modifier = modifier,
        contentScale = ContentScale.Fit,
        alpha = alpha,
    )
}
