package io.github.sobakah.jewelcase.mobile.nas

/** A file in the NAS's music folder. */
data class RemoteFile(val path: String, val size: Long, val modified: Long)

/** A file in the phone's music folder. */
data class LocalFile(val path: String, val size: Long, val modified: Long)

/** What the pull wrote: the NAS's size and date of the file then. */
data class Pulled(val size: Long, val modified: Long)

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
    /** Pulled once, gone from the NAS since, still on the phone: deleted only when asked. */
    val gone: List<String>,
    /** Pulled once, gone from the NAS and the phone: only the record goes. */
    val forget: List<String>,
    val upToDate: Int
) {
    val bytes: Long get() = download.sumOf { it.size }
    val nothingToDo: Boolean get() = download.isEmpty() && adopt.isEmpty() && forget.isEmpty()

    companion object {
        fun of(remote: List<RemoteFile>, local: Map<String, LocalFile>, pulled: Map<String, Pulled>): PullPlan {
            val download = mutableListOf<RemoteFile>()
            val adopt = mutableListOf<RemoteFile>()
            var upToDate = 0
            for (file in remote) {
                val here = local[file.path]
                val record = pulled[file.path]
                when {
                    here != null && record != null && record == Pulled(file.size, file.modified) &&
                        here.size == file.size -> upToDate++

                    here != null && record == null && here.size == file.size && here.modified >= file.modified ->
                        adopt += file

                    else -> download += file
                }
            }
            val onNas = remote.mapTo(HashSet()) { it.path }
            val (gone, forget) = pulled.keys.filter { it !in onNas }.sorted().partition { it in local }
            return PullPlan(download, adopt, gone, forget, upToDate)
        }
    }
}
