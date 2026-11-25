package io.github.sobakah.jewelcase.mobile.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** A cover's main colours for the sheen: greys count too (a white, black or grey cover). */
class CoverPaletteTest {
    private fun pixels(vararg parts: Pair<Int, Int>) =
        parts.flatMap { (colour, count) -> List(count) { colour } }.toIntArray()

    @Test
    fun theMostCommonColoursFirst() {
        val red = 0xFFD02020.toInt()
        val blue = 0xFF2040C0.toInt()
        assertEquals(listOf(blue, red), coverPalette(pixels(red to 30, blue to 70)))
    }

    @Test
    fun aGreyCoverHasGreys() {
        val white = 0xFFF0F0F0.toInt()
        val black = 0xFF101010.toInt()
        assertEquals(listOf(white, black), coverPalette(pixels(white to 80, black to 20)))
    }

    @Test
    fun specksDontCountAndClearPixelsArentSeen() {
        val grey = 0xFF808080.toInt()
        val speck = 0xFF00FF00.toInt()
        assertEquals(listOf(grey), coverPalette(pixels(grey to 99, speck to 1, 0x00FF0000 to 50)))
        assertEquals(emptyList<Int>(), coverPalette(IntArray(0)))
    }
}
