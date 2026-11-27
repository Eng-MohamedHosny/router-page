package io.github.engmohamedhosny.routerpage.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode

/**
 * Dot tone for [ToastPill].
 */
enum class ToastTone {
    Ok,
    Bad,
    Warn,
    Info,
}

/**
 * Floating status toast pill matching desktop `.toast` (`Flow.dc.html` line 354 & `HANDOFF.md` §5):
 * 14dp radius `dialog` surface, 1dp `glassLine` border, soft shadow, 8dp status dot, and 14sp
 * SemiBold label.
 */
@Composable
fun ToastPill(
    message: String,
    modifier: Modifier = Modifier,
    tone: ToastTone = ToastTone.Ok,
) {
    val palette = RouterPageTheme.palette
    val shape = RouterPageTheme.shapes.toast
    val dotColor = when (tone) {
        ToastTone.Ok -> palette.ok
        ToastTone.Bad -> palette.bad
        ToastTone.Warn -> palette.warn
        ToastTone.Info -> palette.accent
    }

    Row(
        modifier = modifier
            .semantics { liveRegion = LiveRegionMode.Polite }
            .shadow(
                elevation = 12.dp,
                shape = shape,
                clip = false,
                ambientColor = palette.cardShadow,
                spotColor = palette.cardShadow,
            )
            .clip(shape)
            .background(palette.dialog)
            .border(1.dp, palette.glassLine, shape)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = palette.fg,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ToastPillPreviewContent(
    okText: String = "Home router answered in 3 ms",
    badText: String = "Wrong username or password",
) {
    GlassBackground(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ToastPill(message = okText, tone = ToastTone.Ok)
            ToastPill(message = badText, tone = ToastTone.Bad)
        }
    }
}

@Preview(name = "ToastPill Light", widthDp = 360, showBackground = true)
@Composable
private fun ToastPillLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) { ToastPillPreviewContent() }
}

@Preview(name = "ToastPill Dark", widthDp = 360, showBackground = true)
@Composable
private fun ToastPillDarkPreview() {
    RouterPageTheme(mode = ThemeMode.Dark, isLowRamOverride = false) { ToastPillPreviewContent() }
}

@Preview(name = "ToastPill RTL", widthDp = 360, showBackground = true)
@Composable
private fun ToastPillRtlPreview() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
            ToastPillPreviewContent(
                okText = "تم تسجيل الدخول تلقائيًا",
                badText = "كلمة المرور غير صحيحة",
            )
        }
    }
}
