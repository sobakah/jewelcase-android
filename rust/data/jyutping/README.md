# Jyutping dictionary

Cantonese readings for Jewelcase Mobile's romanization (`src/jyutping.rs`).

- `chars.tsv`, `words.tsv`, `freq.txt`: from [rime-cantonese](https://github.com/rime/rime-cantonese)
  (release ce0be9e), licensed under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)
  (`LICENSE.txt`), as converted by rust-canto 0.3.4: characters with their readings (a
  percentage for the less common ones), words with their readings, and word frequencies.
  Unchanged.
- The segmentation in `src/jyutping.rs` follows rust-canto 0.3.4 by Vincent Tam (MIT,
  `LICENSE-rust-canto.txt`).

`build.rs` turns them into a sorted table of word, first reading and frequency, compressed into
the library.
