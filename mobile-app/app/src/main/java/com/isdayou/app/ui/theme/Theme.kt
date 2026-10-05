package com.isdayou.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val IsdaYouShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

/** The IsdaYou theme. Always our palette: dynamic colour (Material You) is deliberately not used. */
@Composable
fun IsdaYouTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = IsdaYouColors,
        typography = IsdaYouTypography,
        shapes = IsdaYouShapes,
        content = content,
    )
}
