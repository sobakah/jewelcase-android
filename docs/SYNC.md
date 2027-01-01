# Syncing Jewelcase and Jewelcase Mobile

How the two apps share your choices for songs, ISRCs, lyrics, artist aliases, listening statistics and playlists. They do it with files in a folder both can reach: no server, no pairing, nothing listening on the network. This document is the format for both apps.

The code is in `sync/` here, and in `core/src/db/sync.rs` and `app/src/sync.rs` in Jewelcase. A change to the format needs both, and a new `from-the-desktop.json` for the tests here.

## Files

- Every installation writes one file of its own, `jewelcase-sync-<device>.json`, and reads the others. `<device>` is a random UUID made once per installation.
- A file holds everything its device knows, not only changes. It's written to a temporary file and renamed, so nobody reads half of it.
- A reader skips files it can't read and files of a newer version. Unknown fields are ignored, so fields can be added without a new version.

## Which folder

The folder can be any folder both reach: a cloud folder, one you copy by hand, or one of these.

**On the phone, over USB.** Jewelcase looks in each of the phone's storages, and in their `Music`, `Download` and `Documents` folders, each also with a hidden `.sync` folder. With files in several, the folder with the newest one counts. On a phone, Jewelcase deletes its file and writes it anew instead of renaming. After a rename there, the old name still pointed to the new file, and the next write destroyed it.

**On a NAS.** The desktop uses the NAS's mounted folder and the phone WebDAV. The phone uploads to `<name>.tmp` and moves that into place.

## What each side does

1. It reads the files of the devices you switched on. A device that was just found is off.
2. It merges them by the rules below.
3. It writes its own file from the result.

A device passes on what it merged from others, except plays. To keep a device apart, switch it off on each of the others.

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

`name` is shown in the list of devices. Development builds have names of their own.

**Times:** `written`, `at`, `created` and `modified` are in milliseconds; `checked` and `played` are in seconds.

### Songs from the library

A library song is named by `path`, its path below the music folder with `/`. With it come `isrc` (the first one), `title`, `artist`, `album` and `durationMs`. A reader looks for its own copy in this order:

1. the path,
2. the ISRC,
3. title, artist and length (within 3 seconds), if exactly one file fits.

If none is found, the song isn't in its library.

### `choices`: your choice for a Spotify song

```json
{ "uri": "spotify:track:…", "choice": "file", "at": 1795400000000,
  "file": { "path": "…", "isrc": "…", "title": "…", "artist": "…", "album": "…", "durationMs": 215000 } }
```

| `choice` | Meaning |
|---|---|
| `"file"` | play this file |
| `"spotify"` | always stream |
| `null` | the choice was taken back, and matching decides again |

Per song the latest `at` wins. A choice whose file the reader doesn't have is skipped; a later sync applies it once the file is there. Jewelcase stores choices per playlist entry: it writes the latest one per song and applies a choice to all entries of that song.

### `isrcs`: MusicBrainz's ISRCs per release

```json
{ "release": "<MusicBrainz release ID>", "checked": 1795400000, "isrcs": [[1, 1, "KRA302300001"], …] }
```

Each entry is disc, position and ISRC. Per release the latest `checked` wins, and its list replaces the reader's.

### `lyrics`: LRCLIB's answers for Spotify songs

```json
{ "uri": "spotify:track:…", "checked": 1795400000, "found": true, "synced": "…", "plain": "…",
  "instrumental": false, "romanized": "…" }
```

With `found` false, LRCLIB had none. `romanized` is another version chosen for the romanization; only the phone writes it. Per song the latest `checked` wins.

### `aliases`: names of the same artist

lyrembed's list as text, one group per line (`TOMORROW X TOGETHER = TXT`). Only Jewelcase writes it, because lyrembed doesn't run on the phone. The phone takes the newest.

### `plays`: the listening statistics

```json
{ "id": "<device>:<row>", "played": 1795400000, "msPlayed": 182000, "title": "…", "artist": "…",
  "artists": ["…"], "album": "…", "albumArtist": "…", "genre": "…", "uri": "spotify:track:…", "path": "…" }
```

`artists` lists the artists one by one, `artist` has them joined with ", ". The list is missing where the device only knows `artist`; Jewelcase up to 1.5.1 and Jewelcase Mobile up to 1.5.1 never write it. For a Spotify song a reader then splits `artist`, and takes Spotify's own list when it comes across it.

A device writes only its own plays. A reader adds those whose `id` it doesn't have, and keeps the `id`. Deleting the statistics on a device also remembers the deleted IDs of others, so they don't come back. The other devices keep theirs.

A reader links a play to its own song: by `path`, else by `uri`, else by title and artist. The last also happens later, once the file is there.

### `playlists`: the apps' own playlists

```json
{ "id": "<UUID>", "name": "…", "created": 1795400000000, "modified": 1795400000000,
  "deleted": false, "spotify": "<playlist ID>", "songs": [ { "uri": "spotify:track:…", "path": "…",
  "isrc": "…", "title": "…", "artists": ["…"], "album": "…", "durationMs": 215000, "imageUrl": "…" } ] }
```

- Per playlist the latest `modified` wins and replaces the whole playlist.
- A deleted playlist stays in the file with `deleted` true, so the other side deletes it too.
- A song has a `path`, a `uri`, or both.
- `spotify` is there if the playlist is linked with one on Spotify. The reader links its copy as well and doesn't show the Spotify playlist separately. Only the device where a change was made sends it to Spotify. A file without the field doesn't remove a link.

Spotify's playlists aren't in the files; both apps read them from Spotify.
