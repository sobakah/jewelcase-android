package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.core.Album
import io.github.sobakah.jewelcase.mobile.core.GroupTrack
import io.github.sobakah.jewelcase.mobile.core.LibraryModel
import io.github.sobakah.jewelcase.mobile.core.Tags
import io.github.sobakah.jewelcase.mobile.library.db.AlbumArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.AlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.AlbumTrackEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistTrackEntity
import io.github.sobakah.jewelcase.mobile.library.db.TrackEntity

/** A file's row from its document and freshly read tags. */
fun trackEntity(document: AudioDocument, tags: Tags, id: Long, added: Long, coverKey: String?) = TrackEntity(
    id = id,
    relativePath = document.relativePath,
    documentUri = document.uri,
    lastModified = document.lastModified,
    size = document.size,
    added = added,
    coverKey = coverKey,
    title = tags.title,
    artist = tags.artist,
    artists = tags.artists,
    album = tags.album,
    albumArtist = tags.albumArtist,
    albumArtists = tags.albumArtists,
    albumArtistSort = tags.albumArtistSort,
    disc = tags.disc?.toInt(),
    number = tags.number?.toInt(),
    year = tags.year,
    genres = tags.genres,
    mbAlbumId = tags.mbAlbumId,
    mbReleaseGroupId = tags.mbReleaseGroupId,
    mbAlbumArtistIds = tags.mbAlbumArtistIds,
    releaseComment = tags.releaseComment,
    releaseType = tags.releaseType,
    compilation = tags.compilation,
    isrc = tags.isrc,
    isrcs = tags.isrcs,
    barcode = tags.barcode,
    gainTrackDb = tags.gainTrackDb,
    gainAlbumDb = tags.gainAlbumDb,
    peakTrack = tags.peakTrack,
    peakAlbum = tags.peakAlbum,
    hasLyrics = tags.hasLyrics,
    lyricsSynced = tags.lyricsSynced,
    hasCover = tags.hasCover,
    durationMs = tags.durationMs.toLong(),
    format = tags.format,
    bitrate = tags.bitrate?.toInt(),
    sampleRate = tags.sampleRate?.toInt(),
    bitDepth = tags.bitDepth?.toInt(),
    channels = tags.channels?.toInt()
)

/** Back to the Rust record, for grouping. */
fun TrackEntity.toGroupTrack() = GroupTrack(
    id = id,
    relativePath = relativePath,
    tags = Tags(
        title = title,
        artist = artist,
        artists = artists,
        album = album,
        albumArtist = albumArtist,
        albumArtists = albumArtists,
        albumArtistSort = albumArtistSort,
        disc = disc?.toUInt(),
        number = number?.toUInt(),
        year = year,
        genres = genres,
        mbAlbumId = mbAlbumId,
        mbReleaseGroupId = mbReleaseGroupId,
        mbAlbumArtistIds = mbAlbumArtistIds,
        releaseComment = releaseComment,
        releaseType = releaseType,
        compilation = compilation,
        isrc = isrc,
        isrcs = isrcs,
        barcode = barcode,
        gainTrackDb = gainTrackDb,
        gainAlbumDb = gainAlbumDb,
        peakTrack = peakTrack,
        peakAlbum = peakAlbum,
        hasLyrics = hasLyrics,
        lyricsSynced = lyricsSynced,
        hasCover = hasCover,
        durationMs = durationMs.toULong(),
        format = format,
        bitrate = bitrate?.toUInt(),
        sampleRate = sampleRate?.toUInt(),
        bitDepth = bitDepth?.toUByte(),
        channels = channels?.toUByte()
    ),
    coverKey = coverKey,
    added = added
)

/** The rows an album becomes. */
data class AlbumRows(val album: AlbumEntity, val tracks: List<AlbumTrackEntity>, val artists: List<AlbumArtistEntity>)

fun Album.toRows() = AlbumRows(
    album = AlbumEntity(
        key = key,
        groupKey = groupKey,
        title = title,
        sortTitle = sortTitle,
        edition = edition,
        artistCredit = artistCredit,
        artistSort = artistSort,
        year = year,
        releaseType = releaseType,
        soundtrack = soundtrack,
        compilation = compilation,
        mbAlbumId = mbAlbumId,
        durationMs = durationMs.toLong(),
        trackCount = trackIds.size,
        coverKey = coverKey,
        added = added
    ),
    tracks = trackIds.mapIndexed { position, trackId ->
        AlbumTrackEntity(key, position, trackId, trackDiscs.getOrNull(position)?.toInt() ?: 1)
    },
    artists = albumArtists.mapIndexed { position, name -> AlbumArtistEntity(key, position, name) }
)

/** The rows the library's albums and artists become. */
data class LibraryRows(
    val albums: List<AlbumRows>,
    val artists: List<ArtistEntity>,
    val artistAlbums: List<ArtistAlbumEntity>,
    val artistTracks: List<ArtistTrackEntity>
)

fun LibraryModel.toRows() = LibraryRows(
    albums = albums.map { it.toRows() },
    artists = artists.map { ArtistEntity(it.key, it.name, it.sortName) },
    artistAlbums = artists.flatMap { artist ->
        artist.albums.map { ArtistAlbumEntity(artist.key, it.albumKey, it.role, it.position.toInt()) }
    },
    artistTracks = artists.flatMap { artist -> artist.appearsOn.distinct().map { ArtistTrackEntity(artist.key, it) } }
)
