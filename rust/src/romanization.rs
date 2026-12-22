//! Romanizations from LRCLIB for lyrics that have none (Jewelcase Mobile's own, not copied:
//! the phone has no lyrembed to romanize). LRCLIB often holds several versions of a song's
//! lyrics (`/api/search`); some are two-line (original and romanization at one timestamp),
//! some romanized only. Either can give lyrics in a non-Latin script their second line.

use crate::lyrics::Lyrics;
use crate::lyrics::lrc::{self, Line};
use crate::transliterate::{bigrams, letters, readable, rough_romanization};

/// Another version may differ this much in length (seconds) and still be the same recording.
const DURATION_TOLERANCE_S: f64 = 3.0;
/// Timestamps of two versions' lines this close belong together.
const LINE_TOLERANCE_MS: u64 = 1_000;
/// At least this share of the lines needing one must get a romanization.
const ENOUGH: f64 = 0.6;
/// At least this share of the letter pairs of our rough romanization must be in theirs (a
/// translation shares few; romanizations by other systems most).
const ALIKE: f64 = 0.5;

/// An LRCLIB record (`/api/search`), as far as romanization goes.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct LrclibRecord {
    pub synced: Option<String>,
    pub plain: Option<String>,
    pub duration_s: f64,
    pub instrumental: bool,
}

/// `lyrics` with their romanization taken from `other` (another version's text), or `None`
/// when `other` doesn't fit: a two-line version of the same lines replaces them; a romanized
/// version is paired line by line (by order when both have as many lines, else by time).
pub fn with_romanization(lyrics: &Lyrics, other: &str) -> Option<Lyrics> {
    if !lyrics.needs_romanization() {
        return None;
    }
    let result = if lrc::has_timestamps(other) {
        let lines = lrc::pair(lrc::parse(other));
        if lines.iter().any(|l| l.secondary.is_some()) {
            two_line_version(lyrics, lines)
        } else {
            let theirs: Vec<(Option<u64>, String)> = lines
                .into_iter()
                .filter(|l| !l.primary.is_empty())
                .map(|l| (l.time_ms, l.primary))
                .collect();
            paired(lyrics, &theirs)
        }
    } else if !lyrics.synced && other.lines().any(|l| !lrc::is_latin(l.trim())) {
        // Plain two-line text (each romanized line under its original), as lyrembed writes it.
        Some(lyrics.with_romanization(other))
    } else {
        let theirs: Vec<(Option<u64>, String)> = other
            .lines()
            .map(str::trim)
            .filter(|l| !l.is_empty())
            .map(|l| (None, l.to_owned()))
            .collect();
        paired(lyrics, &theirs)
    }?;
    (enough(lyrics, &result) && sounds_alike(&result)).then_some(result)
}

/// Whether the second lines read like the first: of the lines in Hangul or kana, enough of
/// their rough romanization's letter pairs are in the second line (a translation, into Spanish
/// or English, isn't). Lines only in Han characters can't be checked and pass.
fn sounds_alike(lyrics: &Lyrics) -> bool {
    let (mut found, mut total) = (0usize, 0usize);
    for line in &lyrics.lines {
        let Some(secondary) = &line.secondary else {
            continue;
        };
        if !line.primary.chars().any(readable) {
            continue;
        }
        let ours = bigrams(&letters(&rough_romanization(&line.primary)));
        let theirs = bigrams(&letters(secondary));
        found += ours
            .iter()
            .map(|(pair, n)| (*n).min(theirs.get(pair).copied().unwrap_or(0)))
            .sum::<usize>();
        total += ours.values().sum::<usize>();
    }
    total == 0 || found as f64 >= total as f64 * ALIKE
}

/// The best romanization among `records` for `lyrics` (the text to pass to
/// [`with_romanization`] later), or `None`. A synced one before a plain one as good: it can also
/// be paired by time.
pub fn pick(lyrics: &Lyrics, duration_s: f64, records: &[LrclibRecord]) -> Option<String> {
    records
        .iter()
        .filter(|r| !r.instrumental)
        .filter(|r| duration_s <= 0.0 || (r.duration_s - duration_s).abs() <= DURATION_TOLERANCE_S)
        .flat_map(|r| {
            let synced = r.synced.as_deref().map(|text| (text, true));
            let plain = r.plain.as_deref().map(|text| (text, false));
            [synced, plain].into_iter().flatten()
        })
        .filter_map(|(text, synced)| {
            with_romanization(lyrics, text).map(|l| (romanized_lines(&l), synced, text))
        })
        .max_by_key(|&(count, synced, _)| (count, synced))
        .map(|(_, _, text)| text.to_owned())
}

/// A two-line version, if it holds the same original lines (most of ours among its own).
fn two_line_version(lyrics: &Lyrics, lines: Vec<Line>) -> Option<Lyrics> {
    let theirs: std::collections::HashSet<&str> =
        lines.iter().map(|l| l.primary.as_str()).collect();
    let ours: Vec<&str> = needing(lyrics).map(|l| l.primary.as_str()).collect();
    let shared = ours.iter().filter(|p| theirs.contains(*p)).count();
    if ours.is_empty() || (shared as f64) < ours.len() as f64 * ENOUGH {
        return None;
    }
    Some(Lyrics {
        lines,
        synced: true,
        dual: true,
        ..lyrics.clone()
    })
}

/// Our lines with the romanized ones of another version: by order when there are as many, else
/// by time (within a second) when both are synced.
fn paired(lyrics: &Lyrics, theirs: &[(Option<u64>, String)]) -> Option<Lyrics> {
    if theirs.is_empty() || theirs.iter().any(|(_, text)| !lrc::is_latin(text)) {
        return None;
    }
    let ours: Vec<usize> = (0..lyrics.lines.len())
        .filter(|&i| !lyrics.lines[i].primary.is_empty())
        .collect();
    let mut lines = lyrics.lines.clone();
    if ours.len() == theirs.len() {
        for (&i, (_, text)) in ours.iter().zip(theirs) {
            set_secondary(&mut lines[i], text);
        }
    } else if lyrics.synced && theirs.iter().all(|(time, _)| time.is_some()) {
        for line in lines.iter_mut() {
            let Some(time) = line.time_ms else { continue };
            if let Some((_, text)) = theirs
                .iter()
                .filter(|(t, _)| t.is_some_and(|t| t.abs_diff(time) <= LINE_TOLERANCE_MS))
                .min_by_key(|(t, _)| t.map(|t| t.abs_diff(time)))
            {
                set_secondary(line, text);
            }
        }
    } else {
        return None;
    }
    Some(Lyrics {
        dual: lines.iter().any(|l| l.secondary.is_some()),
        lines,
        ..lyrics.clone()
    })
}

/// A romanization only for a line that needs one, and not the line itself again.
fn set_secondary(line: &mut Line, text: &str) {
    if line.secondary.is_none() && !lrc::is_latin(&line.primary) && line.primary != text {
        line.secondary = Some(text.to_owned());
    }
}

fn needing(lyrics: &Lyrics) -> impl Iterator<Item = &Line> {
    lyrics
        .lines
        .iter()
        .filter(|l| !l.primary.is_empty() && !lrc::is_latin(&l.primary))
}

fn romanized_lines(lyrics: &Lyrics) -> usize {
    lyrics
        .lines
        .iter()
        .filter(|l| l.secondary.is_some() && !lrc::is_latin(&l.primary))
        .count()
}

/// Enough of the lines that needed a romanization got one.
fn enough(before: &Lyrics, after: &Lyrics) -> bool {
    let needed = needing(before).count();
    needed > 0 && romanized_lines(after) as f64 >= needed as f64 * ENOUGH
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::lyrics::{LyricsState, from_online};

    fn online(synced: Option<&str>, plain: Option<&str>) -> Lyrics {
        match from_online(synced, plain, false) {
            LyricsState::Lyrics(l) => l,
            other => panic!("{other:?}"),
        }
    }

    const KOREAN: &str = "[00:01.00]밤하늘의 별\n[00:04.00]작은 노래\n[00:08.00]Only English here\n[00:12.00]다시 만나요\n";

    fn secondaries(l: &Lyrics) -> Vec<Option<&str>> {
        l.lines.iter().map(|l| l.secondary.as_deref()).collect()
    }

    #[test]
    fn a_romanized_version_by_order_whatever_its_timing() {
        let ours = online(Some(KOREAN), None);
        let other = "[00:01.40]bamhaneurui byeol\n[00:04.30]jageun norae\n[00:08.50]Only English here\n[00:12.20]dasi mannayo\n";
        let l = with_romanization(&ours, other).unwrap();
        assert!(l.dual);
        assert_eq!(
            secondaries(&l),
            [
                Some("bamhaneurui byeol"),
                Some("jageun norae"),
                None,
                Some("dasi mannayo")
            ]
        );
        // Our timing stays.
        assert_eq!(l.lines[0].time_ms, Some(1_000));
    }

    #[test]
    fn a_romanized_version_with_other_lines_by_time() {
        let ours = online(Some(KOREAN), None);
        let other = "[00:00.50]intro\n[00:01.30]bamhaneurui byeol\n[00:04.20]jageun norae\n[00:12.10]dasi mannayo\n[00:20.00]outro\n";
        let l = with_romanization(&ours, other).unwrap();
        assert_eq!(
            secondaries(&l),
            [
                Some("bamhaneurui byeol"),
                Some("jageun norae"),
                None,
                Some("dasi mannayo")
            ]
        );
    }

    #[test]
    fn a_two_line_version_replaces_the_lines() {
        let ours = online(Some(KOREAN), None);
        let other = "[00:01.10]밤하늘의 별\n[00:01.10]bamhaneurui byeol\n[00:04.10]작은 노래\n[00:04.10]jageun norae\n[00:12.10]다시 만나요\n[00:12.10]dasi mannayo\n";
        let l = with_romanization(&ours, other).unwrap();
        assert_eq!(l.lines.len(), 3);
        assert_eq!(l.lines[1].secondary.as_deref(), Some("jageun norae"));
    }

    #[test]
    fn other_songs_and_the_same_lines_again_dont_count() {
        let ours = online(Some(KOREAN), None);
        // Another song's two-line lyrics.
        assert_eq!(
            with_romanization(&ours, "[00:01.00]사랑해\n[00:01.00]saranghae\n"),
            None
        );
        // The same Korean lines (another upload): nothing romanized.
        assert_eq!(with_romanization(&ours, KOREAN), None);
        // Too few lines paired by time.
        assert_eq!(
            with_romanization(&ours, "[00:01.00]bamhaneurui byeol\n[00:30.00]x\n"),
            None
        );
        // Latin lyrics need nothing.
        let english = online(Some("[00:01.00]Hello\n"), None);
        assert_eq!(with_romanization(&english, "[00:01.00]Hello\n"), None);
    }

    #[test]
    fn plain_lyrics_by_order_or_lyrembeds_two_line_text() {
        let ours = online(None, Some("밤하늘의 별\n작은 노래"));
        let l = with_romanization(&ours, "bamhaneurui byeol\njageun norae").unwrap();
        assert_eq!(
            secondaries(&l),
            [Some("bamhaneurui byeol"), Some("jageun norae")]
        );
        let l = with_romanization(
            &ours,
            "밤하늘의 별\nbamhaneurui byeol\n작은 노래\njageun norae",
        )
        .unwrap();
        assert_eq!(
            secondaries(&l),
            [Some("bamhaneurui byeol"), Some("jageun norae")]
        );
    }

    #[test]
    fn the_best_record_of_the_right_length() {
        let ours = online(Some(KOREAN), None);
        let record = |synced: &str, duration_s| LrclibRecord {
            synced: Some(synced.into()),
            plain: None,
            duration_s,
            instrumental: false,
        };
        let partial = "[00:01.00]bamhaneurui byeol\n[00:04.00]jageun norae\n[00:30.00]x\n";
        let full = "[00:01.00]bamhaneurui byeol\n[00:04.00]jageun norae\n[00:08.00]Only English here\n[00:12.00]dasi mannayo\n";
        let records = [
            record(KOREAN, 200.0),
            record(partial, 200.0),
            record(full, 210.0),
            record(full, 201.0),
        ];
        assert_eq!(pick(&ours, 200.0, &records).as_deref(), Some(full));
        assert_eq!(pick(&ours, 200.0, &records[..2]).as_deref(), Some(partial));
        assert_eq!(pick(&ours, 200.0, &records[..1]), None);
    }

    #[test]
    fn a_synced_version_before_a_plain_one_as_good() {
        let ours = online(Some(KOREAN), None);
        let synced = "[00:01.00]bamhaneurui byeol\n[00:04.00]jageun norae\n[00:08.00]Only English here\n[00:12.00]dasi mannayo\n";
        let plain = "bamhaneurui byeol\njageun norae\nOnly English here\ndasi mannayo\n";
        let record = |synced: Option<&str>| LrclibRecord {
            synced: synced.map(Into::into),
            plain: Some(plain.into()),
            duration_s: 200.0,
            instrumental: false,
        };
        let records = [record(Some(synced)), record(None)];
        assert_eq!(pick(&ours, 200.0, &records).as_deref(), Some(synced));
    }

    #[test]
    fn a_translation_is_no_romanization() {
        let ours = online(Some(KOREAN), None);
        // As many lines, Latin letters, but Spanish or English: not taken.
        let spanish = "[00:01.40]Estrellas del cielo\n[00:04.30]Una pequena cancion\n[00:08.50]Only English here\n[00:12.20]Nos vemos otra vez\n";
        let english = "[00:01.40]Stars of the night sky\n[00:04.30]A little song\n[00:08.50]Only English here\n[00:12.20]See you again\n";
        assert!(with_romanization(&ours, spanish).is_none());
        assert!(with_romanization(&ours, english).is_none());
        // Other systems of romanization are.
        let other_system = "[00:01.40]bamhanŭrŭi pyŏl\n[00:04.30]chagŭn norae\n[00:08.50]Only English here\n[00:12.20]tasi mannayo\n";
        assert!(with_romanization(&ours, other_system).is_some());
        let records = [
            LrclibRecord {
                synced: Some(spanish.into()),
                plain: None,
                duration_s: 200.0,
                instrumental: false,
            },
            LrclibRecord {
                synced: Some(other_system.into()),
                plain: None,
                duration_s: 200.0,
                instrumental: false,
            },
        ];
        assert_eq!(pick(&ours, 200.0, &records).as_deref(), Some(other_system));
    }

    #[test]
    fn japanese_with_kanji_is_checked_by_its_kana() {
        let ours = online(
            Some("[00:01.00]君の声が聞こえる\n[00:05.00]きっと明日も\n"),
            None,
        );
        let romaji = "[00:01.00]kimi no koe ga kikoeru\n[00:05.00]kitto ashita mo\n";
        let english = "[00:01.00]I can hear your voice\n[00:05.00]Surely tomorrow too\n";
        assert!(with_romanization(&ours, romaji).is_some());
        assert!(with_romanization(&ours, english).is_none());
    }
}
