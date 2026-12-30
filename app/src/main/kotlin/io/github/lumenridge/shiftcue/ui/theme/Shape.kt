package io.github.lumenridge.shiftcue.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

internal val ShiftCueShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

val ShiftCueDialogShape = RoundedCornerShape(28.dp)

object ShiftCueSpacing {
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 20.dp
    val xl = 24.dp
    val xxl = 32.dp

    val screenHorizontalPadding = md
    val expandedScreenHorizontalPadding = xl
    val cardPadding = md
    val heroCardPadding = lg
    val sectionGap = md
    val cardStackGap = sm
    val bottomListClearance = xl
}
