package io.github.sobakah.jewelcase.mobile.library

import androidx.room.withTransaction
import io.github.sobakah.jewelcase.mobile.library.db.KnownFile
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.library.db.TrackEntity

/** What the scan writes to: the database, or a fake in tests. */
interface LibraryStore {
    suspend fun knownFiles(): List<KnownFile>

    /** Saves new and changed files, removes gone ones, updates cover keys; one transaction. */
    suspend fun applyFiles(save: List<TrackEntity>, delete: List<Long>, coverKeys: Map<Long, String?>)

    suspend fun allTracks(): List<TrackEntity>

    suspend fun replaceAlbums(albums: List<AlbumRows>)
}

class RoomLibraryStore(private val db: LibraryDatabase) : LibraryStore {
    private val dao = db.dao()

    override suspend fun knownFiles() = dao.knownFiles()

    override suspend fun applyFiles(save: List<TrackEntity>, delete: List<Long>, coverKeys: Map<Long, String?>) =
        db.withTransaction {
            if (delete.isNotEmpty()) delete.chunked(500).forEach { dao.deleteTracks(it) }
            if (save.isNotEmpty()) dao.upsertTracks(save)
            coverKeys.forEach { (id, key) -> dao.setCoverKey(id, key) }
        }

    override suspend fun allTracks() = dao.allTracks()

    override suspend fun replaceAlbums(albums: List<AlbumRows>) = dao.replaceAlbums(
        albums.map { it.album },
        albums.flatMap { it.tracks },
        albums.flatMap { it.artists }
    )
}
