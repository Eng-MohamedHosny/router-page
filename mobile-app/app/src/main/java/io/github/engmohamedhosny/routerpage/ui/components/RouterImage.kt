package io.github.engmohamedhosny.routerpage.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import io.github.engmohamedhosny.routerpage.R

/**
 * The router pictures the owner's canvas uses (`design-handoff/HANDOFF.md` "Assets"). The enum
 * order is the order of the Add/Edit icon row.
 */
enum class RouterImage(@DrawableRes val res: Int) {
    White2c(R.drawable.router_white2c),
    SetA3(R.drawable.router_set_a3),
    Black3c(R.drawable.router_black3c),
    SetA6(R.drawable.router_set_a6),
    Graphite3(R.drawable.router_graphite3),
    Slate2(R.drawable.router_slate2),
    SetB1(R.drawable.router_set_b1),
}

/**
 * The 4-antenna gaming router of the start page.
 * TODO(plan §8): replace this still with pre-rendered turntable frames of `glb:rezus` (at most two
 * decoded at a time, <= 384x384); low-RAM phones keep the single still.
 */
@DrawableRes
val HeroRouterImage: Int = R.drawable.router_hero_rezus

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
