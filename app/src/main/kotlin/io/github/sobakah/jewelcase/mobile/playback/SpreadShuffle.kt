package io.github.sobakah.jewelcase.mobile.playback

import kotlin.random.Random

/** A song's artist and album for spreading a shuffle (compared as given; null: unknown). */
data class SpreadKey(val artist: String?, val album: String?)

/**
 * A shuffle that feels random: an artist's songs spread over the whole list instead of falling
 * together, and within an artist, an album's songs spread over that artist's turns (the owner,
 * 2026-11-26; the idea of Spotify's shuffle of 2014). Each group of n gets the places
 * `offset + i / n` along the list, `offset` random below `1 / n`, each moved a little at random
 * (a tenth of the gap either way), and the list is sorted by place. A song of unknown artist
 * (or album) is a group of its own, so it lands anywhere. With [after] (the song playing
 * before the list), the first song isn't by its artist when another can lead. Jewelcase has the
 * same in `core/src/spread.rs`: change both together.
 */
internal fun <E> spreadShuffle(items: List<E>, keyOf: (E) -> SpreadKey, random: Random, after: E? = null): List<E> {
    if (items.size < 2) return items.toList()
    val byArtist = groups(items) { keyOf(it).artist }
    // Within each artist, its albums spread over its turns; within an album, at random.
    val artistOrders = byArtist.map { songs ->
        spread(groups(songs) { keyOf(it).album }.map { it.shuffled(random) }, random)
    }
    val order = spread(artistOrders, random).toMutableList()
    val lastArtist = after?.let { keyOf(it).artist } ?: return order
    if (keyOf(order.first()).artist == lastArtist) {
        val other = order.indexOfFirst { keyOf(it).artist != lastArtist }
        if (other > 0) order.add(0, order.removeAt(other))
    }
    return order
}

/** [items] by [key] in first-seen order; a null key is a group of its own. */
private fun <E> groups(items: List<E>, key: (E) -> String?): List<List<E>> {
    val grouped = linkedMapOf<Any, MutableList<E>>()
    for (item in items) grouped.getOrPut(key(item) ?: Any()) { mutableListOf() } += item
    return grouped.values.toList()
}

/** The groups' items merged, each group's in its order, spread evenly over the list. */
private fun <E> spread(groups: List<List<E>>, random: Random): List<E> {
    val placed = mutableListOf<Pair<Double, E>>()
    for (group in groups) {
        val gap = 1.0 / group.size
        val offset = random.nextDouble() * gap
        group.forEachIndexed { i, item ->
            val jitter = (random.nextDouble() - 0.5) * JITTER * gap
            placed += (offset + i * gap + jitter) to item
        }
    }
    return placed.sortedBy { it.first }.map { it.second }
}

/** How far a place moves at random, as a share of its group's gap (both ways together). */
private const val JITTER = 0.2
