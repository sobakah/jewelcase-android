//! Jewelcase Mobile's core, called from Kotlin through UniFFI (DESIGN.md §3.2).
//!
//! Pure functions only: input in, result out, no database and no threads. `library/` is
//! copied from Jewelcase (UPSTREAM.md); this file is the mobile front.

use std::fs::File;
use std::os::fd::{BorrowedFd, RawFd};
use std::path::PathBuf;

use lofty::file::FileType;

pub mod library;

use library::tags::{self, TrackTags};
use library::{TrackRecord, grouping};

uniffi::setup_scaffolding!();

/// One file's tags and audio stream: what the library stores, and what grouping needs back.
#[derive(Debug, Clone, Default, PartialEq, uniffi::Record)]
pub struct Tags {
    pub title: Option<String>,
    pub artist: Option<String>,
    pub album: Option<String>,
    pub album_artist: Option<String>,
    /// `ALBUMARTISTS` (Picard): the single names of a joint credit.
    pub album_artists: Vec<String>,
    pub album_artist_sort: Option<String>,
    pub disc: Option<u32>,
    pub number: Option<u32>,
    pub year: Option<i32>,
    pub genres: Vec<String>,
    pub mb_album_id: Option<String>,
    pub mb_release_group_id: Option<String>,
    pub mb_album_artist_ids: Vec<String>,
    /// `RELEASECOMMENT`: the edition ("L version").
    pub release_comment: Option<String>,
    pub release_type: Option<String>,
    pub compilation: bool,
    /// From FLAC/Vorbis `ISRC`, ID3 `TSRC`, MP4 `ISRC`, or the iTunes `xid ` atom.
    pub isrc: Option<String>,
    pub barcode: Option<String>,
    /// The gain to apply (ReplayGain reference, −18 LUFS): ReplayGain tags when the file has
    /// any, else R128 tags + 5 dB. R128 is ignored next to ReplayGain (Jewelcase's rule:
    /// cyanrip writes R128 into FLAC files 10 dB off).
    pub gain_track_db: Option<f64>,
    pub gain_album_db: Option<f64>,
    /// ReplayGain peaks (linear, 1.0 = full scale).
    pub peak_track: Option<f64>,
    pub peak_album: Option<f64>,
    pub has_lyrics: bool,
    /// The embedded lyrics carry LRC timestamps.
    pub lyrics_synced: bool,
    pub has_cover: bool,
    pub duration_ms: u64,
    /// "FLAC", "MPEG-4", "MP3", …
    pub format: String,
    pub bitrate: Option<u32>,
    pub sample_rate: Option<u32>,
    pub bit_depth: Option<u8>,
    pub channels: Option<u8>,
}

/// (Not `message`: the Kotlin exception has one already.)
#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum TagError {
    #[error("{file_name}: cannot read the file: {reason}")]
    Io { file_name: String, reason: String },
    #[error("{file_name}: cannot read its tags: {reason}")]
    Unreadable { file_name: String, reason: String },
}

/// Reads the tags of the open file `fd` (from a `ParcelFileDescriptor`; it stays the caller's
/// to close). `file_name` is for messages and, when the contents don't tell, the file type.
#[uniffi::export]
pub fn read_tags(fd: i32, file_name: String) -> Result<Tags, TagError> {
    let mut file = duplicate(fd).map_err(|e| io_error(&file_name, e))?;
    let (tags, cover) =
        tags::read_tags(&mut file, hint(&file_name)).map_err(|e| tag_error(&file_name, e))?;
    Ok(from_track_tags(tags, cover.is_some()))
}

/// The file's embedded front cover (or its first picture), as stored.
#[uniffi::export]
pub fn read_cover(fd: i32, file_name: String) -> Result<Option<Vec<u8>>, TagError> {
    let mut file = duplicate(fd).map_err(|e| io_error(&file_name, e))?;
    tags::read_front_cover(&mut file, hint(&file_name)).map_err(|e| tag_error(&file_name, e))
}

/// A library file for [`group_albums`].
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct GroupTrack {
    pub id: i64,
    /// Below the music folder: "Artist/Album/01 Song.flac".
    pub relative_path: String,
    pub tags: Tags,
    pub cover_key: Option<String>,
    /// When the file was first seen (Unix seconds).
    pub added: i64,
}

/// One album (Jewelcase's `AlbumInfo`, CONCEPT.md §3.3, §3.4).
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct Album {
    /// The MusicBrainz release ID, else album + album artist + folder.
    pub key: String,
    /// Albums with the same group key are editions of one album.
    pub group_key: String,
    /// Without edition and iTunes suffixes.
    pub title: String,
    pub sort_title: String,
    pub edition: Option<String>,
    pub artist_credit: String,
    pub artist_sort: String,
    /// One entry per album artist: `ALBUMARTISTS`, else the credit.
    pub album_artists: Vec<String>,
    pub year: Option<i32>,
    /// "album", "ep" or "single".
    pub release_type: String,
    pub soundtrack: bool,
    pub compilation: bool,
    pub mb_album_id: Option<String>,
    /// In play order.
    pub track_ids: Vec<i64>,
    /// The disc of each of `track_ids`.
    pub track_discs: Vec<u32>,
    pub duration_ms: u64,
    pub cover_key: Option<String>,
    pub added: i64,
}

/// Groups the library's files into albums, by Jewelcase's rules.
#[uniffi::export]
pub fn group_albums(tracks: Vec<GroupTrack>) -> Vec<Album> {
    let records: Vec<TrackRecord> = tracks
        .into_iter()
        .map(|t| TrackRecord {
            id: t.id,
            path: PathBuf::from(t.relative_path),
            tags: to_track_tags(t.tags),
            cover_key: t.cover_key,
            added: t.added,
        })
        .collect();
    grouping::group_albums(&records)
        .into_iter()
        .map(|a| Album {
            key: a.key,
            group_key: a.group_key,
            title: a.title,
            sort_title: a.sort_title,
            edition: a.edition,
            artist_credit: a.artist_credit,
            artist_sort: a.artist_sort,
            album_artists: a.album_artists,
            year: a.year,
            release_type: a.release_type.as_str().to_owned(),
            soundtrack: a.soundtrack,
            compilation: a.compilation,
            mb_album_id: a.mb_album_id,
            track_ids: a.track_ids,
            track_discs: a.track_discs,
            duration_ms: a.duration_ms,
            cover_key: a.cover_key,
            added: a.added,
        })
        .collect()
}

/// The folder a file's album lives in, below the music folder: its folder, or the parent of a
/// disc folder ("CD1", "Disc 2"). Where the album's `cover.jpg` is looked for.
#[uniffi::export]
pub fn album_folder(relative_path: String) -> String {
    grouping::album_folder(std::path::Path::new(&relative_path))
        .to_string_lossy()
        .into_owned()
}

fn from_track_tags(tags: TrackTags, has_cover: bool) -> Tags {
    let has_replaygain = tags.replaygain_track.is_some() || tags.replaygain_album.is_some();
    let r128 = |gain: Option<f64>| gain.filter(|_| !has_replaygain).map(|g| g + 5.0);
    Tags {
        gain_track_db: tags.replaygain_track.or(r128(tags.r128_track)),
        gain_album_db: tags.replaygain_album.or(r128(tags.r128_album)),
        peak_track: tags.replaygain_track_peak,
        peak_album: tags.replaygain_album_peak,
        has_lyrics: tags.lyrics.is_some(),
        lyrics_synced: tags.lyrics.as_ref().is_some_and(|l| l.synced),
        has_cover,
        title: tags.title,
        artist: tags.artist,
        album: tags.album,
        album_artist: tags.album_artist,
        album_artists: tags.album_artists,
        album_artist_sort: tags.album_artist_sort,
        disc: tags.disc,
        number: tags.number,
        year: tags.year,
        genres: tags.genres,
        mb_album_id: tags.mb_album_id,
        mb_release_group_id: tags.mb_release_group_id,
        mb_album_artist_ids: tags.mb_album_artist_ids,
        release_comment: tags.release_comment,
        release_type: tags.release_type,
        compilation: tags.compilation,
        isrc: tags.isrc,
        barcode: tags.barcode,
        duration_ms: tags.duration_ms,
        format: tags.format,
        bitrate: tags.bitrate,
        sample_rate: tags.sample_rate,
        bit_depth: tags.bit_depth,
        channels: tags.channels,
    }
}

/// Back to Jewelcase's type, for grouping (which reads no gains or lyrics).
fn to_track_tags(tags: Tags) -> TrackTags {
    TrackTags {
        title: tags.title,
        artist: tags.artist,
        album: tags.album,
        album_artist: tags.album_artist,
        album_artists: tags.album_artists,
        album_artist_sort: tags.album_artist_sort,
        disc: tags.disc,
        number: tags.number,
        year: tags.year,
        genres: tags.genres,
        mb_album_id: tags.mb_album_id,
        mb_release_group_id: tags.mb_release_group_id,
        mb_album_artist_ids: tags.mb_album_artist_ids,
        release_comment: tags.release_comment,
        release_type: tags.release_type,
        compilation: tags.compilation,
        isrc: tags.isrc,
        barcode: tags.barcode,
        duration_ms: tags.duration_ms,
        format: tags.format,
        bitrate: tags.bitrate,
        sample_rate: tags.sample_rate,
        bit_depth: tags.bit_depth,
        channels: tags.channels,
        ..TrackTags::default()
    }
}

fn hint(file_name: &str) -> Option<FileType> {
    std::path::Path::new(file_name)
        .extension()
        .and_then(|e| e.to_str())
        .and_then(FileType::from_ext)
}

fn io_error(file_name: &str, e: std::io::Error) -> TagError {
    TagError::Io {
        file_name: file_name.to_owned(),
        reason: e.to_string(),
    }
}

fn tag_error(file_name: &str, e: tags::TagError) -> TagError {
    match e {
        tags::TagError::Io(e) => io_error(file_name, e),
        e => TagError::Unreadable {
            file_name: file_name.to_owned(),
            reason: e.to_string(),
        },
    }
}

/// A `File` of our own for the caller's descriptor (a `dup`), so dropping it doesn't close
/// theirs. The two share the file offset; every read here seeks first.
fn duplicate(fd: RawFd) -> std::io::Result<File> {
    if fd < 0 {
        return Err(std::io::Error::from_raw_os_error(9)); // EBADF
    }
    // SAFETY: the caller passes an open descriptor and keeps it open during this call; it is
    // only borrowed long enough to duplicate it.
    let borrowed = unsafe { BorrowedFd::borrow_raw(fd) };
    Ok(File::from(borrowed.try_clone_to_owned()?))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn replaygain_wins_over_r128_and_r128_alone_counts_plus_5_db() {
        let both = TrackTags {
            replaygain_track: Some(-7.5),
            r128_track: Some(2.5),
            r128_album: Some(1.0),
            ..TrackTags::default()
        };
        let tags = from_track_tags(both, false);
        assert_eq!(tags.gain_track_db, Some(-7.5));
        // No album ReplayGain, but the file has ReplayGain: R128 still doesn't count.
        assert_eq!(tags.gain_album_db, None);

        let r128_only = TrackTags {
            r128_track: Some(-16.79),
            ..TrackTags::default()
        };
        let gain = from_track_tags(r128_only, false).gain_track_db.unwrap();
        assert!((gain - -11.79).abs() < 1e-9, "{gain}");
    }

    #[test]
    fn album_folders() {
        assert_eq!(album_folder("A/B/CD2/01 x.flac".into()), "A/B");
        assert_eq!(album_folder("A/B/01 x.flac".into()), "A/B");
        assert_eq!(album_folder("01 x.flac".into()), "");
    }

    #[test]
    fn grouping_keeps_disc_folders_together() {
        let track = |id, path: &str, disc, number| GroupTrack {
            id,
            relative_path: path.into(),
            tags: Tags {
                title: Some(format!("Song {id}")),
                album: Some("Album".into()),
                album_artist: Some("Artist".into()),
                disc: Some(disc),
                number: Some(number),
                duration_ms: 200_000,
                ..Tags::default()
            },
            cover_key: (id == 2).then(|| "f:cover".into()),
            added: 100 + id,
        };
        let albums = group_albums(vec![
            track(2, "Artist/Album/CD2/01 b.flac", 2, 1),
            track(1, "Artist/Album/CD1/01 a.flac", 1, 1),
            track(3, "Other/Single/01 c.flac", 1, 1),
        ]);
        assert_eq!(albums.len(), 2);
        let album = albums.iter().find(|a| a.track_ids.len() == 2).unwrap();
        assert_eq!(album.track_ids, vec![1, 2]);
        assert_eq!(album.track_discs, vec![1, 2]);
        assert_eq!(album.artist_credit, "Artist");
        assert_eq!(album.cover_key.as_deref(), Some("f:cover"));
        assert_eq!(album.added, 101);
    }
}
