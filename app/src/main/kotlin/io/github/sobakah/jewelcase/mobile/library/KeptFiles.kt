package io.github.sobakah.jewelcase.mobile.library

import java.io.File

/**
 * A cache folder's entries for *Kept on This Phone*: its files grouped by the name before the
 * first dot (Coil's disk cache keeps an entry as `<hash>.0` and `<hash>.1`; a cover copy is one
 * file), an entry as old as its newest file. Journals and files still being written are left
 * alone. Coil drops an entry whose files went (its snapshot checks they exist), so deleting
 * them is safe while it runs.
 */
class KeptFiles(private val folder: () -> File?) {
    fun amount(before: Long = Long.MAX_VALUE): KeptAmount = entries(before).let { entries ->
        KeptAmount(entries.size, entries.sumOf { files -> files.sumOf(File::length) })
    }

    fun clear(before: Long = Long.MAX_VALUE) = entries(before).forEach { files -> files.forEach(File::delete) }

    private fun entries(before: Long): List<List<File>> = folder()?.listFiles().orEmpty()
        .filter {
            it.isFile && !it.name.startsWith("journal") && !it.name.endsWith(".tmp") && !it.name.endsWith(".part")
        }
        .groupBy { it.name.substringBefore('.') }
        .values
        .filter { files -> files.maxOf(File::lastModified) < before }
}
