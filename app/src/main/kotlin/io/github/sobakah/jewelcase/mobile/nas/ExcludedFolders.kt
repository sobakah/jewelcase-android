package io.github.sobakah.jewelcase.mobile.nas

/**
 * The folders left out of the pull, by their paths in the NAS's music folder as the NAS spells
 * them. Compared as the phone's storage takes the names ([PhoneNames]), so a path from the
 * pull's record, which has the phone's spelling, is found in them too.
 */
class ExcludedFolders(paths: Collection<String> = emptySet()) {
    private val keys = paths.map(PhoneNames::keyOf)

    /** [path] is one of them, or lies in one. */
    fun has(path: String): Boolean {
        if (keys.isEmpty()) return false
        val key = PhoneNames.keyOf(path)
        return keys.any { key == it || key.startsWith("$it/") }
    }

    /** Whether one of them lies in the folder [path] (which isn't one itself). */
    fun someIn(path: String): Boolean = PhoneNames.keyOf(path).let { key -> keys.any { it.startsWith("$key/") } }

    companion object {
        /** [paths] with the folder [path] left out, or pulled again. Folders in it no longer count by themselves. */
        fun change(paths: Set<String>, path: String, excluded: Boolean): Set<String> {
            val folder = ExcludedFolders(listOf(path))
            val others = paths.filterNotTo(LinkedHashSet()) { folder.has(it) }
            return if (excluded) others + path else others
        }
    }
}
