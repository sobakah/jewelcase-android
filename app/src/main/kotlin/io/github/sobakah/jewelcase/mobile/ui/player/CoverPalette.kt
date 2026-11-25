package io.github.sobakah.jewelcase.mobile.ui.player

/**
 * A cover's main colours (ARGB), the most common first, at most [MAX_COLOURS]: for the pages'
 * sheen (`DiscSheen`), which mixes them into its light (the owner, 2026-11-25: covers mostly
 * white, black or grey showed only a rainbow, as their colour scheme has no hue to speak of).
 * Pixels go into buckets: greys by lightness, colours by hue and lightness; a bucket's colour
 * is its pixels' average, and one with less than [MIN_SHARE] of the picture isn't counted.
 * Plain arithmetic, no Android classes: tested on the JVM.
 */
fun coverPalette(pixels: IntArray): List<Int> {
    class Bucket {
        var count = 0
        var r = 0L
        var g = 0L
        var b = 0L
    }
    val buckets = HashMap<Int, Bucket>()
    var counted = 0
    for (pixel in pixels) {
        if ((pixel ushr 24) < OPAQUE) continue
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val value = max / 255f
        val saturation = if (max == 0) 0f else (max - min) / max.toFloat()
        val key = if (saturation < GREY_SATURATION || value < DARK) {
            // Greys: dark, middle, light.
            -1 - minOf((value * GREYS).toInt(), GREYS - 1)
        } else {
            val hue = hue(r, g, b, max, min)
            (hue / HUE_STEP).toInt().coerceIn(0, HUES - 1) * 2 + if (value < LIGHT) 0 else 1
        }
        val bucket = buckets.getOrPut(key) { Bucket() }
        bucket.count++
        bucket.r += r
        bucket.g += g
        bucket.b += b
        counted++
    }
    if (counted == 0) return emptyList()
    return buckets.values
        .filter { it.count >= counted * MIN_SHARE }
        .sortedByDescending { it.count }
        .take(MAX_COLOURS)
        .map { bucket ->
            val r = (bucket.r / bucket.count).toInt()
            val g = (bucket.g / bucket.count).toInt()
            val b = (bucket.b / bucket.count).toInt()
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
}

/** The hue of an RGB colour, 0 to 360. */
private fun hue(r: Int, g: Int, b: Int, max: Int, min: Int): Float {
    val delta = (max - min).toFloat()
    if (delta == 0f) return 0f
    val h = when (max) {
        r -> ((g - b) / delta).mod(6f)
        g -> (b - r) / delta + 2
        else -> (r - g) / delta + 4
    }
    return h * 60
}

const val MAX_COLOURS = 4
private const val OPAQUE = 128
private const val GREY_SATURATION = 0.18f
private const val DARK = 0.12f
private const val LIGHT = 0.6f
private const val GREYS = 3
private const val HUES = 12
private const val HUE_STEP = 360f / HUES
private const val MIN_SHARE = 0.04f
