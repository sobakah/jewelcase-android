package io.github.sobakah.jewelcase.mobile.sync

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.WordedException
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistDeletedEntity
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.MatchDecisionEntity
import io.github.sobakah.jewelcase.mobile.library.db.MbIsrcEntity
import io.github.sobakah.jewelcase.mobile.library.db.MbReleaseEntity
import io.github.sobakah.jewelcase.mobile.library.db.OnlineLyricsEntity
import io.github.sobakah.jewelcase.mobile.library.db.PlayLogEntity
import io.github.sobakah.jewelcase.mobile.settings.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** The sync's store on Room. */
class RoomSyncStore(private val db: LibraryDatabase, private val settings: Settings) : SyncStore {
    private val spotify = db.spotifyDao()
    private val library = db.dao()
    private val stats = db.statsDao()
    private val playlists = db.localPlaylistDao()

    override suspend fun decisions() = spotify.allDecisions()
    override suspend fun forgotten() = spotify.allForgotten()
    override suspend fun setDecision(decision: MatchDecisionEntity) = spotify.setDecision(decision)
    override suspend fun clearDecision(uri: String, at: Long) = spotify.clearDecision(uri, at)

    override suspend fun tracksById(ids: List<Long>) = library.tracksById(ids)
    override suspend fun trackByPath(path: String) = library.trackByPath(path)
    override suspend fun tracksByIsrc(isrc: String) = library.tracksByIsrc(isrc)
    override suspend fun tracksNamed(title: String, artist: String) = library.tracksNamed(title, artist)
    override suspend fun spotifyLength(uri: String) = stats.spotifyLength(uri)

    override suspend fun releases() = spotify.allReleases()
    override suspend fun isrcs() = spotify.allIsrcs()
    override suspend fun saveRelease(release: MbReleaseEntity, isrcs: List<MbIsrcEntity>) =
        spotify.saveRelease(release, isrcs)

    override suspend fun lyrics() = spotify.allOnlineLyrics()
    override suspend fun saveLyrics(lyrics: OnlineLyricsEntity) = spotify.saveOnlineLyrics(lyrics)

    override suspend fun ownPlays() = stats.ownPlays()
    override suspend fun remotePlayIds() = stats.remoteIds().toSet()
    override suspend fun skippedPlayIds() = stats.skippedIds().toSet()
    override suspend fun addPlays(plays: List<PlayLogEntity>) = stats.logRemote(plays)

    override suspend fun relinkPlays() {
        stats.relinkPlays()
    }

    override suspend fun artistNames() = stats.namesForSplitting()
    override suspend fun takeSpotifysLists() = stats.takeSpotifysLists()

    override suspend fun playlists() = playlists.all()
    override suspend fun items(playlistId: Long) = playlists.itemsNow(playlistId)
    override suspend fun deletedPlaylists() = playlists.deleted()
    override suspend fun setSyncId(playlistId: Long, syncId: String) = playlists.setSyncId(playlistId, syncId)
    override suspend fun replacePlaylist(playlist: LocalPlaylistEntity, items: List<LocalPlaylistItemEntity>) {
        playlists.replace(playlist, items)
    }
    override suspend fun deletePlaylist(playlistId: Long) = playlists.delete(playlistId)
    override suspend fun markDeleted(syncId: String, at: Long) =
        playlists.markDeleted(LocalPlaylistDeletedEntity(syncId, at))

    override suspend fun aliases() = settings.artistAliases.first()
    override suspend fun setAliases(text: String) = settings.setArtistAliases(text)
}

/**
 * The sync folder through the Storage Access Framework (picked with the system's folder picker):
 * reads the `jewelcase-sync-*.json` files, writes one to a temporary name and renames it into
 * place, so a reader on the other side never sees half a file.
 */
class SafSyncFolder(private val resolver: ContentResolver, private val tree: Uri) : SyncFolder {
    private val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    private data class Child(val id: String, val name: String)

    private fun children(): List<Child> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns =
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val list = mutableListOf<Child>()
        resolver.query(uri, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) list += Child(c.getString(0), c.getString(1))
        } ?: throw notRead("no listing")
        return list
    }

    private fun notRead(what: String) =
        WordedException(R.string.sync_error_read, message = "The sync folder can't be read: $what")

    private fun notWritten(what: String) =
        WordedException(R.string.sync_error_write, message = "The sync folder can't be written: $what")

    private fun docUri(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    override suspend fun dates(): Map<String, Long> = withContext(Dispatchers.IO) {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        val dates = mutableMapOf<String, Long>()
        resolver.query(uri, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(0) ?: continue
                if (name.startsWith(SyncFile.PREFIX) && name.endsWith(SyncFile.SUFFIX)) dates[name] = c.getLong(1)
            }
        } ?: throw notRead("no listing")
        dates
    }

    override suspend fun files(own: String): Map<String, String> = withContext(Dispatchers.IO) {
        children()
            .filter { it.name.startsWith(SyncFile.PREFIX) && it.name.endsWith(SyncFile.SUFFIX) && it.name != own }
            .associate { child ->
                child.name to (
                    resolver.openInputStream(docUri(child.id))?.use { it.bufferedReader().readText() }
                        ?: throw notRead(child.name)
                    )
            }
    }

    override suspend fun write(name: String, text: String) = withContext(Dispatchers.IO) {
        val temp = "$name.tmp"
        children().filter { it.name == temp }.forEach { DocumentsContract.deleteDocument(resolver, docUri(it.id)) }
        val created = DocumentsContract.createDocument(resolver, root, "application/octet-stream", temp)
            ?: throw notWritten("no file made")
        resolver.openOutputStream(created, "wt")?.use { it.write(text.toByteArray()) }
            ?: throw notWritten(temp)
        children().filter { it.name == name }.forEach { DocumentsContract.deleteDocument(resolver, docUri(it.id)) }
        DocumentsContract.renameDocument(resolver, created, name) ?: throw notWritten("$temp not renamed")
        Unit
    }
}
