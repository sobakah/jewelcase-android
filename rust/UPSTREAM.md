# Copied from Jewelcase

The files here that come from Jewelcase (`sobakah/jewelcase`), the commit they were copied
from, and how they differ. `src/library/` mirrors Jewelcase's `core/src/library/`, so the
copies keep their `super::` paths. Keep the differences small; when a bug fixed here is a bug in
Jewelcase too, suggest the fix there (DESIGN.md §3.2).

`tools/check-upstream.py` lists Jewelcase's changes to these files since then (`--diff` shows
them, `--ours FILE` this copy's own differences) and the Kotlin ports below. *Checked* is the
Jewelcase commit up to which its changes were read and taken or left (the reason in *Ports* or
under *Differences*); empty: the commit copied from. Raise it after reading a change.

| File here | Jewelcase file | Commit | Checked |
|---|---|---|---|
| `src/library/tags.rs` | `core/src/library/tags.rs` | `5d5b2e18a013` |  |
| `src/library/flac.rs` | `core/src/library/flac.rs` | `bccc5abd59b6` |  |
| `src/library/titles.rs` | `core/src/library/titles.rs` | `bccc5abd59b6` |  |
| `src/library/grouping.rs` | `core/src/library/grouping.rs` | `bccc5abd59b6` |  |
| `src/library/artists.rs` | `core/src/library/artists.rs` | `bccc5abd59b6` |  |
| `src/matching.rs` | `core/src/matching.rs` | `99252feb5d68` |  |
| `src/lyrics/mod.rs` | `lyrics/src/lib.rs` | `e8a3279` | `59a9492` |
| `src/lyrics/lrc.rs` | `lyrics/src/lrc.rs` | `99252feb5d68` |  |
| `src/lyrics/sources.rs` | `lyrics/src/sources.rs` | `99252feb5d68` |  |
| `src/stats.rs` (part) | `core/src/db/stats.rs` | `8544d30` | `ac5143f` |

Changes read and left: `lyrics/src/lib.rs` 59a9492 (the Cantonese reading: the phone has its
own in `cjk.rs`); `core/src/db/stats.rs` 621b5dd and ac5143f (the database half, not copied).

## Ports

Kotlin code and parts of the UniFFI front (`src/lib.rs`) that follow Jewelcase's Rust (they
name the file in backticks; the script finds them). Only those whose Jewelcase file changed after the Kotlin file was written are listed;
the script reads the others by date.

| Kotlin file | Jewelcase file | Checked | Changes left, and why |
|---|---|---|---|
| `Crossfade.kt` | `app/src/player.rs` | `8a891fb` | 7b12023, 8a891fb: the shuffle and the queue view, nothing of the fade |
| `ReplayGain.kt` | `app/src/player.rs` | `8a891fb` | the same; the gain rule unchanged |
| `SpotifyEdits.kt` | `app/src/spotify/sync.rs` | `08a2217` | e40ab7d: Liked Songs on the desktop (the phone had them); b611cd5: Liked Songs as a Spotify context (the phone queues songs, no contexts); d358022 taken, in `SpotifySync` (2026-12-11); 08a2217: expired playlist pictures downloaded again (the phone's come through Coil by URL, fetched again by themselves) |
| `SpotifyApi.kt` | `spotify/src/lib.rs` | `e40ab7d` | e40ab7d: Liked Songs' pages, as the phone's `likedFirstPage`/`likedRest` |
| `ArtistAbout.kt` | `metadata/src/lib.rs` | `e8a3279` | 2e33e84: Spotify artists' bios (the phone has them); e8a3279: Wikidata says whether a Spotify song's artist sings Cantonese, not on the phone (its Spotify songs' Chinese reads by itself or by the user's choice) |
| `SpreadShuffle.kt` | `core/src/spread.rs` | `7b12023` | the same shuffle, made the same day |
| `lib.rs` | `app/src/spotify/sync.rs` | `08a2217` | `spotify_search_queries`: `search_queries` and `quote`, ported 2026-12-11 for *Use Spotify Version* and the Popular section; the ISRC query stays the Kotlin callers'; 08a2217 as for `SpotifyEdits.kt` |

Not copied: `src/cjk.rs` (Japanese and Chinese romanization, the phone's own, modelled on
lyrembed's `text.py`, not Jewelcase code: kakasi and pinyin crates), `src/jyutping.rs` and
`build.rs` (Cantonese: rime-cantonese's data and rust-canto's segmentation, `data/jyutping/`), `src/lib.rs` (the UniFFI
front, including the gain rule below and the Spotify search's queries, Ports above), `src/library/mod.rs`
(only `TrackRecord`, as in Jewelcase's `library/mod.rs`), `tests/` (new tests on generated
media). `matching.rs` sits at the crate root as in Jewelcase's `core`, so its
`crate::library::artists` path holds.

## Differences

### `src/library/tags.rs`

- **Files, not paths.** `read_tags` and `read_front_cover` take `&mut File` (Android hands out
  file descriptors for documents, never paths) and a `hint: Option<FileType>` from the
  document's name, used only when the contents don't tell the type (`read_tagged`, new).
  Every read seeks to the start first: the same file is read for its tags in the scan and
  for its cover when the cover loader shows it.
- `read_file` (Jewelcase's, which reads the tags and `RELEASECOMMENT` in one go) probes the
  open `File` with the hint instead of opening the path.
- **Peaks and R128 gains** are read too (`replaygain_track_peak`, `replaygain_album_peak`,
  `r128_track`, `r128_album`, `parse_q78`): Jewelcase leaves them to GStreamer's `rgvolume`,
  which Android doesn't have. `lib.rs` applies Jewelcase's rule (`prefer_replaygain_tags` in
  `core/src/playback.rs`): ReplayGain tags win; R128 alone counts with +5 dB.
- The test `every_isrc_of_a_file` opens the file for `read_tags` (`&mut File`, no hint).

### `src/library/flac.rs`

- `stream_length` takes `&mut File` instead of a path and seeks to the start itself.

### `src/library/titles.rs`, `src/library/grouping.rs`, `src/library/artists.rs`

- Unchanged. `artists.rs` gets lyrembed's alias list from the desktop's sync file
  (docs/SYNC.md; empty until a sync brought one); its `tracing` lines go nowhere. `TrackRecord.path` holds the path below the music
  folder (grouping uses only its folders).

### `src/matching.rs`

- Unchanged. `lib.rs` wraps its `MatchIndex` as `LibraryIndex`, with the aliases from the
  desktop's sync file. Without them an artist spelt another way ("TXT" for "TOMORROW X
  TOGETHER") makes a match *Likely* at best, and the user decides. The ISRCs passed in are the file's, else MusicBrainz's.

### `src/lyrics/` (Jewelcase's `jewelcase-lyrics` crate)

- `lrc.rs`: unchanged.
- **Sidecars come in as text** (`mod.rs`): `load(file, hint, sidecars, title)` takes an open
  `File` and a `Sidecars { lrc, romanized, txt }` the caller read (Android hands out documents,
  not paths); `load_from` takes the `Sidecars` instead of a path. The tests give the sidecars
  as text and a file that isn't audio.
- `sources.rs`: `sidecar` and `read_text` are gone; `romanized_sidecar(path)` became
  `romanized_sidecar_name(song, names)`, the same rule picking one of the folder's file names;
  `embedded` reads an open `File` (seeking to the start, with the type hint) instead of a path;
  `crate::lrc` is `super::lrc`, as the crate is a module here.

### `src/stats.rs` (Jewelcase's `core/src/db/stats.rs`, the pure part)

- **Only `Summary::new`, `tally` and `Kind`**, with the types and the two tests of the ranking
  (`most_played_first_with_the_change_since_before`,
  `known_bands_stay_whole_and_each_artist_counts_once`), unchanged. Not copied: the
  `Database` methods (the play log is a Room table here, `play_log`).
- The types are UniFFI records; `Trend::Moved(i32)` is `Trend::Moved { places }` (UniFFI enums
  need named fields).
- `PlayEntry.track_id` is the play log's row on the phone, not a library or stream song.

