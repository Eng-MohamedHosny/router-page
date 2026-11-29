package io.github.engmohamedhosny.routerpage.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme

/*
 * The desktop's 3D routers (three.js, the `glb:*` models of [Router3DModel]) for any screen:
 *
 *     Router3DView(Modifier.size(300.dp, 190.dp))          // drag to turn, tap to hop
 *     Router3DHero(heroDrawable, Modifier...)              // 3D when the hero is a 3D router
 *
 * The camera frames the router by the slot's height, so give it the shape of the boards' slot
 * (300x190) or taller. Until WebGL has drawn it, a still of its first pose stands in; on low-RAM
 * phones, phones with under 3 GiB and without WebGL a still picture is all there is
 * (see [Router3DSupport.useStill]). One WebView serves every call
 * (see [Router3DEngine]); the newest one on screen holds it.
 */

/**
 * @param model the 3D router to show
 * @param fallback the still for phones that get no 3D
 * @param fallbackModifier insets that still inside the slot, where its framing differs
 * @param flying the router is being flown into place: drawn at 60 fps instead of 30 and held at its
 * first pose, so that the screen it lands on can take it over without a visible change
 */
@Composable
fun Router3DView(
    modifier: Modifier = Modifier,
    model: Router3DModel = Router3DModel.Rezus,
    @DrawableRes fallback: Int = model.still,
    contentDescription: String? = null,
    flying: Boolean = false,
    fallbackModifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val described = if (contentDescription == null) {
        modifier
    } else {
        modifier.semantics { this.contentDescription = contentDescription }
    }
    val lowRam = RouterPageTheme.isLowRam
    val totalMemory = remember(context) { Router3DSupport.totalMemory(context) }
    val forced = remember { Router3DSupport.stillForced() }
    val still = Router3DSupport.useStill(lowRam, totalMemory, Router3DSupport.unavailable, forced)
    Box(described.clipToBounds()) {
        if (activity == null || still || LocalInspectionMode.current) {
            RouterPicture(fallback, Modifier.fillMaxSize().then(fallbackModifier))
        } else {
            LiveRouter(activity, model, flying)
        }
    }
}

/** The start page's router: 3D when [hero] is a 3D router's still, else the picture the user picked, lit. */
@Composable
fun Router3DHero(
    @DrawableRes hero: Int,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    flying: Boolean = false,
) {
    val model = Router3DModel.ofStill(hero)
    if (model != null) {
        Router3DView(modifier, model, hero, contentDescription, flying)
    } else {
        val described = if (contentDescription == null) {
            modifier
        } else {
            modifier.semantics { this.contentDescription = contentDescription }
        }
        val image = routerImageForRes(hero)
        if (image != null) RouterArt(image, described) else RouterPicture(hero, described)
    }
}

private const val POSTER_FADE_MILLIS = 150

@Composable
private fun LiveRouter(activity: Activity, model: Router3DModel, flying: Boolean) {
    val resolver = activity.contentResolver
    val still = remember { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val look = Router3DLook(RouterPageTheme.isDark, still, model)
    val engine = remember(activity) { Router3DEngine.of(activity) }
    val slot = remember(engine) { Router3DSlot(activity) }

    // it fades out under WebGL's first frame, and is back at once when the view goes elsewhere
    val poster by animateFloatAsState(
        targetValue = if (slot.live) 0f else 1f,
        animationSpec = if (slot.live) tween(POSTER_FADE_MILLIS) else snap(),
        label = "r3d-poster",
    )
    if (!slot.live || poster > 0f) {
        // the page's first frame, so that the change to WebGL does not show
        Image(
            painter = painterResource(if (look.dark) model.posterDark else model.poster),
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = if (slot.live) poster else 1f },
            contentScale = ContentScale.FillHeight,
        )
    }
    key(slot) {
        AndroidView(
            factory = { slot },
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned {
                    val onScreen = !it.boundsInWindow().isEmpty
                    if (slot.onScreen != onScreen) {
                        slot.onScreen = onScreen
                        engine.changed()
                    }
                },
        )
    }
    DisposableEffect(slot, look) {
        slot.look = look
        slot.flying = flying
        engine.claim(slot)
        onDispose { engine.release(slot) }
    }
    SideEffect {
        if (slot.flying != flying) {
            slot.flying = flying
            engine.changed()
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
