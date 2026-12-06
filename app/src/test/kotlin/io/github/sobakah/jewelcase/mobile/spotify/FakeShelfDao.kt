package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.library.db.AlbumArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.LibraryAlbumFactsRow
import io.github.sobakah.jewelcase.mobile.library.db.ShelfDao
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumSongsEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistReleaseEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyTrackLinksEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** Room's [ShelfDao], in memory; the library has one album, "In the Library" (key "k1"). */
class FakeShelfDao : ShelfDao {
    val albums = linkedMapOf<String, SpotifyAlbumEntity>()
    val artists = linkedMapOf<String, SpotifyArtistEntity>()
    val releases = mutableListOf<SpotifyArtistReleaseEntity>()

    override fun savedAlbums(): Flow<List<SpotifyAlbumEntity>> = flowOf(saved())

    fun saved() = albums.values.filter { it.savedPosition != null && !it.inLibrary }.sortedBy { it.savedPosition }

    override suspend fun allAlbums() = albums.values.toList()

    override fun album(id: String) = flowOf(albums[id])

    override suspend fun albumNow(id: String) = albums[id]

    override suspend fun upsertAlbums(albums: List<SpotifyAlbumEntity>) = albums.forEach { this.albums[it.id] = it }

    override suspend fun clearSaved() = albums.replaceAll { _, a -> a.copy(savedPosition = null) }

    override suspend fun setInLibrary(id: String, inLibrary: Boolean) {
        albums[id]?.let { albums[id] = it.copy(inLibrary = inLibrary) }
    }

    override suspend fun saveFirst(id: String) {
        val a = albums[id] ?: return
        if (a.savedPosition != null) return
        albums[id] = a.copy(savedPosition = (albums.values.mapNotNull { it.savedPosition }.minOrNull() ?: 0) - 1)
    }

    override suspend fun unsave(id: String) {
        albums[id]?.let { albums[id] = it.copy(savedPosition = null) }
    }

    override fun knownNamed(name: String) = flowOf(
        artists.values.filter { it.name.equals(name, ignoreCase = true) }.let { named ->
            named.filter { it.followedPosition != null }.minByOrNull { it.followedPosition!! } ?: named.singleOrNull()
        }
    )

    override suspend fun followFirst(id: String) {
        val a = artists[id] ?: return
        if (a.followedPosition != null) return
        artists[id] =
            a.copy(followedPosition = (artists.values.mapNotNull { it.followedPosition }.minOrNull() ?: 0) - 1)
    }

    override suspend fun unfollow(id: String) {
        artists[id]?.let { artists[id] = it.copy(followedPosition = null) }
    }

    override fun followedArtists() = flowOf(artists.values.filter { it.followedPosition != null })

    override suspend fun allArtists() = artists.values.toList()

    override fun artist(id: String) = flowOf(artists[id])

    override suspend fun artistNow(id: String) = artists[id]

    override suspend fun spotifyArtistIdNamed(name: String) = artists.values
        .filter { it.name.equals(name, ignoreCase = true) }
        .minByOrNull { it.followedPosition == null }?.id

    override fun followedNamed(name: String) = flowOf(artists.values.firstOrNull { it.name == name })

    override suspend fun upsertArtists(artists: List<SpotifyArtistEntity>) = artists.forEach {
        this.artists[it.id] =
            it
    }

    override suspend fun clearFollowed() = artists.replaceAll { _, a -> a.copy(followedPosition = null) }

    override suspend fun setReleasesRead(id: String, readAt: Long, total: Int) {
        artists[id]?.let { artists[id] = it.copy(releasesReadAt = readAt, releasesTotal = total) }
    }

    override fun releases(artistId: String) = flowOf(
        releases.filter {
            it.artistId == artistId
        }.sortedBy { it.position }.mapNotNull { albums[it.albumId] }
    )

    override suspend fun releaseCount(artistId: String) = releases.count { it.artistId == artistId }

    override suspend fun clearReleases(artistId: String) {
        releases.removeAll { it.artistId == artistId }
    }

    override suspend fun insertReleases(releases: List<SpotifyArtistReleaseEntity>) {
        this.releases += releases
    }

    override suspend fun libraryAlbumFacts() =
        listOf(LibraryAlbumFactsRow("k1", "In the Library", 2024, 10, barcode = "0000111122223"))

    override suspend fun libraryAlbumArtists() = listOf(AlbumArtistEntity("k1", 0, "Artist"))

    override suspend fun deleteAlbums() = albums.clear()

    override suspend fun deleteArtists() = artists.clear()

    override suspend fun deleteReleases() = releases.clear()

    val albumSongs = mutableMapOf<String, SpotifyAlbumSongsEntity>()
    val trackLinks = mutableMapOf<String, SpotifyTrackLinksEntity>()

    override suspend fun albumSongs(albumId: String) = albumSongs[albumId]

    override suspend fun saveAlbumSongs(songs: SpotifyAlbumSongsEntity) {
        albumSongs[songs.albumId] = songs
    }

    override suspend fun trackLinks(trackId: String) = trackLinks[trackId]

    override suspend fun saveTrackLinks(links: SpotifyTrackLinksEntity) {
        trackLinks[links.trackId] = links
    }
}
