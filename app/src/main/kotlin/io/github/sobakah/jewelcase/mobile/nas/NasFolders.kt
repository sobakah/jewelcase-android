package io.github.sobakah.jewelcase.mobile.nas

import io.github.sobakah.jewelcase.mobile.sync.SyncFile
import io.github.sobakah.jewelcase.mobile.sync.SyncFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The NAS's music folder for the pull. */
class NasLibrary(private val dav: WebDav, private val folder: String) : RemoteLibrary {
    override fun files(excluded: ExcludedFolders): List<RemoteFile> =
        dav.walk(folder, excluded).map { RemoteFile(it.path, it.size, it.modified) }

    override fun open(file: RemoteFile, from: Long): RemoteLibrary.Opened {
        val download = dav.download("$folder/${file.nasPath}", from, file.modified)
        return RemoteLibrary.Opened(download.stream, download.partial) { download.close() }
    }
}

/**
 * The sync files in a folder on the NAS (docs/SYNC.md, *Through the NAS*): read with `GET`,
 * written to `<name>.tmp` and moved into place, so the desktop never reads half a file.
 */
class NasSyncFolder(private val dav: WebDav, private val folder: String) : SyncFolder {
    private fun syncFiles() = dav.list(folder).filter {
        !it.folder && it.path.startsWith(SyncFile.PREFIX) && it.path.endsWith(SyncFile.SUFFIX)
    }

    override suspend fun files(own: String): Map<String, String> = withContext(Dispatchers.IO) {
        syncFiles().filter { it.path != own }.associate { it.path to dav.readText("$folder/${it.path}") }
    }

    override suspend fun write(name: String, text: String) = withContext(Dispatchers.IO) {
        dav.put("$folder/$name.tmp", text.toByteArray())
        dav.move("$folder/$name.tmp", "$folder/$name")
    }

    override suspend fun dates(): Map<String, Long> = withContext(Dispatchers.IO) {
        syncFiles().associate { it.path to it.modified }
    }
}
