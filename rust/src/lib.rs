//! Jewelcase Mobile's core, called from Kotlin through UniFFI (DESIGN.md §3.2).
//!
//! Pure functions only: input in, result out, no database and no threads. The modules are
//! copied from Jewelcase (UPSTREAM.md); this file is the mobile front.

use std::fs::File;
use std::os::fd::{BorrowedFd, RawFd};

mod flac;
pub mod tags;

uniffi::setup_scaffolding!();

/// What the library needs of one file's tags and audio stream.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct Tags {
    pub title: Option<String>,
    pub artist: Option<String>,
    pub album: Option<String>,
    pub album_artist: Option<String>,
    pub disc: Option<u32>,
    pub number: Option<u32>,
    pub year: Option<i32>,
    /// From FLAC/Vorbis `ISRC`, ID3 `TSRC`, or the iTunes `xid ` atom.
    pub isrc: Option<String>,
    pub replaygain_track_db: Option<f64>,
    pub replaygain_album_db: Option<f64>,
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
    let io = |e: std::io::Error| TagError::Io {
        file_name: file_name.clone(),
        reason: e.to_string(),
    };
    let mut file = duplicate(fd).map_err(io)?;
    let hint = std::path::Path::new(&file_name)
        .extension()
        .and_then(|e| e.to_str())
        .and_then(lofty::file::FileType::from_ext);
    let (tags, cover) = tags::read_tags(&mut file, hint).map_err(|e| match e {
        tags::TagError::Io(e) => io(e),
        e => TagError::Unreadable {
            file_name: file_name.clone(),
            reason: e.to_string(),
        },
    })?;
    Ok(Tags {
        title: tags.title,
        artist: tags.artist,
        album: tags.album,
        album_artist: tags.album_artist,
        disc: tags.disc,
        number: tags.number,
        year: tags.year,
        isrc: tags.isrc,
        replaygain_track_db: tags.replaygain_track,
        replaygain_album_db: tags.replaygain_album,
        has_lyrics: tags.lyrics.is_some(),
        lyrics_synced: tags.lyrics.is_some_and(|l| l.synced),
        has_cover: cover.is_some(),
        duration_ms: tags.duration_ms,
        format: tags.format,
        bitrate: tags.bitrate,
        sample_rate: tags.sample_rate,
        bit_depth: tags.bit_depth,
        channels: tags.channels,
    })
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
