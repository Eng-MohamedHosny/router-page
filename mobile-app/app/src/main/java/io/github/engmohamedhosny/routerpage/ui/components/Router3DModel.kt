package io.github.engmohamedhosny.routerpage.ui.components

import androidx.annotation.DrawableRes
import io.github.engmohamedhosny.routerpage.R

/**
 * The 3D routers: the desktop's `glb:*` catalog entries. Their camera and scale options are in
 * `assets/r3d/r3d.js`, their models next to it.
 */
enum class Router3DModel(
    /** The desktop's model name: what is stored for the start page, and the page's `?model=`. */
    val id: String,
    /** The desktop catalog's title. */
    val title: String,
    /** The desktop's still of it, for the start page picker. */
    @DrawableRes val twin: Int,
    /** What [Router3DHero] is given for it, and what phones without the 3D router show. */
    @DrawableRes val still: Int,
    /** The page's first frame, which stands in until WebGL has drawn it. */
    @DrawableRes val poster: Int,
    @DrawableRes val posterDark: Int,
) {
    Rezus(
        id = "rezus",
        title = "Gaming · four antennas",
        twin = R.drawable.b_router_rezus,
        still = R.drawable.router_hero_rezus,
        poster = R.drawable.r3d_poster,
        posterDark = R.drawable.r3d_poster_dark,
    ),
    We(
        id = "we",
        title = "Upright · WE style",
        twin = R.drawable.b_router_we,
        still = R.drawable.b_router_we,
        poster = R.drawable.r3d_poster_we,
        posterDark = R.drawable.r3d_poster_we_dark,
    ),
    Antennas(
        id = "antennas",
        title = "Black · two antennas",
        twin = R.drawable.b_router_antennas,
        still = R.drawable.b_router_antennas,
        poster = R.drawable.r3d_poster_antennas,
        posterDark = R.drawable.r3d_poster_antennas_dark,
    ),
    ;

    companion object {
        /** The model whose still [res] is, or null for a 2D picture. */
        fun ofStill(@DrawableRes res: Int): Router3DModel? = entries.firstOrNull { it.still == res }
    }
}
