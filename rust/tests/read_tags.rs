//! `read_tags` as Kotlin calls it: on an open file descriptor, with the document's name.
//! The files come from tools/make-test-media.py.

use std::fs::File;
use std::io::Read;
use std::os::fd::AsRawFd;
use std::path::PathBuf;

use jewelcase_mobile_core::{TagError, Tags, read_cover, read_tags};

fn data(name: &str) -> PathBuf {
    PathBuf::from(env!("CARGO_MANIFEST_DIR"))
        .join("tests/data")
        .join(name)
}

fn read(name: &str) -> Tags {
    let file = File::open(data(name)).unwrap();
    read_tags(file.as_raw_fd(), name.to_owned()).unwrap()
}

#[test]
fn flac_with_isrc_replaygain_lyrics_and_cover() {
    let tags = read("song.flac");
    assert_eq!(tags.title.as_deref(), Some("Test Song 1"));
    assert_eq!(tags.artist.as_deref(), Some("Test Artist"));
    assert_eq!(tags.album_artist.as_deref(), Some("Test Artist"));
    assert_eq!(tags.album.as_deref(), Some("Test Album"));
    assert_eq!(tags.year, Some(2024));
    assert_eq!((tags.disc, tags.number), (Some(1), Some(1)));
    assert_eq!(tags.isrc.as_deref(), Some("KRA382400001"));
    assert_eq!(tags.gain_track_db, Some(-7.53));
    assert_eq!(tags.gain_album_db, Some(-8.10));
    assert_eq!(tags.peak_track, Some(0.988525));
    assert!(tags.has_lyrics && tags.lyrics_synced);
    assert!(tags.has_cover);
    assert_eq!(tags.format, "FLAC");
    assert!(
        (990..=1010).contains(&tags.duration_ms),
        "{}",
        tags.duration_ms
    );
    assert_eq!(tags.sample_rate, Some(44100));
    assert_eq!(tags.channels, Some(2));
}

#[test]
fn m4a_isrc_from_the_xid_atom_and_lyrics_from_lyr() {
    let tags = read("song.m4a");
    assert_eq!(tags.title.as_deref(), Some("Test Song 1"));
    assert_eq!(tags.album_artist.as_deref(), Some("Test Artist"));
    assert_eq!(tags.isrc.as_deref(), Some("USUM71900001"));
    assert!(tags.has_lyrics && tags.lyrics_synced);
    assert!(!tags.has_cover);
    assert_eq!(tags.format, "MPEG-4");
    assert!(
        (950..=1100).contains(&tags.duration_ms),
        "{}",
        tags.duration_ms
    );
}

#[test]
fn mp3_isrc_from_tsrc_and_plain_lyrics_from_uslt() {
    let tags = read("song.mp3");
    assert_eq!(tags.title.as_deref(), Some("Test Song 1"));
    assert_eq!(tags.album_artist.as_deref(), Some("Test Artist"));
    assert_eq!(tags.year, Some(2015));
    assert_eq!(tags.isrc.as_deref(), Some("GBAYE1500001"));
    assert!(tags.has_lyrics && !tags.lyrics_synced);
    assert_eq!(tags.format, "MP3");
    assert!(
        (950..=1100).contains(&tags.duration_ms),
        "{}",
        tags.duration_ms
    );
}

#[test]
fn the_callers_descriptor_stays_open_and_usable() {
    let mut file = File::open(data("song.flac")).unwrap();
    read_tags(file.as_raw_fd(), "song.flac".into()).unwrap();
    // Still open (not closed by the call), and it can be read again from the start.
    let tags = read_tags(file.as_raw_fd(), "song.flac".into()).unwrap();
    assert_eq!(tags.isrc.as_deref(), Some("KRA382400001"));
    let mut rest = Vec::new();
    file.read_to_end(&mut rest).unwrap();
}

#[test]
fn the_type_comes_from_the_contents_not_the_name() {
    let file = File::open(data("song.mp3")).unwrap();
    let tags = read_tags(file.as_raw_fd(), "no extension".into()).unwrap();
    assert_eq!(tags.format, "MP3");
    let tags = read_tags(file.as_raw_fd(), "misnamed.flac".into()).unwrap();
    assert_eq!(tags.format, "MP3");
}

#[test]
fn a_bad_descriptor_or_a_file_that_isnt_audio_is_an_error() {
    assert!(matches!(
        read_tags(-1, "x.flac".into()),
        Err(TagError::Io { .. })
    ));
    let file = File::open(file!()).unwrap();
    let err = read_tags(file.as_raw_fd(), "read_tags.rs".into()).unwrap_err();
    assert!(matches!(err, TagError::Unreadable { .. }), "{err:?}");
    assert!(err.to_string().starts_with("read_tags.rs: "), "{err}");
}

#[test]
fn the_embedded_cover_comes_as_stored() {
    let file = File::open(data("song.flac")).unwrap();
    let cover = read_cover(file.as_raw_fd(), "song.flac".into())
        .unwrap()
        .unwrap();
    assert!(cover.starts_with(b"\x89PNG"), "{:?}", &cover[..8]);
    let file = File::open(data("song.m4a")).unwrap();
    assert_eq!(
        read_cover(file.as_raw_fd(), "song.m4a".into()).unwrap(),
        None
    );
}
