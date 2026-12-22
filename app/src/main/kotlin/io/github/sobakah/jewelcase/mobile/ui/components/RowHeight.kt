package io.github.sobakah.jewelcase.mobile.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The height of a row with [lines] of text one below the other: [least], or what they take with large text. */
@Composable
fun rowHeight(least: Dp, vararg lines: TextStyle): Dp = with(LocalDensity.current) {
    // The line grows as its letters do; Android scales larger sizes less, so not by its own size.
    lines.fold(8.dp) { height, line ->
        height + line.fontSize.toDp() * (line.lineHeight.value / line.fontSize.value)
    }.coerceAtLeast(least)
}
