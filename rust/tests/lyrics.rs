//! Lyrics through the UniFFI front, from the generated test files (tests/data, made by
//! tools/make-test-media.py).

use std::fs::File;
use std::os::fd::AsRawFd;

use jewelcase_mobile_core::{LyricsResult, LyricsSource, read_lyrics, romanized_sidecar_name};

fn lyrics(name: &str, lrc: Option<&str>) -> LyricsResult {
    let file = File::open(format!("{}/tests/data/{name}", env!("CARGO_MANIFEST_DIR"))).unwrap();
    read_lyrics(
        file.as_raw_fd(),
        name.into(),
        lrc.map(Into::into),
        None,
        None,
        Some("Song".into()),
    )
}

#[test]
fn dual_line_lrc_in_the_flac_and_the_m4a() {
    for name in ["song.flac", "song.m4a"] {
        let LyricsResult::Lyrics { lyrics } = lyrics(name, None) else {
            panic!("{name}: no lyrics");
        };
        assert!(lyrics.synced && lyrics.dual, "{name}");
        assert_eq!(lyrics.source, LyricsSource::Embedded);
        let paired = lyrics.lines.iter().find(|l| l.secondary.is_some()).unwrap();
        assert!(paired.time_ms.is_some(), "{name}");
    }
}

#[test]
fn plain_uslt_and_a_sidecar_before_it() {
    let LyricsResult::Lyrics { lyrics: plain } = lyrics("song.mp3", None) else {
        panic!("no lyrics");
    };
    assert!(!plain.synced);
    assert_eq!(plain.lines[0].primary, "First line");
    let LyricsResult::Lyrics { lyrics: sidecar } =
        lyrics("song.mp3", Some("[00:01.00]From the sidecar"))
    else {
        panic!("no lyrics");
    };
    assert_eq!(sidecar.source, LyricsSource::LrcFile);
    assert_eq!(sidecar.lines[0].time_ms, Some(1_000));
}

#[test]
fn the_romanized_sidecar_by_name() {
    let names = vec![
        "Song.flac".into(),
        "Song.lrc".into(),
        "Song.ja-Latn.lrc".into(),
    ];
    assert_eq!(
        romanized_sidecar_name("Song.flac".into(), names).as_deref(),
        Some("Song.ja-Latn.lrc")
    );
}

#[test]
fn a_bad_descriptor_has_no_lyrics() {
    assert_eq!(
        read_lyrics(-1, "x.flac".into(), None, None, None, None),
        LyricsResult::NoLyrics
    );
}
