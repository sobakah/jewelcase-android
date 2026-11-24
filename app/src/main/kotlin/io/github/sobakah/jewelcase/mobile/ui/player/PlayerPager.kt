package io.github.sobakah.jewelcase.mobile.ui.player

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerScope
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * The full player's pages (the details, the cover, the lyrics): the pager's own physics, and a
 * slow swipe turns the page once it has gone a fifth of the width (the owner's wish: half was
 * too far, and the hand-made swipe before could stop halfway).
 */
@Composable
fun PlayerPager(state: PagerState, modifier: Modifier = Modifier, content: @Composable PagerScope.(page: Int) -> Unit) {
    HorizontalPager(
        state = state,
        modifier = modifier,
        flingBehavior = PagerDefaults.flingBehavior(state, snapPositionalThreshold = SNAP_THRESHOLD),
        key = { it },
        pageContent = content
    )
}

/** How far a slow swipe has to take a page to turn it, of the page's width. */
const val SNAP_THRESHOLD = 0.2f
