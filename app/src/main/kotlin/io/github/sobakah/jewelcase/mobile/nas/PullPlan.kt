package io.github.sobakah.jewelcase.mobile.nas

import kotlin.math.abs

/** A file in the NAS's music folder; [path] is the one it has, or gets, on the phone ([PhoneNames]). */
data class RemoteFile(val path: String, val size: Long, val modified: Long) {
    /** Where the NAS has it. Not compared: the record and the answers go by the phone's path. */
    var nasPath: String = path
        private set

    /** The same file, at [phonePath] on the phone. */
    fun at(phonePath: String) = RemoteFile(phonePath, size, modified).also { it.nasPath = nasPath }
}

/** A file in the phone's music folder. */
data class LocalFile(val path: String, val size: Long, val modified: Long)

/**
 * What the pull wrote: the NAS's size and date of the file then, and the date the phone gave the
 * copy ([here]; null in older records, which can't tell whether the copy is still as it was).
 */
data class Pulled(val size: Long, val modified: Long, val here: Long? = null) {
    fun isOf(file: RemoteFile) = size == file.size && modified == file.modified

    /** [file] is the copy as the pull wrote it: not another file put there, nor changed since. */
    fun wrote(file: LocalFile) = here != null && size == file.size && abs(here - file.modified) <= DATE_SLACK_MS

    private companion object {
        /** SD cards keep dates to two seconds. */
        const val DATE_SLACK_MS = 2_000L
    }
}

/** A file the NAS has too, but another one: [here] isn't the pull's own copy. */
data class Differing(val nas: RemoteFile, val here: LocalFile)

/**
 * The user's answer about a [Differing] file. *Replace* holds for exactly the two files asked
 * about, *keep* until the NAS's file changes.
 */
data class Answer(val replace: Boolean, val about: Differing) {
    fun replaces(nas: RemoteFile, here: LocalFile) = replace && about == Differing(nas, here)

    fun keeps(nas: RemoteFile) = !replace && about.nas == nas
}

/**
 * What a pull does (DESIGN.md §4.4), worked out before it starts, so the space can be checked
 * and nothing is written when there isn't enough.
 */
data class PullPlan(
    /** New on the NAS, changed there since the last pull, or missing on the phone. */
    val download: List<RemoteFile>,
    /**
     * On the phone already but not from a pull (copied by hand), with the NAS's size and no
     * older than the NAS's file: counted as pulled, not downloaded again.
     */
    val adopt: List<RemoteFile>,
    /** Gone from the NAS, and still on the phone as the pull wrote it: deleted only when asked. */
    val gone: List<String>,
    /** Pulled once, gone from the NAS, and on the phone gone too or the user's now: only the record goes. */
    val forget: List<String>,
    val upToDate: Int,
    /** The user's own files a download would replace: left alone until the user has answered. */
    val differ: List<Differing> = emptyList(),
    /** The user's own files that stay, as the user answered. */
    val kept: Int = 0,
    /** The phone's files by path, as they were when planning: a download replaces no other. */
    val local: Map<String, LocalFile> = emptyMap()
) {
    val bytes: Long get() = download.sumOf { it.size }

    /** The plan once the user has answered about [differ]. */
    fun answered(replace: Boolean): PullPlan = if (replace) {
        copy(download = download + differ.map { it.nas }, differ = emptyList())
    } else {
        copy(kept = kept + differ.size, differ = emptyList())
    }

    companion object {
        fun of(
            remote: List<RemoteFile>,
            local: Map<String, LocalFile>,
            pulled: Map<String, Pulled>,
            answers: Map<String, Answer> = emptyMap()
        ): PullPlan {
            val download = mutableListOf<RemoteFile>()
            val adopt = mutableListOf<RemoteFile>()
            val differ = mutableListOf<Differing>()
            var upToDate = 0
            var kept = 0
            for (file in remote) {
                val here = local[file.path]
                val record = pulled[file.path]
                val answer = answers[file.path]
                when {
                    here == null -> download += file

                    record != null && record.isOf(file) && here.size == file.size -> upToDate++

                    // Before the dates: the file kept may look like a copy once it's edited.
                    answer != null && answer.keeps(file) -> kept++

                    record == null && here.size == file.size && here.modified >= file.modified -> adopt += file

                    record != null && record.wrote(here) -> download += file

                    answer != null && answer.replaces(file, here) -> download += file

                    else -> differ += Differing(file, here)
                }
            }
            val onNas = remote.mapTo(HashSet()) { it.path }
            val (gone, forget) = pulled.keys.filter { it !in onNas }.sorted()
                .partition { path -> local[path]?.let { pulled.getValue(path).wrote(it) } == true }
            return PullPlan(download, adopt, gone, forget, upToDate, differ, kept, local)
        }
    }
}
