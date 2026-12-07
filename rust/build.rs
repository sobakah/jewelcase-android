//! Builds the Jyutping table (`src/jyutping.rs`) from rime-cantonese's data in
//! `data/jyutping/`: one line per word or character, `word\treading\tfrequency`, sorted by the
//! word's bytes, deflated into `OUT_DIR/jyutping.deflate`. Only the first reading is kept (the
//! one rust-canto, whose rules these are, reads): for a character the most common (no
//! percentage in `chars.tsv` counts as 100 %), for a word the first listed.

use std::collections::HashMap;
use std::io::Write;
use std::path::Path;

fn main() {
    println!("cargo:rerun-if-changed=build.rs");
    println!("cargo:rerun-if-changed=data/jyutping");
    let data = Path::new("data/jyutping");
    let read = |name: &str| {
        std::fs::read_to_string(data.join(name)).unwrap_or_else(|e| panic!("{name}: {e}"))
    };

    // Characters: readings by weight, most common first; equal weights keep the file's order.
    let mut chars: HashMap<String, Vec<(String, u32)>> = HashMap::new();
    for line in read("chars.tsv").lines() {
        let parts: Vec<&str> = line.split('\t').collect();
        let (Some(c), Some(reading)) = (parts.first().and_then(|w| w.chars().next()), parts.get(1))
        else {
            continue;
        };
        let weight = parts
            .get(2)
            .map_or(100, |w| w.replace('%', "").trim().parse().unwrap_or(0));
        let readings = chars.entry(c.to_string()).or_default();
        if !readings.iter().any(|(r, _)| r == reading) {
            let at = readings
                .iter()
                .position(|&(_, w)| w < weight)
                .unwrap_or(readings.len());
            readings.insert(at, ((*reading).to_owned(), weight));
        }
    }
    let mut table: HashMap<String, (String, i64)> = chars
        .into_iter()
        .map(|(c, readings)| (c, (readings[0].0.clone(), 0)))
        .collect();

    // Words of two characters or more: their first reading.
    for line in read("words.tsv").lines() {
        let Some((word, reading)) = line.split_once('\t') else {
            continue;
        };
        if word.chars().count() >= 2 {
            table
                .entry(word.to_owned())
                .or_insert_with(|| (reading.to_owned(), 0));
        }
    }

    // Frequencies, for the words and characters above (the last one listed counts).
    for line in read("freq.txt").lines() {
        let mut parts = line.split('\t');
        if let (Some(word), Some(Ok(freq))) = (parts.next(), parts.next().map(str::parse::<i64>))
            && let Some(entry) = table.get_mut(word)
        {
            entry.1 = freq;
        }
    }

    let mut entries: Vec<(String, (String, i64))> = table.into_iter().collect();
    entries.sort_unstable_by(|a, b| a.0.as_bytes().cmp(b.0.as_bytes()));
    let mut text = String::new();
    for (word, (reading, freq)) in entries {
        text.push_str(&format!("{word}\t{reading}\t{freq}\n"));
    }
    let out = Path::new(&std::env::var("OUT_DIR").expect("OUT_DIR")).join("jyutping.deflate");
    let mut encoder = flate2::write::DeflateEncoder::new(Vec::new(), flate2::Compression::best());
    encoder.write_all(text.as_bytes()).expect("deflate");
    std::fs::write(out, encoder.finish().expect("deflate")).expect("write the table");
}
