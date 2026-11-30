package com.hos.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

// Lucide-style stroke icons, same treatment as dhikr's NavIcons.kt:
// 24x24 viewport, 2.75 stroke, round caps/joins, tinted by Icon().
internal fun strokeIcon(name: String, pathData: String, stroke: Float = 2.75f): ImageVector = ImageVector.Builder(
    name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
).apply {
    addPath(
        pathData = addPathNodes(pathData), fill = null, stroke = SolidColor(Color.Black),
        strokeLineWidth = stroke, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    )
}.build()

object HosIcons {
    val Home by lazy { strokeIcon("Home", "M4 11l8-7 8 7v9a1 1 0 0 1-1 1h-4v-6H9v6H5a1 1 0 0 1-1-1z") }
    val Wallet by lazy {
        strokeIcon("Wallet", "M19 7V5a1 1 0 0 0-1-1H5a2 2 0 0 0 0 4h15a1 1 0 0 1 1 1v4h-3a2 2 0 0 0 0 4h3a1 1 0 0 0 1-1v-2M3 6v12a2 2 0 0 0 2 2h15a1 1 0 0 0 1-1v-3")
    }
    val Habits by lazy {
        strokeIcon("Habits", "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18M12 7a5 5 0 1 0 0 10 5 5 0 0 0 0-10M12 11a1 1 0 1 0 0 2 1 1 0 0 0 0-2")
    }
    val Tasks by lazy { strokeIcon("Tasks", "M3 6l1.5 1.5L7 5M3 12l1.5 1.5L7 11M3 18l1.5 1.5L7 17M11 6h10M11 12h10M11 18h10") }
    val Settings by lazy {
        strokeIcon(
            "Settings",
            "M12 15.2a3.2 3.2 0 1 0 0-6.4 3.2 3.2 0 0 0 0 6.4" +
                "M19.5 14.4a1.7 1.7 0 0 0 .3 1.9 1.9 1.9 0 1 1-2.7 2.7 1.7 1.7 0 0 0-2.9 1.2 " +
                "1.9 1.9 0 1 1-3.8 0 1.7 1.7 0 0 0-2.9-1.2 1.9 1.9 0 1 1-2.7-2.7 1.7 1.7 0 0 0-1.2-2.9 " +
                "1.9 1.9 0 1 1 0-3.8 1.7 1.7 0 0 0 1.2-2.9 1.9 1.9 0 1 1 2.7-2.7 1.7 1.7 0 0 0 2.9-1.2 " +
                "1.9 1.9 0 1 1 3.8 0 1.7 1.7 0 0 0 2.9 1.2 1.9 1.9 0 1 1 2.7 2.7 1.7 1.7 0 0 0 1.2 2.9 " +
                "1.9 1.9 0 1 1 0 3.8 1.7 1.7 0 0 0-1.5 1.1",
        )
    }
    val Eye by lazy { strokeIcon("Eye", "M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12zM12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6") }
    val EyeOff by lazy { strokeIcon("EyeOff", "M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12zM4 4l16 16") }
    val Share by lazy { strokeIcon("Share", "M18 8a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM6 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM18 22a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM8.6 13.5l6.8 4M15.4 6.5l-6.8 4") }
    val Upload by lazy { strokeIcon("Upload", "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4M17 8l-5-5-5 5M12 3v12") }
    val Plus by lazy { strokeIcon("Plus", "M12 5v14M5 12h14") }
    val Minus by lazy { strokeIcon("Minus", "M5 12h14") }
    val Check by lazy { strokeIcon("Check", "M5 12.5l4.5 4.5L19 7.5") }
    val Back by lazy { strokeIcon("Back", "M15 5l-7 7 7 7") }
    val ChevronLeft by lazy { strokeIcon("ChevronLeft", "M15 6l-6 6 6 6") }
    val ChevronUp by lazy { strokeIcon("ChevronUp", "M6 15l6-6 6 6") }
    val ChevronDown by lazy { strokeIcon("ChevronDown", "M6 9l6 6 6-6") }
    val ChevronRight by lazy { strokeIcon("ChevronRight", "M9 6l6 6-6 6") }
    val Trash by lazy { strokeIcon("Trash", "M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3") }
    val Flag by lazy { strokeIcon("Flag", "M5 21V4M5 4h12l-2 4 2 4H5") }
    val Bell by lazy { strokeIcon("Bell", "M6 16V11a6 6 0 0 1 12 0v5l2 2H4zM10 21h4") }
    val Repeat by lazy { strokeIcon("Repeat", "M17 2l4 4-4 4M3 11V9a3 3 0 0 1 3-3h15M7 22l-4-4 4-4M21 13v2a3 3 0 0 1-3 3H3") }
    val Mic by lazy { strokeIcon("Mic", "M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3M5 11a7 7 0 0 0 14 0M12 18v3M8 21h8") }
    val Search by lazy { strokeIcon("Search", "M11 4a7 7 0 1 0 0 14 7 7 0 0 0 0-14M20 20l-3.5-3.5") }
    val Target by lazy { strokeIcon("Target", "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8") }
    val Tag by lazy { strokeIcon("Tag", "M3 12V4h8l10 10-8 8zM7.5 8.5h.01") }
    val Calendar by lazy { strokeIcon("Calendar", "M4 6h16v15H4zM4 10h16M8 3v4M16 3v4") }
    val Sort by lazy { strokeIcon("Sort", "M7 4v16M3 8l4-4 4 4M17 20V4M21 16l-4 4-4-4") }
    val Chart by lazy { strokeIcon("Chart", "M4 20h16M7 20v-6M12 20v-11M17 20v-4") }
    val Close by lazy { strokeIcon("Close", "M6 6l12 12M18 6L6 18") }
    val Backspace by lazy { strokeIcon("Backspace", "M9 5h11v14H9l-6-7zM12 9l5 6M17 9l-5 6") }
    val Swap by lazy { strokeIcon("Swap", "M7 4L3 8l4 4M3 8h14M17 20l4-4-4-4M21 16H7") }
    val Archive by lazy { strokeIcon("Archive", "M3 4h18v4H3zM5 8v12h14V8M10 12h4") }
    val Star by lazy { strokeIcon("Star", "M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1-4.4-4.3 6.1-.9z") }
    val Edit by lazy { strokeIcon("Edit", "M4 20h4L19 9l-4-4L4 16zM13.5 6.5l4 4") }
    val More by lazy { strokeIcon("More", "M12 5h.01M12 12h.01M12 19h.01", stroke = 3.5f) }
    val Grid by lazy { strokeIcon("Grid", "M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z") }
}
