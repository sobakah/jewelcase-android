//! Cantonese in Jyutping for the romanization (`cjk.rs`): rime-cantonese's dictionary (CC BY
//! 4.0, as lyrembed's ToJyutping) and rust-canto's segmentation (Vincent Tam, MIT; both in
//! `data/jyutping/`), for runs of Han only. `build.rs` makes the table: one line per word or
//! character, `word\treading\tfrequency`, sorted by the word's bytes. It's unpacked on first
//! use and kept: a few MB, found by binary search (rust-canto's tree of maps took 56).

use std::io::Read;
use std::sync::OnceLock;

const PACKED: &[u8] = include_bytes!(concat!(env!("OUT_DIR"), "/jyutping.deflate"));

struct Table {
    text: String,
    /// Where each line starts.
    lines: Vec<u32>,
    /// The longest word, in characters.
    longest: usize,
}

static TABLE: OnceLock<Table> = OnceLock::new();

fn table() -> &'static Table {
    TABLE.get_or_init(|| {
        let mut text = String::new();
        flate2::read::DeflateDecoder::new(PACKED)
            .read_to_string(&mut text)
            .expect("the Jyutping table is built into the library");
        let mut lines = Vec::new();
        let mut longest = 0;
        let mut start = 0;
        for line in text.split_inclusive('\n') {
            lines.push(start as u32);
            let word = line.split('\t').next().unwrap_or("");
            longest = longest.max(word.chars().count());
            start += line.len();
        }
        Table {
            text,
            lines,
            longest,
        }
    })
}

impl Table {
    /// The line that starts at `start`, without its newline.
    fn line(&self, start: u32) -> &str {
        let rest = &self.text[start as usize..];
        rest.split('\n').next().unwrap_or(rest)
    }

    /// The word's reading and frequency.
    fn get(&self, word: &str) -> Option<(&str, i64)> {
        let found = self
            .lines
            .binary_search_by(|&start| {
                let key = self.line(start).split('\t').next().unwrap_or("");
                key.as_bytes().cmp(word.as_bytes())
            })
            .ok()?;
        let mut parts = self.line(self.lines[found]).split('\t');
        let (_, reading, freq) = (parts.next()?, parts.next()?, parts.next()?);
        Some((reading, freq.parse().unwrap_or(0)))
    }
}

/// The run split into words with their readings (`None`: a character the dictionary doesn't
/// have). rust-canto's dynamic programming: fewest words, then the highest total frequency;
/// on a tie the first found wins, as there (the character alone, then longer words).
pub fn segment(run: &str) -> Vec<(String, Option<&'static str>)> {
    let table = table();
    let chars: Vec<char> = run.chars().collect();
    let n = chars.len();
    let better = |candidate: (usize, i64), current: (usize, i64)| {
        if candidate.0 != current.0 {
            candidate.0 < current.0
        } else {
            candidate.1 > current.1
        }
    };
    let mut best: Vec<(usize, i64)> = vec![(usize::MAX, 0); n + 1];
    let mut track: Vec<(usize, Option<&'static str>)> = vec![(0, None); n + 1];
    best[0] = (0, 0);
    for end in 1..=n {
        // The character alone, with its reading but without its frequency (rust-canto's
        // fallback, for characters the dictionary has no word for).
        let single = table
            .get(&chars[end - 1].to_string())
            .map(|(reading, _)| reading);
        let cost = (best[end - 1].0 + 1, best[end - 1].1);
        if better(cost, best[end]) {
            best[end] = cost;
            track[end] = (end - 1, single);
        }
        for start in (end.saturating_sub(table.longest)..end).rev() {
            if best[start].0 == usize::MAX {
                continue;
            }
            let word: String = chars[start..end].iter().collect();
            if let Some((reading, freq)) = table.get(&word) {
                let cost = (best[start].0 + 1, best[start].1 + freq);
                if better(cost, best[end]) {
                    best[end] = cost;
                    track[end] = (start, Some(reading));
                }
            }
        }
    }
    let mut words = Vec::new();
    let mut end = n;
    while end > 0 {
        let (start, reading) = track[end];
        words.push((chars[start..end].iter().collect(), reading));
        end = start;
    }
    words.reverse();
    words
}

#[cfg(test)]
mod tests {
    use super::*;

    fn readings(run: &str) -> Vec<Option<&'static str>> {
        segment(run)
            .into_iter()
            .map(|(_, reading)| reading)
            .collect()
    }

    #[test]
    fn words_decide_the_reading() {
        assert_eq!(
            readings("我愛你"),
            [Some("ngo5"), Some("oi3"), Some("nei5")]
        );
        // 行 in 銀行 and on its own.
        assert_eq!(segment("銀行")[0].1, Some("ngan4 hong4"));
        assert_eq!(table().get("行").map(|(r, _)| r), Some("haang4"));
        // Two words either way: 學生 is far more frequent than 好學, so 好 + 學生.
        let words: Vec<String> = segment("好學生").into_iter().map(|(w, _)| w).collect();
        assert_eq!(words, ["好", "學生"]);
    }

    #[test]
    fn unknown_characters_have_no_reading() {
        assert_eq!(segment("𰻞"), [("𰻞".to_owned(), None)]);
        assert!(segment("").is_empty());
    }
}
