package io.github.sobakah.jewelcase.mobile.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** A tab's back stack when pages are opened twice, or close late. */
class PageStackTest {
    private val removed = PageKey.PlaylistPage("removed")
    private val album = PageKey.AlbumPage("a")

    @Test
    fun aSecondTapDoesntOpenThePageAgain() {
        val stack = mutableListOf<PageKey>(PageKey.Home)
        stack.open(album)
        stack.open(album)
        assertEquals(listOf(PageKey.Home, album), stack)
    }

    @Test
    fun aPageThatClosesLateGoesItselfAndNotTheOneOpenedSince() {
        val stack = mutableListOf(PageKey.PlaylistsHome, removed, album)
        stack.close(removed)
        assertEquals(listOf(PageKey.PlaylistsHome, album), stack)
    }

    @Test
    fun aPageClosedAlreadyTakesNoOtherWithIt() {
        val stack = mutableListOf<PageKey>(PageKey.PlaylistsHome)
        stack.close(removed)
        stack.close(PageKey.PlaylistsHome)
        assertEquals(listOf<PageKey>(PageKey.PlaylistsHome), stack)
    }
}
