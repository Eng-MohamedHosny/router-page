package io.github.engmohamedhosny.routerpage.ui.screens.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Exact 1:1 SVG path icons extracted from the M2 design-handoff boards
 * (`Onboarding.dc.html`, `Errors.dc.html`, `Sheets.dc.html`, `Settings.dc.html`,
 * `Dialogs.dc.html`, `Loading.dc.html`).
 *
 * Kept as Compose [ImageVector]s in `ui/screens/common/` so part B stays strictly within its
 * owned paths without touching `ui/components/RpIcons.kt` or `res/drawable/ic_rp_*.xml`.
 */
object BoardIcons {
    private fun strokeIcon(
        name: String,
        pathData: String,
        strokeWidth: Float = 2f,
        autoMirror: Boolean = false,
        lineJoin: StrokeJoin = StrokeJoin.Round,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = autoMirror,
    ).apply {
        addPath(
            pathData = PathParser().parsePathString(pathData).toNodes(),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = lineJoin,
        )
    }.build()

    private fun multiStrokeIcon(
        name: String,
        paths: List<String>,
        strokeWidth: Float = 2f,
        autoMirror: Boolean = false,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = autoMirror,
    ).apply {
        paths.forEach { d ->
            addPath(
                pathData = PathParser().parsePathString(d).toNodes(),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = strokeWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()

    val BackChevron: ImageVector by lazy {
        strokeIcon("BackChevron", "M15 18l-6-6 6-6", strokeWidth = 2f, autoMirror = true)
    }

    val ChevronRight: ImageVector by lazy {
        strokeIcon("ChevronRight", "M9 6l6 6-6 6", strokeWidth = 2.2f, autoMirror = true)
    }

    val ChevronUp: ImageVector by lazy {
        strokeIcon("ChevronUp", "M6 15l6-6 6 6", strokeWidth = 2.2f)
    }

    val ChevronDown: ImageVector by lazy {
        strokeIcon("ChevronDown", "M6 9l6 6 6-6", strokeWidth = 2.2f)
    }

    val ArrowForward: ImageVector by lazy {
        strokeIcon("ArrowForward", "M5 12h14M13 6l6 6-6 6", strokeWidth = 2.2f, autoMirror = true)
    }

    val DotsVertical: ImageVector by lazy {
        ImageVector.Builder(
            name = "DotsVertical",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            listOf(5f, 12f, 19f).forEach { cy ->
                val r = 1.7f
                val circle = "M12,${cy - r}a$r,$r 0 1,0 0,${r * 2}a$r,$r 0 1,0 0,${-r * 2}z"
                addPath(
                    pathData = PathParser().parsePathString(circle).toNodes(),
                    fill = SolidColor(Color.Black),
                )
            }
        }.build()
    }

    val Close24: ImageVector by lazy {
        strokeIcon("Close24", "M6 6l12 12M18 6L6 18", strokeWidth = 2.4f)
    }

    val Close26: ImageVector by lazy {
        strokeIcon("Close26", "M6 6l12 12M18 6L6 18", strokeWidth = 2.6f)
    }

    val Close30: ImageVector by lazy {
        strokeIcon("Close30", "M6 6l12 12M18 6L6 18", strokeWidth = 3f)
    }

    val Check26: ImageVector by lazy {
        strokeIcon("Check26", "M5 12.5l4.5 4.5L19 7.5", strokeWidth = 2.6f)
    }

    val Check30: ImageVector by lazy {
        strokeIcon("Check30", "M5 12.5l4.5 4.5L19 7.5", strokeWidth = 3f)
    }

    val Wifi: ImageVector by lazy {
        strokeIcon(
            "Wifi",
            "M2 9a15 15 0 0 1 20 0M5.5 12.5a10 10 0 0 1 13 0M9 16a5 5 0 0 1 6 0M12 19.5h.01",
            strokeWidth = 1.8f,
        )
    }

    val WifiOff: ImageVector by lazy {
        strokeIcon(
            "WifiOff",
            "M2 9a15 15 0 0 1 20 0M5.5 12.5a10 10 0 0 1 13 0M9 16a5 5 0 0 1 6 0M12 19.5h.01M3 3l18 18",
            strokeWidth = 1.8f,
        )
    }

    val RouterApp: ImageVector by lazy {
        // Two signal arcs + rounded rectangle (x=4, y=15, w=16, h=6, rx=2)
        multiStrokeIcon(
            "RouterApp",
            listOf(
                "M5 9a10 10 0 0 1 14 0",
                "M8 12a6 6 0 0 1 8 0",
                "M6 15h12a2 2 0 0 1 2 2v2a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-2a2 2 0 0 1 2-2z",
            ),
            strokeWidth = 2f,
        )
    }

    val Shield20: ImageVector by lazy {
        strokeIcon("Shield20", "M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z", strokeWidth = 2f)
    }

    val Shield24: ImageVector by lazy {
        strokeIcon("Shield24", "M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z", strokeWidth = 2.4f)
    }

    val Shield18: ImageVector by lazy {
        strokeIcon("Shield18", "M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z", strokeWidth = 1.8f)
    }

    val VpnShield: ImageVector by lazy {
        strokeIcon(
            "VpnShield",
            "M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6zM9 12l2 2 4-4",
            strokeWidth = 1.8f,
        )
    }

    val Home: ImageVector by lazy {
        strokeIcon("Home", "M3 11l9-7 9 7M5 10v10h14V10", strokeWidth = 2f)
    }

    val Key: ImageVector by lazy {
        strokeIcon(
            "Key",
            "M15 7a3 3 0 1 1 0 6 3 3 0 0 1 0-6zM12.5 11.5L4 20M7 17l2 2",
            strokeWidth = 2f,
        )
    }

    val Retry: ImageVector by lazy {
        strokeIcon("Retry", "M20 12a8 8 0 1 1-2.34-5.66M20 4v5h-5", strokeWidth = 2.4f)
    }

    val Pin: ImageVector by lazy {
        strokeIcon(
            "Pin",
            "M12 21s7-6 7-11a7 7 0 1 0-14 0c0 5 7 11 7 11zM12 7.5a2.5 2.5 0 1 1 0 5 2.5 2.5 0 0 1 0-5z",
            strokeWidth = 1.8f,
        )
    }

    val WebWindow: ImageVector by lazy {
        strokeIcon("WebWindow", "M4 5h16v14H4zM4 9h16M8 13h4", strokeWidth = 1.8f)
    }

    val Gear20: ImageVector by lazy {
        strokeIcon("Gear20", GEAR_PATH, strokeWidth = 2f)
    }

    val Gear24: ImageVector by lazy {
        strokeIcon("Gear24", GEAR_PATH, strokeWidth = 2.4f)
    }

    val ArrowUp24: ImageVector by lazy {
        strokeIcon("ArrowUp24", "M12 19V5M6 11l6-6 6 6", strokeWidth = 2.4f)
    }

    val ArrowUp30: ImageVector by lazy {
        strokeIcon("ArrowUp30", "M12 19V5M6 11l6-6 6 6", strokeWidth = 3f)
    }

    val Bang30: ImageVector by lazy {
        strokeIcon("Bang30", "M12 7v6M12 16.5h.01", strokeWidth = 3f)
    }

    val Search: ImageVector by lazy {
        strokeIcon(
            "Search",
            "M11 4a7 7 0 1 1 0 14 7 7 0 0 1 0-14zM20 20l-3.5-3.5",
            strokeWidth = 2f,
        )
    }

    val SearchEmpty: ImageVector by lazy {
        strokeIcon(
            "SearchEmpty",
            "M11 4a7 7 0 1 1 0 14 7 7 0 0 1 0-14zM20 20l-3.5-3.5M8.5 11h5",
            strokeWidth = 1.8f,
        )
    }

    val Plus20: ImageVector by lazy {
        strokeIcon("Plus20", "M12 5v14M5 12h14", strokeWidth = 2f)
    }

    val Plus24: ImageVector by lazy {
        strokeIcon("Plus24", "M12 5v14M5 12h14", strokeWidth = 2.4f)
    }

    val RouterBox: ImageVector by lazy {
        // 2-antenna router icon (never a grid)
        strokeIcon(
            "RouterBox",
            "M3 13h18v7H3zM7 13V7M17 13V7M7 16.5h.01M11 16.5h.01",
            strokeWidth = 2f,
        )
    }

    val Star: ImageVector by lazy {
        strokeIcon(
            "Star",
            "M12 4l2.5 5 5.5.8-4 3.9.9 5.5L12 16.6 7.1 19.2l.9-5.5-4-3.9 5.5-.8z",
            strokeWidth = 2f,
        )
    }

    val Palette: ImageVector by lazy {
        strokeIcon(
            "Palette",
            "M12 3a9 9 0 1 0 0 18c1.5 0 2-1 2-2s-1-1.5-1-2.5S14 15 15 15h2a4 4 0 0 0 4-4c0-4.4-4-8-9-8z",
            strokeWidth = 2f,
        )
    }

    val Trash: ImageVector by lazy {
        strokeIcon(
            "Trash",
            "M5 7h14M10 7V4h4v3M7 7l1 13h8l1-13",
            strokeWidth = 2f,
        )
    }

    val Help: ImageVector by lazy {
        strokeIcon(
            "Help",
            "M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM9.5 9.5a2.5 2.5 0 1 1 3.5 2.3c-.7.3-1 .9-1 1.7M12 17h.01",
            strokeWidth = 2f,
        )
    }

    val Info: ImageVector by lazy {
        strokeIcon(
            "Info",
            "M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM12 11v6M12 7.5h.01",
            strokeWidth = 2f,
        )
    }

    val Pulse: ImageVector by lazy {
        strokeIcon("Pulse", "M3 12h4l3-7 4 14 3-7h4", strokeWidth = 2f)
    }

    val Copy: ImageVector by lazy {
        strokeIcon("Copy", "M9 9h10v10H9zM5 15V5h10", strokeWidth = 2f)
    }

    val LookHalf: ImageVector by lazy {
        strokeIcon("LookHalf", "M12 3a9 9 0 1 0 0 18V3z", strokeWidth = 2f)
    }

    val Doc: ImageVector by lazy {
        strokeIcon("Doc", "M6 3h9l4 4v14H6zM14 3v5h5", strokeWidth = 2f)
    }

    val Lock: ImageVector by lazy {
        strokeIcon("Lock", "M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 7 0", strokeWidth = 2f)
    }

    val Globe: ImageVector by lazy {
        strokeIcon(
            "Globe",
            "M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM3 12h18M12 3c3 3 3 15 0 18M12 3c-3 3-3 15 0 18",
            strokeWidth = 2f,
        )
    }

    val Globe18: ImageVector by lazy {
        strokeIcon(
            "Globe18",
            "M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM3 12h18M12 3c3 3 3 15 0 18M12 3c-3 3-3 15 0 18",
            strokeWidth = 1.8f,
        )
    }

    val Link: ImageVector by lazy {
        strokeIcon(
            "Link",
            "M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1",
            strokeWidth = 2f,
        )
    }

    val Save: ImageVector by lazy {
        strokeIcon("Save", "M12 4v11M7 10l5 5 5-5M5 20h14", strokeWidth = 2f)
    }

    private const val GEAR_PATH =
        "M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z" +
            "M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06" +
            "a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09" +
            "A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06" +
            "A1.65 1.65 0 0 0 4.6 15a1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09" +
            "A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06" +
            "A1.65 1.65 0 0 0 9 4.6a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09" +
            "a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06" +
            "A1.65 1.65 0 0 0 19.4 9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09" +
            "a1.65 1.65 0 0 0-1.51 1z"
}
