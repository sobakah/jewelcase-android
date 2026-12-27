package io.github.sobakah.jewelcase.mobile.ui.components

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay

/**
 * Material's shape-morphing loading indicator, shown only once loading has taken 0.4 s
 * (Jewelcase's rule against flicker, DESIGN.md §7.4). `LoadingIndicator` is still
 * `ExperimentalMaterial3ExpressiveApi` in Material3 1.5.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DelayedLoadingIndicator(modifier: Modifier = Modifier) {
    if (lasting(true)) LoadingIndicator(modifier)
}

/** Whether [waiting] has gone on for 0.4 s: what waits only a moment isn't shown as waiting. */
@Composable
fun lasting(waiting: Boolean): Boolean {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(waiting) {
        if (waiting) delay(SHOW_AFTER_MS)
        shown = waiting
    }
    return shown && waiting
}

private const val SHOW_AFTER_MS = 400L
