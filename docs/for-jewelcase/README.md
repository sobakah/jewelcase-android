# Corrections that Jewelcase needs too

Jewelcase Mobile 1.5.0 fixed many bugs. This compares each fix with Jewelcase's code at `35e1b56` (1.4.2), for the session that works there. Nothing in Jewelcase has been changed.

- **[tests.patch](tests.patch)**: 11 tests for points 1 to 9. Each fails at `35e1b56`.
- **[fixes.patch](fixes.patch)**: trial fixes, on top of the tests. With them 9 of the 11 pass, and so do all existing tests of `core`, `lyrics` and `nas`. Points 7 and 9 have none.

The trial fixes show that an approach works; they aren't finished. The app crate was neither built nor run, and nothing was tried in the running program.

```sh
# in Jewelcase's repository
git apply ../jewelcase-android/docs/for-jewelcase/tests.patch
cargo test -p jewelcase-core -p jewelcase-lyrics -p jewelcase-nas --no-fail-fast
git apply ../jewelcase-android/docs/for-jewelcase/fixes.patch
```

Before a point is fixed, check that the code is still as described. "Phone" names the commit in `jewelcase-android`; `git show <commit>` there has the reason and the test. Delete this folder when all points are settled.

## Shown by a test

### 1. An edit made while a playlist is read is undone

- **Where:** `read_items` in `app/src/spotify/sync.rs:961`, `set_spotify_items` in `core/src/db/spotify.rs:373`.
- **What happens:** the sync looks for waiting changes, then reads the songs for seconds, then stores them. An edit made in between waits in the outbox, but its effect is overwritten here until it has been sent.
- **Worse, by reading only:** the new snapshot is stored as well. `send_changes` then takes the positions of a waiting move or put-back as current, and Spotify may move the wrong song.
- **Fix tried:** `set_spotify_items` stores nothing while the playlist has waiting changes. The old snapshot stays, so the playlist is read again later.
- **Phone:** bbfdc15. Its second case, a change also *sent* during the reading, can't happen here, as jobs run one at a time.

### 2. After an interrupted scan, new songs have no album

- **Where:** `scan` and `read_files` in `core/src/library/scanner.rs:80`.
- **What happens:** songs are stored in batches of 100, albums and search only at the end. If the app ends in between, the next scan finds nothing changed and doesn't group. The songs stay out of albums and search until something else changes or *Rescan Library* is used. The very first scan isn't affected.
- **Fix tried:** clear the stored fingerprint (`library-grouped-with`) right before songs are stored, moved or deleted. Not earlier: a file that can't be read counts as changed in every scan, and `a_scan_without_changes_doesnt_regroup` then fails.
- **Phone:** abe950b, with one transaction for both.

### 3. A WebDAV answer about another folder offers every copy for removal

- **Where:** `propfind` in `nas/src/webdav.rs:204`.
- **What happens:** entries outside the folder asked for are dropped. Behind a proxy that rewrites paths the listing is empty, and every pulled copy counts as gone from the NAS. The user is asked first, and the files go to the trash.
- **Fix tried:** such an answer is a `DavError::Answer`. The folder itself may come without its final slash.
- **Phone:** 31b3d2d.

### 4. The pull goes on when the NAS is gone

- **Where:** `run` in `nas/src/pull.rs:294`.
- **What happens:** every error counts as one file's. With the NAS switched off, each remaining file waits up to 15 seconds for a connection.
- **Fix tried:** end at the second file in a row without an answer, or at a refused login. What's finished stays recorded.
- **Still to do:** a connection lost while reading becomes `PullError::Failed` in `fetch` and isn't counted.
- **Phone:** 0595c0b.

### 5. A byte order mark costs the first synced line

- **Where:** `read_text` in `lyrics/src/sources.rs:63`.
- **What happens:** programs on Windows often start a text file with U+FEFF, which `trim()` keeps. The line `[00:01.00]…` after it isn't recognised.
- **Fix tried:** remove it in `read_text`. `core/src/playlist_files.rs` does so already.
- **Phone:** 31d425d.

### 6. Names are compared without case only from A to Z

Three places miss "Björk" for "BJÖRK":

| Where | Effect |
|---|---|
| `find_track`, `core/src/db/sync.rs:606` | a song from the phone's sync file isn't found by title and artist |
| `known_albums`, `core/src/db/new_releases.rs:96` | an album in the library isn't recognised among the new releases |
| `search`, `core/src/db.rs:1599` | words of one or two letters ("öl" for "ÖL"); longer ones use the index and are fine |

- **Fix tried:** `ulower` on both sides, and `instr` instead of `LIKE` in the search.
- **Phone:** 6ef88d4, b485751.

### 7. A folder of the mounted NAS that can't be read counts as gone

- **Where:** `walk_into` in `nas/src/folder.rs:42`.
- **What happens:** it logs a warning and goes on, so the folder's copies are offered for removal, as in point 3.
- **Idea, not tried:** collect such folders and leave what's below them out of `gone`, as the library's scan does with `unavailable`. Failing the whole pull would be wrong: one folder without permission would block it for good.
- **Phone:** has no counterpart; found while comparing.

### 8. Spotify versions of library songs are never cleared

- **Where:** `SPOTIFY` in `core/src/db/online_cache.rs:74`.
- **What happens:** `spotify_track` holds Spotify's title, artist and address for library songs. It's missing from the list, so *Kept on This Computer* neither counts nor clears it, and it doesn't go after a month as CONCEPT.md §9.10 says of Spotify's data.
- **Fix tried:** one more `part`, dated by `checked`. Songs are then searched for again when needed, which costs requests.
- **Phone:** 484f165.

### 9. "Tyler, The Creator" becomes "Tyler"

- **Where:** `stream_track` in `core/src/db/spotify.rs:857`.
- **What happens:** the album artist of a streamed song is the text before the first comma. It reaches other programs through MPRIS (`app/src/mpris.rs:200`). Matching isn't affected, because `artist_keys` compares the parts and the whole.
- **Idea, not tried:** keep the whole name if it's a known one (`known_artist_names`), or store the first artist with the song.
- **Phone:** bcfd136.

## Found by reading only

### 10. An error while a folder is listed deletes its songs

- **Where:** `walk` in `core/src/library/scanner.rs:326`.
- **What happens:** a folder that can't be opened is handled. But an error partway through the listing (`entries.flatten()`) or for a single file (`file_type`, `metadata`) is passed over, and the songs concerned are removed from the library. A network share that drops out during a scan could cause it.
- **Idea:** put the folder, or the file, into `unreadable`. `walk_into` in `nas/src/folder.rs` has the same gap.
- **Phone:** a7be1a0 is similar, for a folder that can't be listed at all.

### 11. A wait for the playlists stops the rest of the sync

- **Where:** `sync_all` in `app/src/spotify/sync.rs:701`.
- **What happens:** if reading the list of playlists fails, the sync ends before Liked Songs, saved albums and followed artists. Spotify blocks each kind of request on its own, and the function already allows for that further down, when a playlist's *songs* are refused.
- **Phone:** 0734c37. When the computer is offline, ending is still right.

### 12. Minor

- **Sooner retry:** `retry_later` keeps a timer that is already set, even if it's hours away and the new reason is short. A new edit sends the changes anyway. Phone: e68b97a.
- **Missing ISRC:** after an edit whose result agrees with Spotify's, `read_items` stores only the snapshot. A library song just added keeps no ISRC in its entry. Phone: 2902546.
- **Own sync file:** `read_files` in `app/src/sync.rs` also reads the file this computer wrote, only to skip it. Slow on a phone connected by USB. Phone: 6dcfec8.
- **File names in the pull:** `.jcpull-` in front can make a name longer than the 255 bytes allowed, and a music folder on FAT or exFAT refuses some characters. Phone: 60a9d65.

## For the owner to decide

New in Jewelcase Mobile, not in Jewelcase:

- Up to 20 popular songs on an artist's page instead of 5 (c494ede; `SHOWN` in `app/src/widgets/popular_songs.rs`).
- A setting for what tapping a popular song does, so it needn't replace the queue (9fbc267, 3337337).
- Liked Songs in *Add to Playlist…* (5ac3f0b). Jewelcase shows them read-only.

## Compared, nothing to do

These needn't be checked again:

- **Already right in Jewelcase:** the cause named for unreadable files (a2870af, which came from there), going on with the scan after one (f62bdd6), albums compared only with the artist's (2b1cdcb), restoring the queue (88b7bd2, 34cab42) and rewinding it at its end (250c2e7), staying logged in after failures (40676ad, 3ad85f1), Spotify's blocks known before the first request (51ded00), a full sync soon after a failure (26983f4), album crossfade (133526d).
- **Can't happen there:** a song listed twice, in a playlist (b6d4936), the review of likely matches (a295a35) or the search (91d0609): rows go by position, not by a key. Pausing or skipping a Spotify song that is still starting (13a252b, 99d0b93).
- **Names of Spotify's artists stay on purpose** when the rest is cleared: the statistics need them. Don't copy that part of 484f165.
- **Only the phone:** the remaining fixes concern Android's screens, permissions, storage and services, App Remote, or features Jewelcase doesn't have.
- **Not compared:** whether a Spotify page that is open goes blank when Spotify's data is cleared (f85c11d).
