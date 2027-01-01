# Copied from Jewelcase

Which files here come from Jewelcase (`sobakah/jewelcase`), from which commit, and how they differ. Keep the differences small, and suggest a fix there when a bug fixed here is also Jewelcase's ([docs/for-jewelcase](../docs/for-jewelcase/README.md) holds those waiting). Why copies: DESIGN.md §3.2.

`tools/check-upstream.py` reads both tables and lists Jewelcase's changes since. *Checked* is the Jewelcase commit up to which its changes were read; without one, it's the commit copied from. After reading a change, take it or write down why not, and raise *Checked*.

## Copies

| File here | Jewelcase file | Commit | Checked |
|---|---|---|---|
| `src/library/tags.rs` | `core/src/library/tags.rs` | `a5626de` |  |
| `src/library/flac.rs` | `core/src/library/flac.rs` | `bccc5abd59b6` |  |
| `src/library/titles.rs` | `core/src/library/titles.rs` | `f8ddc0e` |  |
| `src/library/grouping.rs` | `core/src/library/grouping.rs` | `f69434b` |  |
| `src/library/artists.rs` | `core/src/library/artists.rs` | `a5626de` |  |
| `src/matching.rs` | `core/src/matching.rs` | `f8ddc0e` |  |
| `src/lyrics/mod.rs` | `lyrics/src/lib.rs` | `e8a3279` | `59a9492` |
| `src/lyrics/lrc.rs` | `lyrics/src/lrc.rs` | `99252feb5d68` |  |
| `src/lyrics/sources.rs` | `lyrics/src/sources.rs` | `fe45320` |  |
| `src/stats.rs` (part) | `core/src/db/stats.rs` | `a5626de` |  |

Changes left out: 59a9492 in the lyrics (the Cantonese reading; the phone has its own in `cjk.rs`), and 621b5dd, ac5143f, f69434b and eb8eb75 in the statistics (the database half, which isn't copied).

**Not from Jewelcase:** `src/lib.rs` (the functions Kotlin calls), `src/cjk.rs`, `src/jyutping.rs`, `src/romanization.rs`, `src/transliterate.rs` and `build.rs` (romanization, DESIGN.md §8), `src/library/mod.rs` and `tests/`.

## Ports

Kotlin code, and parts of `src/lib.rs`, that follow Jewelcase's Rust name its file in backticks. The script finds them and compares dates. Listed here are those whose Jewelcase file changed later:

| Kotlin file | Jewelcase file | Checked | Changes left, and why |
|---|---|---|---|
| `Crossfade.kt` | `app/src/player.rs` | `eb8eb75` | 7b12023, 8a891fb: the shuffle and the queue view, nothing of the fade; eb8eb75: a streamed song's length from Soloist |
| `ReplayGain.kt` | `app/src/player.rs` | `eb8eb75` | the same; the gain rule is unchanged |
| `SpotifyEdits.kt` | `app/src/spotify/sync.rs` | `f69434b` | e40ab7d: Liked Songs, which the phone had; b611cd5: Liked Songs as a Spotify context, but the phone queues songs; 08a2217: expired pictures, which Coil fetches again by itself; f69434b: a comment |
| `SpotifyApi.kt` | `spotify/src/lib.rs` | `e40ab7d` | e40ab7d: Liked Songs' pages, as the phone's `likedFirstPage` and `likedRest` |
| `ArtistAbout.kt` | `metadata/src/lib.rs` | `e8a3279` | 2e33e84: texts of Spotify artists, which the phone has; e8a3279: Wikidata tells whether an artist sings Cantonese, which the phone doesn't ask |
| `PlaylistFiles.kt` | `core/src/playlist_files.rs` | `f69434b` | f69434b: a comment |
| `SpreadShuffle.kt` | `core/src/spread.rs` | `7b12023` | the same shuffle |
| `StatsDao.kt` | `core/src/db/stats.rs` | `eb8eb75` | eb8eb75: plays no longer go to another album's song of that name, as here in `songsAgain`; plays kept on a Spotify song come back, which the phone never moves there (its plays keep their URI); names beyond ASCII in the picture lookups (here with `lower()`) |
| `LocalPlaylistDao.kt` | `core/src/db.rs` | `eb8eb75` | eb8eb75: a lowercase function for the statistics, nothing of the playlists |
| `lib.rs` | `app/src/spotify/sync.rs` | `f69434b` | `spotify_search_queries` is `search_queries` and `quote`; the ISRC query is made in Kotlin; the rest as for `SpotifyEdits.kt` |

## Differences

### `src/library/tags.rs`

- **Files, not paths.** `read_tags` and `read_front_cover` take `&mut File` (Android hands out
  file descriptors for documents, never paths) and a `hint: Option<FileType>` from the
  document's name, used only when the contents don't tell the type (`read_tagged`, new).
  Every read seeks to the start first: the same file is read for its tags in the scan and
  for its cover when the cover loader shows it.
- `read_file` (Jewelcase's, which reads the tags and `RELEASECOMMENT` in one go) probes the
  open `File` with the hint instead of opening the path. Jewelcase's `probe`, for names that
  don't tell the type, isn't needed: the contents always decide here.
- **Peaks and R128 gains** are read too (`replaygain_track_peak`, `replaygain_album_peak`,
  `r128_track`, `r128_album`, `parse_q78`): Jewelcase leaves them to GStreamer's `rgvolume`,
  which Android doesn't have. `lib.rs` applies Jewelcase's rule (`prefer_replaygain_tags` in
  `core/src/playback.rs`): ReplayGain tags win; R128 alone counts with +5 dB.
- The tests open the file for `read_tags` (`&mut File`, no hint).

### `src/library/flac.rs`

- `stream_length` takes `&mut File` instead of a path and seeks to the start itself.

### `src/library/titles.rs`, `src/library/grouping.rs`, `src/library/artists.rs`

- Unchanged. `artists.rs` gets lyrembed's alias list from the desktop's sync file (docs/SYNC.md;
  empty until a sync brought one). `TrackRecord.path` holds the path below the music folder.

### `src/matching.rs`

- Unchanged. It sits at the crate root as in Jewelcase's `core`, so its
  `crate::library::artists` path holds. `lib.rs` wraps its `MatchIndex` as `LibraryIndex`.

### `src/lyrics/` (Jewelcase's `jewelcase-lyrics` crate)

- `lrc.rs`: unchanged.
- **Sidecars come in as text** (`mod.rs`): `load(file, hint, sidecars, title)` takes an open
  `File` and a `Sidecars { lrc, romanized, txt }` the caller read (Android hands out documents,
  not paths); `load_from` takes the `Sidecars` instead of a path. The tests give the sidecars
  as text and a file that isn't audio.
- `sources.rs`: `sidecar` and `read_text` are gone; `romanized_sidecar(path)` became
  `romanized_sidecar_name(song, names)`, the same rule picking one of the folder's file names;
  `embedded` reads an open `File` (seeking to the start, with the type hint) instead of a path;
  `crate::lrc` is `super::lrc`, as the crate is a module here. The byte order mark of a sidecar
  is taken off where it's read, in `SongLyrics.kt`.

### `src/stats.rs` (Jewelcase's `core/src/db/stats.rs`, the pure part)

- **Only `Summary::new`, `credited`, `tally` and `Kind`**, with the types and the tests of the
  ranking. Not copied: the `Database` methods (the play log is a Room table here, `play_log`).
- `split_streamed` is Jewelcase's split of old plays, whose queries are Kotlin's here.
- `PlayEntry.streamed` says what a negative `track_id` says in Jewelcase.
- The types are UniFFI records; `Trend::Moved(i32)` is `Trend::Moved { places }` (UniFFI enums
  need named fields).
- `PlayEntry.track_id` is the play log's row on the phone, not a library or stream song.

