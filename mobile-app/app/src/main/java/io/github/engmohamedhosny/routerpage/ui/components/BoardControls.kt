package io.github.engmohamedhosny.routerpage.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme

/**
 * A board `<button>`: fixed height, radius, optional 1 dp border (or the dark theme's inset ring)
 * and an optional icon before or after the label.
 */
@Composable
fun BoardButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 48.dp,
    radius: Dp = 14.dp,
    fill: Color = boardColors().btn,
    ink: Color = boardColors().btnFg,
    line: Color = boardColors().btnRing,
    fontSize: Float = 15f,
    weight: FontWeight = Bold,
    padding: Dp = 0.dp,
    gap: Dp = 6.dp,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(radius)
    Row(
        modifier = modifier
            .heightIn(min = height)
            .clip(shape)
            .background(fill)
            .then(if (line.alpha > 0f) Modifier.border(1.dp, line, shape) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = padding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
    ) {
        leading?.invoke()
        Text(text, style = rpStyle(fontSize, weight, ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing?.invoke()
    }
}

/** `role="switch"`: 48x28 with a 22 dp knob in forms, 44x26 with 20 dp in the sign-in dialog. */
@Composable
fun BoardSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    width: Dp = 48.dp,
    height: Dp = 28.dp,
    knob: Dp = 22.dp,
) {
    val p = RouterPageTheme.palette
    Box(
        modifier = modifier
            .size(width, height)
            .clip(CircleShape)
            .background(if (checked) p.accent else p.track)
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .semantics {
                contentDescription = label
                toggleableState = ToggleableState(checked)
            }
            .padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .size(knob)
                .cssShadow(Color(0x40000000), blur = 3.dp, offsetY = 1.dp, shape = CircleShape)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

/**
 * A board `<input>`: `field` background, 1 dp `glassLine` border (2 dp accent while focused),
 * 500 15 text with the hint at 60 %.
 */
@Composable
fun BoardTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    height: Dp = 50.dp,
    radius: Dp = 14.dp,
    ltr: Boolean = false,
    requestFocus: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailing: (@Composable () -> Unit)? = null,
) {
    val p = RouterPageTheme.palette
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focus = remember { FocusRequester() }
    if (requestFocus) LaunchedEffect(Unit) { focus.requestFocus() }
    val shape = RoundedCornerShape(radius)
    val style = rpStyle(15f, Medium, p.fg, ltr = ltr, align = TextAlign.Start)

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focus)
            .semantics { contentDescription = placeholder },
        textStyle = style,
        singleLine = true,
        interactionSource = interaction,
        cursorBrush = SolidColor(p.accent),
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        decorationBox = { inner ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = height)
                    .clip(shape)
                    .background(p.field)
                    .border(if (focused) 2.dp else 1.dp, if (focused) p.accent else p.glassLine, shape)
                    .padding(
                        start = if (focused) 16.dp else 15.dp,
                        end = if (trailing != null) 5.dp else 15.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            placeholder,
                            style = style.copy(color = p.fg.copy(alpha = 0.6f)),
                            maxLines = 1,
                            overflow = TextOverflow.Clip,
                            softWrap = false,
                        )
                    }
                    inner()
                }
                trailing?.invoke()
            }
        },
    )
}

/** The dim layer behind sheets and dialogs. Tapping it dismisses. */
@Composable
fun Scrim(onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .background(RouterPageTheme.palette.scrim)
            .pointerInput(onDismiss) { detectTapGestures(onTap = { onDismiss() }) },
    )
}

/**
 * The bottom sheet of the router menu and the sign-in question: 24 dp top corners, `dialog` fill,
 * a 1 dp top line, the 36x4 handle and `0 -20px 50px` shadow.
 */
@Composable
fun BoardSheet(
    padding: PaddingValues,
    modifier: Modifier = Modifier,
    gap: Dp = 0.dp,
    handleBottom: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = RouterPageTheme.palette
    val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .cssShadow(Color(0x400A081E), blur = 50.dp, offsetY = (-20).dp, shape = shape)
            .clip(shape)
            .background(p.dialog)
            .topEdge(p.glassLine, 24.dp)
            // taps on the sheet itself must not reach the scrim
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
            .padding(top = 1.dp)
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        Box(
            Modifier
                .align(Alignment.CenterHorizontally)
                .padding(bottom = handleBottom)
                .size(36.dp, 4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(p.track),
        )
        content()
    }
}

/** CSS `border-top: 1px` on a box with rounded top corners. */
private fun Modifier.topEdge(color: Color, radius: Dp): Modifier = drawWithContent {
    drawContent()
    val half = 0.5.dp.toPx()
    val r = radius.toPx()
    val path = Path().apply {
        moveTo(half, r)
        arcTo(Rect(half, half, 2 * r - half, 2 * r - half), 180f, 90f, false)
        lineTo(size.width - r, half)
        arcTo(Rect(size.width - 2 * r + half, half, size.width - half, 2 * r - half), 270f, 90f, false)
    }
    drawPath(path, color, style = Stroke(1.dp.toPx()))
}

/**
 * A toast of board M7: at least 48 dp, 14 dp radius, an 8 dp status dot, one line of 13.5 text and
 * an optional text action.
 */
@Composable
fun BoardToast(
    text: String,
    dot: Color,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) {
    val p = RouterPageTheme.palette
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .cssShadow(Color(0x2E0A1428), blur = 40.dp, offsetY = 16.dp, shape = shape)
            .clip(shape)
            .background(p.dialog)
            .border(1.dp, p.glassLine, shape)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .heightIn(min = 48.dp)
            .padding(horizontal = 15.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Text(
            text,
            style = rpStyle(13.5f, SemiBold, p.fg),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null) {
            Box(
                Modifier
                    .heightIn(min = 36.dp)
                    .widthIn(min = 36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClick = onAction)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(actionLabel, style = rpStyle(13.5f, Bold, p.accent), maxLines = 1)
            }
        }
    }
}

/** An 11 dp uppercase form label (`.08em`). */
@Composable
fun FieldLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = rpStyle(11f, Bold, RouterPageTheme.palette.muted, tracking = 0.08f),
        modifier = modifier,
    )
}
