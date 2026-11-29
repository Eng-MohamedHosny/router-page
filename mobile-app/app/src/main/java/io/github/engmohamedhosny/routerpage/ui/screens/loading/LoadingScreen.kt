package io.github.engmohamedhosny.routerpage.ui.screens.loading

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.components.BoardBackground
import io.github.engmohamedhosny.routerpage.ui.components.BoardButton
import io.github.engmohamedhosny.routerpage.ui.components.BoardGlyphs
import io.github.engmohamedhosny.routerpage.ui.components.BrowserTopBar
import io.github.engmohamedhosny.routerpage.ui.components.ExtraBold
import io.github.engmohamedhosny.routerpage.ui.components.Router3DModel
import io.github.engmohamedhosny.routerpage.ui.components.Router3DView
import io.github.engmohamedhosny.routerpage.ui.components.RouterImage
import io.github.engmohamedhosny.routerpage.ui.components.SemiBold
import io.github.engmohamedhosny.routerpage.ui.components.SvgIcon
import io.github.engmohamedhosny.routerpage.ui.components.TopBarCallbacks
import io.github.engmohamedhosny.routerpage.ui.components.TopBarState
import io.github.engmohamedhosny.routerpage.ui.components.chipFill
import io.github.engmohamedhosny.routerpage.ui.components.glassFill
import io.github.engmohamedhosny.routerpage.ui.components.rpStyle
import io.github.engmohamedhosny.routerpage.ui.components.screenBlobs
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme

/** One line of the checklist. */
@Immutable
sealed interface LoadingStep {
    val status: StepStatus

    data class Find(val address: String, override val status: StepStatus) : LoadingStep

    data class Security(val tlsVersion: String, override val status: StepStatus) : LoadingStep

    data class SignIn(val user: String, override val status: StepStatus) : LoadingStep

    data class Page(override val status: StepStatus) : LoadingStep
}

enum class StepStatus { Done, Current, Pending }

@Immutable
data class LoadingUiState(
    val topBar: TopBarState,
    val routerName: String,
    val address: String,
    /** Only the steps this open really has (no security step over plain HTTP). */
    val steps: List<LoadingStep>,
    /**
     * The saved router's picture, for phones without the 3D router. The 3D model has no step-lit
     * lights (the desktop's 3D hero has none either), so the checklist alone shows the progress.
     */
    @param:DrawableRes val image: Int = RouterImage.White2c.res,
    /** The 3D router chosen for the start page; the gaming one when that is a 2D picture. */
    val model: Router3DModel = Router3DModel.Rezus,
)

@Immutable
data class LoadingCallbacks(
    val topBar: TopBarCallbacks = TopBarCallbacks(),
    val onCancel: () -> Unit = {},
)

/** Board M7: "the router wakes up". */
@Composable
fun LoadingScreen(
    state: LoadingUiState,
    callbacks: LoadingCallbacks,
    modifier: Modifier = Modifier,
) {
    val p = RouterPageTheme.palette
    BoardBackground(modifier = modifier.fillMaxSize(), blobs = screenBlobs(420.dp)) {
        Column(Modifier.fillMaxSize()) {
            BrowserTopBar(state.topBar, callbacks.topBar)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 70.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val wake = stringResource(R.string.sa_wake_cd, state.routerName)
                // The board's 300x210 slot. A still is inset so that its LEDs land where the
                // board's 3D router has them.
                Router3DView(
                    Modifier
                        .size(300.dp, 210.dp)
                        .semantics { contentDescription = wake },
                    model = state.model,
                    fallback = state.image,
                    fallbackModifier = Modifier.padding(top = 12.dp, bottom = 15.dp),
                )
                Text(
                    stringResource(R.string.sa_opening, state.routerName),
                    style = rpStyle(25f, ExtraBold, p.fg, tracking = -0.02f, align = TextAlign.Center),
                    modifier = Modifier.padding(top = 10.dp),
                )
                Text(
                    state.address,
                    style = rpStyle(14f, color = p.muted, ltr = true),
                    modifier = Modifier.padding(top = 4.dp),
                )
                Checklist(state.steps)
                BoardButton(
                    text = stringResource(R.string.sa_cancel),
                    onClick = callbacks.onCancel,
                    modifier = Modifier.padding(top = 16.dp, bottom = 16.dp),
                    height = 44.dp,
                    radius = 13.dp,
                    fill = chipFill(),
                    ink = p.fg,
                    line = p.glassLine,
                    fontSize = 14f,
                    weight = SemiBold,
                    padding = 19.dp,
                )
            }
        }
    }
}

@Composable
private fun Checklist(steps: List<LoadingStep>) {
    val p = RouterPageTheme.palette
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .padding(top = 22.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(glassFill())
            .border(1.dp, p.glassLine, shape)
            .padding(horizontal = 17.dp, vertical = 15.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        steps.forEach { StepRow(it) }
    }
}

@Composable
private fun StepRow(step: LoadingStep) {
    val p = RouterPageTheme.palette
    val label = when (step) {
        is LoadingStep.Find -> stringResource(R.string.sa_step_find, step.address)
        is LoadingStep.Security -> stringResource(R.string.sa_step_security, step.tlsVersion)
        is LoadingStep.SignIn -> stringResource(R.string.sa_step_sign_in, step.user)
        is LoadingStep.Page -> stringResource(R.string.sa_step_page)
    }
    Row(
        modifier = Modifier.semantics(mergeDescendants = true) { stateDescription = step.status.name },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(
                    when (step.status) {
                        StepStatus.Done -> p.okSoft
                        StepStatus.Current -> p.soft
                        StepStatus.Pending -> p.divider
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            when (step.status) {
                StepStatus.Done -> SvgIcon(BoardGlyphs.Check, 13.dp, p.ok)
                StepStatus.Current -> Spinner()
                StepStatus.Pending -> Unit
            }
        }
        Text(label, style = rpStyle(13.5f, SemiBold, if (step.status == StepStatus.Pending) p.muted else p.fg))
    }
}

@Composable
private fun Spinner() {
    val angle by rememberInfiniteTransition(label = "step").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "stepSpin",
    )
    SvgIcon(BoardGlyphs.Spinner3, 14.dp, RouterPageTheme.palette.accent, Modifier.rotate(angle))
}
