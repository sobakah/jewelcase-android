//! The library model, as in Jewelcase's `core/src/library/` (UPSTREAM.md).

use std::path::PathBuf;

pub mod artists;
pub mod flac;
pub mod grouping;
pub mod tags;
pub mod titles;

use tags::TrackTags;

/// One library file as grouping sees it (Jewelcase's `TrackRecord`).
#[derive(Debug, Clone, PartialEq)]
pub struct TrackRecord {
    pub id: i64,
    /// Below the music folder here (Jewelcase: the full path); only its folders are used.
    pub path: PathBuf,
    pub tags: TrackTags,
    /// Cache key of the track's cover (embedded or from the album folder).
    pub cover_key: Option<String>,
    /// When the file was first seen (Unix seconds).
    pub added: i64,
}
