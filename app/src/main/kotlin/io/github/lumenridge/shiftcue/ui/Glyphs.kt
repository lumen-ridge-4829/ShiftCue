package io.github.lumenridge.shiftcue.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

// Keep only the few extra glyphs needed alongside material-icons-core.
private fun glyph(name: String, path: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(PathParser().parsePathString(path).toNodes(), fill = SolidColor(Color.Black))
        .build()

internal val ClockIcon = glyph("Clock", "M12 2a10 10 0 1 0 0 20a10 10 0 1 0 0-20 M12 4a8 8 0 1 1 0 16a8 8 0 1 1 0-16 M11 6h2v5.5l4 2.5-1 1.7-5-3.2Z")
internal val PulseIcon = glyph("Pulse", "M4 3h16a2 2 0 0 1 2 2v5h-2V5H4v5H2V5a2 2 0 0 1 2-2 M2 16h2v3h16v-3h2v3a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2Z M1 12h6l3-6 4 9 2-3h7v2h-6l-3.4 5-3.8-8.5L8.2 14H1Z")
internal val AppsIcon = glyph("Applications", "M3 3h8v8H3Z M13 3h8v8h-8Z M3 13h8v8H3Z M13 13h8v8h-8Z")
internal val MinusIcon = glyph("Minus", "M4 11h16v2H4Z")

internal val LanguageIcon: ImageVector = ImageVector.Builder("Language", 24.dp, 24.dp, 24f, 24f)
    .addPath(
        PathParser().parsePathString(
            "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18Z " +
                "M12 3a4 9 0 1 0 0 18a4 9 0 1 0 0-18Z M3 12h18",
        ).toNodes(),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.7f,
    )
    .build()
