# Syncing Jewelcase and Jewelcase Mobile

The owner's decisions (2026-11-23): the phone and the desktop are brought to the same state
through **sync files in a folder both reach** (a cloud folder kept in step by rclone,
Syncthing, or files copied over USB): no server, no pairing, nothing listening on the network.
Synced: **song choices and ISRCs**, **listening statistics**, **lyrics and artist aliases**,
**local playlists**. Both halves are built (2026-11-23): Jewelcase Mobile's here (`sync/`),
Jewelcase's in its own repository (`core/src/db/sync.rs`, `app/src/sync.rs`, its CONCEPT.md
§6.4). Each side's tests read a file the other side wrote.

## Files

- Every installation writes **one file of its own**, `jewelcase-sync-<device>.json`, into the
  folder the user chose (the phone: Settings → *Sync With the Desktop*, a folder picked with
  the system's picker; the desktop: Preferences → Library → *Jewelcase Mobile*). `<device>` is a random UUID made once per installation and
  kept in its settings. It reads every other `jewelcase-sync-*.json` there.
- **A phone connected over USB** (MTP): Jewelcase looks for another device's sync file in each
  of the phone's storages and their Music, Download and Documents folders (and a hidden `.sync`
  folder in each; with files in several, the folder with the newest one), and offers to sync
  with that folder (or syncs at once with *Sync With a Connected Phone*), reading and writing
  through GIO's `mtp://`. So the phone's sync folder can be one of those, with no cloud folder
  (the owner's way, 2026-11-23: the phone's Music folder, synced over USB).
  Jewelcase doesn't rename on the phone (MTP, or a FUSE path over it): gvfs's MTP backend keeps
  a renamed file's old name pointing at it, so the next write to the temporary file went into
  the real one and the move deleted both. It deletes its file there and writes it anew.
- A file holds **only what its device knows**, the whole of it each time (not changes). It is
  written to `jewelcase-sync-<device>.json.tmp` and renamed into place, so a reader never sees
  half a file (except the desktop's on a phone over USB, above: a reader may then find it
  missing or half-written for a moment, and skips it). A file that doesn't parse, or has a newer `version` than the reader knows, is
  skipped (and said so in the sync's status).
- **When**: at start and when the app comes back (the phone: with its scan, at most every five
  minutes), after a change to something synced (a few seconds later), and *Sync Now* in the
  settings. Reading comes first, then writing, so a file always holds what was merged.
- Times are **Unix milliseconds** (`at`), except where Jewelcase keeps seconds (`played`,
  `checked`: Unix seconds, as both apps store them).
- Nothing here is written into the music folder; neither app writes music files.

## Through the NAS

With a NAS (Jewelcase Mobile's DESIGN.md §4.4), the folder can be a folder on the NAS that both
reach: the desktop through its mounted share (Jewelcase's *Sync Folder*), the phone over WebDAV
(Settings → Sync With the Desktop → *Through the NAS*). The phone lists the folder, reads the
`jewelcase-sync-*.json` files with `GET`, and writes its own with `PUT` to `<name>.tmp`, then
`MOVE` into place (overwriting), so the desktop never reads half a file. Nothing else changes:
the same files, format and merge rules.

## Format (version 1)

```json
{
  "format": "jewelcase-sync",
  "version": 1,
  "device": "3f1c…",
  "name": "Jewelcase Mobile",
  "written": 1795400000000,
  "choices": [ … ],
  "isrcs": [ … ],
  "lyrics": [ … ],
  "aliases": "…",
  "plays": [ … ],
  "playlists": [ … ]
}
```

Unknown fields are ignored, so a later version can add some without breaking older readers.

### Songs from the library

A library song is named across devices by its **path below the music folder** (`path`, with
`/`; the owner's phone holds copies of the desktop's files in the same folders), with what
identifies it otherwise: `isrc` (the first, upper case), `title`, `artist`, `album`,
`durationMs`. A reader finds its own file by the path, else by the ISRC, else by title,
artist and length (within 3 s) when exactly one file fits; else the song isn't in its
library.

### `choices`: the user's choice for a Spotify song

```json
{ "uri": "spotify:track:…", "choice": "file", "file": { "path": "…", "isrc": "…", "title": "…",
  "artist": "…", "album": "…", "durationMs": 215000 }, "at": 1795400000000 }
```

`choice`: `"file"` (*Use Library File…*, or a *Likely* match confirmed: play this file),
`"spotify"` (*Keep Streaming*, *Always Stream From Spotify*), or `null` (the choice was
forgotten: matching decides again). Per URI the **latest `at` wins**, also over a local
choice; a `"file"` choice whose file the reader doesn't have is kept but not used.
Jewelcase keeps its choices per playlist entry: it writes one per URI (the latest of its
entries) and applies a choice to every entry with that URI.

### `isrcs`: MusicBrainz's ISRCs per release

```json
{ "release": "<MusicBrainz release ID>", "checked": 1795400000, "isrcs": [[1, 1, "KRA302300001"], …] }
```

`[disc, position, ISRC]` as both apps store them. Per release the **latest `checked` wins**
(its ISRCs replace the reader's). A release read on one side isn't asked of MusicBrainz again
on the other.

### `lyrics`: LRCLIB's answers for Spotify songs

```json
{ "uri": "spotify:track:…", "checked": 1795400000, "found": true, "synced": "…", "plain": "…",
  "instrumental": false, "romanized": "…" }
```

As LRCLIB answered (`found` false: it had none; asked again after 30 days as on either side);
`romanized`: the other version chosen for the romanization, if any (the phone's; Jewelcase
leaves it out). Per URI the **latest `checked` wins**.

### `aliases`: artist names that are the same artist

lyrembed's list as Jewelcase reads it (`TOMORROW X TOGETHER = TXT`, one group a line, the
text `lyrembed --list-aliases` prints). Written by Jewelcase only (the phone has no lyrembed);
the phone keeps the newest it read and matches with it, so spelling differences make sure
matches as on the desktop.

### `plays`: the listening statistics' log

```json
{ "id": "<device>:<row>", "played": 1795400000, "msPlayed": 182000, "title": "…", "artist": "…",
  "album": "…", "albumArtist": "…", "genre": "…", "uri": "spotify:track:…", "path": "…" }
```

A device writes **its own plays** (not those it read). A reader adds every play whose `id` it
hasn't got (keeping the `id`), so both logs end up with every play, once. *Delete Statistics*
deletes the device's own log and those it read, and remembers to skip the ids it deleted;
the other device keeps its own until deleted there too.

### `playlists`: local playlists

```json
{ "id": "<UUID>", "name": "…", "created": 1795400000000, "modified": 1795400000000,
  "deleted": false, "songs": [ { "uri": "spotify:track:…", "path": "…", "isrc": "…",
  "title": "…", "artists": ["…"], "album": "…", "durationMs": 215000, "imageUrl": "…" } ] }
```

Each local playlist has a UUID made where it was created. Per playlist the **latest
`modified` wins**, the whole playlist (name and songs, in order) replacing the reader's.
`"spotify": "<playlist id>"` (optional) says it is linked with that Spotify playlist (published
with *Create on Spotify*): its songs with a `uri` are that playlist's, the others only in the
apps. A reader links its copy (and shows no separate copy of the Spotify playlist), keeps the
songs' URIs, and leaves sending to Spotify to the device that made the change; a file without
the field doesn't unlink a playlist. A
deleted playlist stays as `"deleted": true` with the time of deletion, so the other side
deletes it too instead of bringing it back. A song is a library song (`path` and what
identifies it, above) or a Spotify song (`uri` with its details); both may be given. Spotify
playlists aren't synced: both apps read them from Spotify.

## What each side does

1. Read the files of the other devices the user switched on (both apps list the devices found,
   each with a switch; a device found starts off, the owner's choice of 2026-11-26), skipping
   unreadable ones and newer versions. A device passes
   on what it merged (all but plays), so keeping a device apart takes turning it off on each.
   The development builds name themselves apart: "Jewelcase (Development)", "Jewelcase Mobile
   Dev".
2. Merge: choices and lyrics by the latest time per URI, ISRCs by release, plays by id,
   playlists by UUID, aliases taken whole (the phone).
3. Write its own file from the merged state (temp file, then rename).
4. Say when it last synced and with which devices (the settings), and what went wrong.
