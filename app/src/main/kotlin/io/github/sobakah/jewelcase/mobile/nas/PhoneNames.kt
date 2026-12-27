package io.github.sobakah.jewelcase.mobile.nas

import java.text.Normalizer

/**
 * The NAS's files under the names the phone's storage gives them. Android changes a name it can't
 * store when it makes the file ("Who?" becomes "Who_"), and it takes "TWICE" and "Twice" for one
 * folder. Planned under the NAS's names, such files were missing on the phone at every pull, and
 * came again beside the last copy.
 */
object PhoneNames {
    /**
     * [files] with the paths they have on the phone ([RemoteFile.nasPath] keeps the NAS's). A
     * folder or file that [phone] (its paths) has in another spelling keeps the phone's. Two files
     * of one folder that would get one name: the second gets a number.
     */
    fun of(files: List<RemoteFile>, phone: Set<String>): List<RemoteFile> {
        val spelt = HashMap<String, String>()
        for (path in phone) {
            var end = path.indexOf('/')
            while (end >= 0) {
                path.substring(0, end).let { spelt.putIfAbsent(key(it), it) }
                end = path.indexOf('/', end + 1)
            }
            spelt.putIfAbsent(key(path), path)
        }
        val folders = HashMap<String, String>()
        fun folder(path: String): String = if (path.isEmpty()) {
            ""
        } else {
            folders.getOrPut(path) {
                val here = join(folder(path.substringBeforeLast('/', "")), valid(path.substringAfterLast('/')))
                spelt.getOrPut(key(here)) { here }
            }
        }
        val taken = HashSet<String>()
        // Names that stay as they are come first: they never get a number.
        val changes = { file: RemoteFile -> file.path.substringAfterLast('/').let { valid(it) != it } }
        return files.sortedWith(compareBy(changes, RemoteFile::path)).map { file ->
            val folder = folder(file.path.substringBeforeLast('/', ""))
            val name = valid(file.path.substringAfterLast('/'))
            var here = join(folder, name)
            var n = 2
            while (!taken.add(key(here))) here = join(folder, numbered(name, n++))
            file.at(spelt[key(here)] ?: here)
        }
    }

    /** Whether the phone's storage takes the two names for one. */
    fun same(a: String, b: String) = a == b || key(a) == key(b)

    /** What the phone's storage goes by for [path], whichever way the NAS or the phone writes it. */
    fun keyOf(path: String) = key(path.split('/').joinToString("/", transform = ::valid))

    /** Shared storage ignores case, and how accents are written (a letter of its own, or added to one). */
    private fun key(path: String) = Normalizer.normalize(path, Normalizer.Form.NFC).lowercase()

    private fun join(folder: String, name: String) = if (folder.isEmpty()) name else "$folder/$name"

    /** [name] as Android's `FileUtils.buildValidFatFilename` makes it, and short enough for a part file. */
    private fun valid(name: String): String {
        val valid = buildString(name.length) {
            name.forEach { append(if (it < ' ' || it == DELETE || it in FORBIDDEN) '_' else it) }
        }
        return shortened(valid, "")
    }

    private fun numbered(name: String, n: Int) = shortened(name, " ($n)")

    /** [name] with [added] before its extension, cut so that it fits. */
    private fun shortened(name: String, added: String): String {
        val dot = name.lastIndexOf('.').takeIf { it > 0 && name.length - it <= MAX_EXTENSION } ?: name.length
        val extension = name.substring(dot)
        var end = dot
        while (end > 0 && (name.substring(0, end) + added + extension).toByteArray().size > MAX_BYTES) {
            end = name.offsetByCodePoints(end, -1)
        }
        return name.substring(0, end) + added + extension
    }

    private const val FORBIDDEN = "\"*/:<>?\\|"
    private const val DELETE = '\u007F'
    private const val MAX_EXTENSION = 10

    /** A name has at most 255 bytes, the part file's with its prefix. */
    private val MAX_BYTES = 255 - SafPullTarget.PART.length
}
