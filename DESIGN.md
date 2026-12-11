# Jewelcase Mobile: Design

Status: **1.2.0 released** (2026-12-10): phases 0 to 5 built and tried on the phone, and the
owner's features after them (§9, §11). This
document is the plan a session starts from; decisions marked *(decided)* were made with the
owner, the others are proposals and can still change. When something is built, the matching section gets an *As built* note,
the way Jewelcase's CONCEPT.md does.

## 1. What it is

An Android music player for the owner's Pixel 11 Pro that does on the phone what makes
Jewelcase worth having on the desktop:

- **Your Spotify playlists, played from your own files where you have them.** A playlist
  entry whose song is in the local library plays from the file; the rest stream through
  Spotify, all in one queue.
- **Lyrics the way Jewelcase shows them**: synced, dual-line (original and romanization), with
  the same layout setting, and LRCLIB for Spotify songs.

It works *in the spirit of* Jewelcase, not as a copy of it *(decided)*. For local-only
playback, apps such as Oto Music are already good enough. What none of them do is fill
Spotify playlists with your own files. That gap is what this app is for.

### 1.1 Goals

1. Spotify playlists (owned and collaborative) and Liked Songs, with each entry played from
   the library when a local copy matches.
2. A mixed queue: local files through the app's own player and Spotify songs through the
   Spotify app, handed over song by song without the user noticing.
3. Synced and dual-line lyrics from the files (sidecars, tags), LRCLIB for Spotify songs.
4. A local library to browse (albums, artists, songs), small but done well.
5. A native Pixel app in Google's current design language (Material 3 Expressive, §7).

### 1.2 Not in scope (for now)

- Rebuilding the desktop: no new-releases feed (later, low priority), no smart
  shuffle or song analysis, no visualizer, no companion tools (cdport, lyrembed, tag editors).
- **Writing music files**: never, as in the whole family. Lyrics, tags and covers are read
  only.
- Syncing music to the phone. How the files get there is the owner's business (§4.1); the app
  reads one folder.
- Syncing state with the desktop app, for now. Both read the same Spotify account, and each
  keeps its own database (a sync is in §11).
- Other streaming services, the Play Store, tablets and foldables (it must not *break* on
  them, §7.8, but it isn't designed for them).

Candidates for later are in §11.

## 2. Platform

| | |
|---|---|
| Device | Google Pixel 11 Pro: 6.3" LTPO OLED, 1280 × 2856, 1–120 Hz, Tensor G6. About 427 dp wide at the default display size (measured: density 480) |
| OS | Android 17 (API 37), released 2026-06-16 |
| `minSdk` | 35 (Android 15). It only has to run on the owner's phone; 35 still lets an emulator image run without the newest system image |
| `targetSdk` / `compileSdk` | 37 |
| Language | Kotlin (current stable, K2) |
| UI | Jetpack Compose with Material 3 (`androidx.compose.material3`, the expressive APIs), through the Compose BOM |
| Playback | AndroidX Media3: ExoPlayer, `MediaSessionService`, `MediaController` |
| Spotify | Web API (playlists, library, search), and the Spotify Android SDK's **App Remote** for playback (§5) |
| Storage | Room (SQLite) for the database, DataStore for settings |
| Shared code | a Rust library (`rust/`) with Jewelcase's matching and lyrics code, called through UniFFI (§3.2) |
| Build | Gradle (Kotlin DSL, version catalogue), Android Gradle Plugin; `cargo-ndk` for the Rust part |

**Check before building:** library versions move fast. Read the current Compose Material3
release notes for which expressive components are stable. Some were promoted in 1.4 and 1.5;
anything still marked `@ExperimentalMaterial3ExpressiveApi` is fine to use but should be noted.
Also read the Media3 release notes and the Spotify `android-sdk` releases. Use current stable
versions. Don't copy version numbers from this document; it names none on purpose.

*As built (2026-11-22):* AGP 9.5.2 on Gradle 9.9.2 (run on Java 25), Kotlin 2.4.21 (AGP 9's
built-in Kotlin; only the Compose compiler plugin is applied), Compose BOM 2026.11.01 with
Material3 1.5.0. **compileSdk is 37.2**: Compose 1.13 refuses anything below 37.1. targetSdk
stays 37. The versions live in `gradle/libs.versions.toml`, read from the Maven repositories.

Android 17 behaviour for apps targeting 37 that matters here: local network access is blocked
by default (the pull from the NAS asks for `ACCESS_LOCAL_NETWORK`, §4.4; debug builds' stand-in
server on 10.0.2.2 needs it too, §10), and orientation/resizability can't be opted out of on
large screens (§7.8).

## 3. Architecture

```
┌──────────────────────────── app (Kotlin) ────────────────────────────┐
│ ui/        Compose screens, theme (Material 3 Expressive)            │
│ playback/  PlaybackService (MediaSessionService) ── MixedPlayer      │
│              ├─ LocalPlayer: ExoPlayer (+ ReplayGain processor)      │
│              └─ SpotifyPlayer: App Remote (Spotify app plays)        │
│ library/   folder scan (SAF), Room entities and DAOs                 │
│ spotify/   login (PKCE), Web API client, playlist sync               │
│ matching/  runs the Rust matcher, keeps decisions                    │
│ lyrics/    sources, LRCLIB client, cache                             │
│ settings/  DataStore                                                 │
└──────────────┬───────────────────────────────────────────────────────┘
               │ UniFFI (JNA), pure functions, no state
┌──────────────┴───────── rust/ (jewelcase-mobile-core) ───────────────┐
│ tags:     read a file descriptor with lofty → title, artists, ISRC,  │
│           ReplayGain/R128, embedded lyrics, cover presence           │
│ matching: compare(local, remote) → Sure | Likely | none              │
│ lyrics:   LRC parse, pairing, romanization merge, instrumental check │
└──────────────────────────────────────────────────────────────────────┘
```

### 3.1 Kotlin side

The app is one Gradle module to begin with (`app/`), split only when the build gets slow. It
uses plain constructor injection and one `AppContainer` built in `Application.onCreate`: no
DI framework until there's a reason. The UI is ViewModels with `StateFlow`, and one-way data
flow from Room to the screens.

### 3.2 Why Rust for tags, matching and lyrics *(proposal)*

These parts carry Jewelcase's hard-won rules, and Jewelcase has them in Rust with tests:

- `core/src/matching.rs`: ISRC, then title, artist and duration. Version notes must agree
  ("Inst.", "Live", "Remix", "Sped Up", "Japanese ver.", "Acoustic"), within ±3 s for a sure
  match and ±10 s for a likely one.
- `core/src/library/titles.rs` and `core/src/library/artists.rs`: title cleaning, `feat.`
  parts, bracketed localized subtitles, splitting joint credits ("A, B & C") and artist
  aliases (an abbreviation and the full name count as one artist).
- `lyrics/` (`lrc.rs`, `sources.rs`, `lib.rs`): LRC with duplicate timestamps (±50 ms), the
  non-Latin line as primary (`unicode-script`), romanized sidecars (`Song.ja-Latn.lrc`,
  `.romaji.lrc`), `LYRICS-ROMANIZED`, and the instrumental rules.
- **lofty** reads exactly what the owner's library holds: ISRCs in FLAC `ISRC`, ID3 `TSRC` and
  the iTunes `xid ` atom (`label:isrc:<ISRC>`; MP4 `ISRC` freeform atoms too, as lyrembed
  writes them), every ISRC of a file (a recording often has several), lyrics in `USLT`/`SYLT`/`LYRICS`/`©lyr`,
  ReplayGain and R128 tags. Android's own MediaStore exposes none of that, and Media3's
  metadata extraction drops some of it (whether it keeps `xid ` and `©lyr` is unverified).

The plan: **copy** those files into `rust/` (they depend on `jewelcase-core` internals and
GStreamer, so they can't be used as a dependency as they stand). Keep the differences small,
and note the Jewelcase commit they came from in `rust/UPSTREAM.md`. Jewelcase's tests come
along. A later shared crate in the Jewelcase repository, without GTK and GStreamer, would end
the copying, but that is a change in Jewelcase and only happens when the owner asks.

The Rust side is **pure functions** (input in, result out, no database, no threads), which
keeps the UniFFI interface small:

```rust
fn read_tags(fd: i32, file_name: String) -> Result<Tags, TagError>;   // fd from ParcelFileDescriptor
fn compare(local: LocalTrack, remote: RemoteTrack, aliases: Aliases) -> Option<Confidence>;
fn load_lyrics(embedded: Option<String>, lrc: Option<String>, romanized_lrc: Option<String>,
               txt: Option<String>, title: Option<String>) -> LyricsState;
fn parse_online_lyrics(synced: Option<String>, plain: Option<String>) -> LyricsState;
```

The sidecar files are read in Kotlin (they come through the Storage Access Framework) and
passed in as strings, so the Rust side never needs paths.

*As built (phase 0, 2026-11-22):* the crate is `rust/` (`jewelcase-mobile-core`, UniFFI
0.32, lofty 0.25 as in Jewelcase). Gradle builds it: `cargoNdk<Variant>` runs cargo-ndk
(NDK r30) for arm64-v8a and, in debug builds, x86_64, and `uniffiBindings` generates the Kotlin
bindings (package `io.github.sobakah.jewelcase.mobile.core`) from a host build in UniFFI's
library mode. Both land in `app/build/generated/`, nothing generated is committed. JNA comes as
its `.aar`. So far only `read_tags` exists: `tags.rs` and `flac.rs` are copied, changed only to
read a `File` instead of a path (`rust/UPSTREAM.md`). The descriptor is `dup`ed, so the caller
keeps and closes its own. UniFFI note: an error variant can't have a field called `message`
(it collides with the Kotlin exception's).

**Cost:** the build needs rustup with the Android targets (`aarch64-linux-android`, and
`x86_64-linux-android` for the emulator), the NDK, `cargo-ndk` and `uniffi-bindgen`. Fedora's
`rust` package has no Android targets. **Fallback:** if the toolchain proves troublesome in the
first spike (§9, phase 0), port those parts to Kotlin with the same tests, and read tags with
Media3's `MetadataRetriever`, provided the tag spike shows it finds the ISRCs and lyrics.

## 4. Local library

### 4.1 The music folder

- The user picks **one folder** with the system folder picker (`ACTION_OPEN_DOCUMENT_TREE`).
  The app keeps the persisted permission and reads everything below it through
  `DocumentsContract`. That covers sidecar `.lrc`/`.txt` files and cover images, which
  `READ_MEDIA_AUDIO` would not show. No *All files access*. Since the pull from the NAS
  (§4.4) the permission includes writing, which only the pull uses.
- The owner copies the library into the phone's shared **Music** folder (internal storage,
  `Music/`), so the picker opens there (`EXTRA_INITIAL_URI` for the Music folder) and the first
  start suggests it. Copied files are rarely changed, so the scan on start (§4.2) is enough;
  no file watching. The copy on the phone has no sidecar `.lrc` files
  (phase 0); the lyrics are embedded. Sidecars are still read when present.
- Other players on the phone (Oto Music) index the same folder through MediaStore. That
  doesn't matter: both only read.
- Formats: whatever ExoPlayer plays. The owner's library is FLAC, M4A (AAC/ALAC) and MP3.

### 4.2 Scanning

- A full walk on first start. After that, a walk on start and when the app comes back to the
  foreground (at most every few minutes), comparing each document's `last_modified` and size
  with the database. Only new or changed files are read with `read_tags`. The library is about
  700 songs, so a full walk should take seconds; measure it.
- Album grouping follows Jewelcase's album-artist rule (CONCEPT.md §3.3): `ALBUMARTIST` decides,
  then the folder.
- Covers: the embedded picture or `cover.jpg`/`folder.jpg` in the album folder, decoded at the
  size shown (Coil with a custom fetcher for document URIs and embedded pictures). An embedded
  picture asked for at 600 px or less comes from a small copy in the cache folder
  (`CoverThumbnails`, a JPEG of at most 600 px a side); the scan deletes the copies of songs
  that changed or went.
- **R128 rule from Jewelcase**: R128 gain tags are ignored when ReplayGain tags exist (some of
  the owner's cyanrip rips have R128 tags 10 dB too high).

### 4.3 Data model (Room)

```
track(id, document_uri, relative_path, mtime, size,
      title, artist, album_artist, album, disc_no, track_no, year, duration_ms,
      isrc, format, rg_track_db, rg_album_db, rg_track_peak, rg_album_peak,
      has_embedded_lyrics, cover_key)
album(id, title, album_artist, year, cover_key)          -- derived during the scan
artist_alias(name, key)                                   -- for matching, from the tags

spotify_playlist(id, name, owner_id, owned, collaborative, snapshot_id, image_url,
                 items_hidden,                             -- others' playlists: 403 in Development Mode
                 position)                                 -- order from /me/playlists
playlist_item(playlist_id, position, spotify_uri, title, artists, album, duration_ms, isrc,
              added_at, local_track_id NULL,
              match_state)   -- local | matched | likely | spotify_only | pinned_spotify | unavailable
match_decision(spotify_uri, local_track_id NULL, decision) -- the user's yes/no, survives re-reads
liked_song(...)                                            -- same shape as playlist_item, "Liked Songs"

lyrics_cache(key, source, text, fetched_at)                -- LRCLIB answers, misses included
mb_release(release_id, fetched_at, ok)                     -- MusicBrainz lookups done (§5.4)
mb_isrc(release_id, disc_no, track_no, isrc)               -- their ISRCs, joined to track by
                                                           --   mb_album_id, disc_no, track_no
queue_entry(position, kind, local_track_id, spotify_uri, origin)   -- restored at start
```

Every schema change is a new Room migration, tested with Room's `MigrationTestHelper`. **A
migration is never edited once a build has run it** (Jewelcase's rule, learnt the hard way).

*As built (phase 1):* `library/db/`. Version 1: `track` (every tag the grouping needs, the
gains and peaks, the document URI, `coverKey`), `album` (with `groupKey` for editions),
`album_track`, `album_artist`. Version 2: `queue_entry` (as above) and `queue_state` (one row:
index, position, shuffle, repeat), by Room's automatic migration. The schemas are exported to
`app/schemas/`; `MigrationTest` checks every step. Not built yet: `artist_alias`, the Spotify
tables, `lyrics_cache`.

*As built (phase 2):* version 4 (automatic migration, new tables only): `spotify_playlist`
(with `readSnapshotId`, the snapshot whose songs are stored, and `itemsHidden`),
`playlist_item` (songs only; episodes are left out, so positions may have gaps),
`spotify_match` (the best library copy per Spotify URI, redone after every change),
`match_decision` (`library` with a track, or `spotify`), `mb_release`, `mb_isrc`. **Liked
Songs is a row of `spotify_playlist`** (id `liked`, position −1) with its songs in
`playlist_item`, not a table of its own: one code path for both. Where a song plays from is
worked out when shown (`matching/Source`): the user's decision, then the match; a decision
for a file that's gone is dropped at the next matching.

*As built (2026-11-22), version 5:* every ISRC of a song, as Jewelcase's migration 034:
`track.isrcs` (all of the file's; `isrc` stays the first) and `mb_isrc` with one row per ISRC
(the ISRC is part of its key). The migration marks files with an ISRC as changed, so the next
scan reads them again, and empties `mb_release` and `mb_isrc`, so MusicBrainz is asked again
(one request per album, only for albums with songs still lacking an ISRC).

*As built (phase 1), scanning (§4.2):* the folder is kept (DataStore and the persisted read
permission); `Scanner` walks it, reads only new and changed files (path, modification time,
size) four at a time, removes gone ones, gives every file its cover key, and groups the albums
again (Rust `group_albums`, Jewelcase's `grouping.rs` and `titles.rs` unchanged) when anything
changed. Covers: the embedded picture (`e:<document>`, read in Rust when shown), else
cover/folder/front.jpg|jpeg|png|webp in the album folder (`f:<document>`), Jewelcase's order.
Scans run at start and when the app comes back after five minutes (`ProcessLifecycleOwner`).
700 generated songs on the emulator: first scan 1.8 s, an unchanged folder 0.6–0.8 s (the
walk). Not built: the 0.4 s rule for the loading indicator, the artist page's songs on other
albums, aliases.

### 4.4 The pull from the NAS *(the owner, 2026-12-01; built the same day)*

The owner's decisions: the phone **mirrors the whole library** from the NAS (2026-11-30), may
**write files** once it syncs with the NAS (2026-11-30: it "only copies whole files from the NAS
and deletes only its own copies"), and the transfer is the app's own, **no Syncthing or other
sync app** on the phone (2026-12-01; CLAUDE.local.md: no Google Drive or other sync app). The
NAS side is the nas-services repository's (`docs/jewelcase-mobile.md`; an `rclone serve
webdav` container behind its Caddy).

- **WebDAV over HTTPS** (`nas/WebDav.kt`, OkHttp: Android's HttpURLConnection refuses
  `PROPFIND` and `MOVE`), Basic login with the phone's own user on the NAS; the password
  encrypted like the Spotify tokens (`NasPassword`). The music folder is listed in one
  `PROPFIND` with `Depth: infinity` (rclone answers it with the whole tree); a server that
  refuses it (403, 400, 405, 501) or answers one level only is walked a level at a time
  (`Depth: 1`). Names starting with a dot are left out, as the scan does. Certificates: the platform's trust manager over the system's authorities plus the ones
  chosen in Settings (PEM, kept in DataStore), for a home server's own authority such as Caddy's.
- **The plan** (`PullPlan`), worked out before anything is written: a NAS file is
  *up to date* when the record of what the pull wrote (`PulledFiles`, a JSON file of the app's)
  has its size and date and the phone's copy its size; *adopted* (counted as pulled, not
  downloaded) when it's on the phone already without a record, with the same size and no older
  than the NAS's (the hand-made copy); else *downloaded*. Pulled files gone from the NAS are
  offered for deleting (only those: never a file the pull didn't write), and forgotten when
  they're gone from the phone too. Paths are relative to the music folder, as SYNC.md names
  songs.
- **The run** (`Puller`): room first (the downloads minus what they replace and what's
  downloaded already, plus 1 GB kept free), else nothing is written. Each file goes into
  `.jcpull-<name>` beside its place (hidden: the scan skips it), with `Range` from the part's
  end when the part is of the same version (its size and date are recorded when it starts;
  `If-Range` alone can't tell a part of an older version), checked against the listed size,
  then renamed into place over the old copy (`SafPullTarget`, the Storage Access Framework,
  as the sync folder writes). The record is saved after each file.
- **When**: *Pull From the NAS* in Settings, first a check (what's new, how much), then the
  pull as a **user-initiated data transfer job** (`PullJobService`, Android 14+: it goes on in
  the background, with a notification, on an unmetered network; stopped by Android, it runs
  again and resumes; *Stop the Pull* ends it). The library scans afterwards.
- **Android 17's local network permission** (`ACCESS_LOCAL_NETWORK`, runtime, in the Nearby
  devices group) is asked in Settings → NAS; below Android 17 it doesn't exist.
- **The music folder's write permission**: the folder is taken with reading and writing since;
  a folder chosen before has reading only, and Settings → NAS asks to choose it again.
- **The sync through the NAS** (`NasSyncFolder`, docs/SYNC.md): the same files in the NAS's
  sync folder, written with `PUT` to `<name>.tmp` and `MOVE`d into place.

*As built (2026-12-01)*: tested with a WebDAV stand-in in the JVM tests (listing, Basic login,
`Range`/`If-Range`, `PUT`/`MOVE`, HTTPS with a test authority; the plan's rules; resuming a
broken download from its offset; a part of an older version started again; no room, nothing
written; only own copies deleted), on the emulator against `rclone serve webdav` over HTTPS
with a scratch authority (check, pull of 5 files with names with umlauts, `&` and `%`, all
identical to the NAS's; a tag change pulled again; a deleted file's copy deleted after the
dialog; sync files through the NAS both ways). Tried on the phone against the owner's NAS (the
owner, 2026-12-11). Not tried: a pull Android stops midway (the resume is tested on the JVM). Two things found there: Android's XML parser
lacks the JDK's DOCTYPE feature (`WebDavParserTest`, instrumented), and rclone keeps directory
listings for 5 minutes unless `--dir-cache-time` is short (the NAS's compose file sets it).
Open: the pull runs only when started (no automatic pull on home Wi-Fi yet).

*Speed (2026-12-03; the owner found the check and the start of a pull slow on the phone)*: an
index file in the sync folder was considered and not built: something on the NAS would have to
write it after every change (rclone only serves files), and a stale one would hide changes;
`Depth: infinity` gives the same list in one request, always current. The plan lists the NAS
and the phone at the same time. `SafPullTarget` keeps each folder's listing and the folder IDs
for the pull (one object per pull) and reads a folder again only after writing into it: before,
every step of every file (its part's size, writing, renaming) listed its folder and each folder
above it, and the room check did that for every file before the first download. Measured on the
emulator against `rclone serve webdav` over HTTPS (451 generated songs and covers in 56 folders,
three 40 MB files): a full pull 28.7 s → 17.4 s (time outside the transfers 25 s → 14 s); a
pull of 20 changed files 1.9 s → 0.9 s, the room check 327 ms → 1 ms, the first file done after
414 ms → 77 ms. The NAS's listing itself took about as long (0.6 s), almost all of it the TLS
handshake with the scratch rclone (500 ms, the certificate check 3 ms), so the gain over the
phone's Wi-Fi, a round trip per folder before, isn't measured here. Found on the way: `If-Range`
was written with RFC 1123's formatter ("Thu, 3 Dec"), which Go's servers don't parse, so from
the 1st to the 9th a resumed download started over (`httpDate` writes the fixed form now; the
stand-in compares in its own format); and a progress report arriving after *Stop the Pull* left
Settings showing the pull as running (`PullStatus`).

## 5. Spotify

### 5.1 Constraints (checked 2026-11-22)

From Spotify's February and March 2026 changes for Development Mode apps (blog post of
2026-02-06, the February 2026 migration guide and the March 2026 changelog):

- The app owner needs **Premium**. New Development Mode apps get 5 users, and all
  restrictions apply from the start. Apps created before 2026-02-11 keep their endpoint access
  for now (the endpoint changes were postponed for existing integrations).
- `GET /playlists/{id}/items` replaces `/tracks`, and answers with entries only for playlists
  the user **owns or collaborates on**. Others' playlists give names only (Jewelcase sees 403).
- `GET /me/playlists`, `GET /me/tracks` (Liked Songs) and `GET /me/albums` remain.
- `GET /search` returns at most 10 results, and without `market=from_token` (Jewelcase saw 403
  with it). `GET /tracks/{id}` remains; the batch `GET /tracks` is gone. `external_ids.isrc`
  was removed in February and restored in March.
- `/artists/{id}/top-tracks`, the batch endpoints, `popularity` and others are gone.
- Saving moved to `PUT`/`DELETE /me/library` with URIs.
- **The request allowance is the account's, not the client ID's** (Jewelcase measured this
  on 2026-11-20). The phone and the desktop draw on the same allowance, so keep requests few:
  re-read a playlist only when its `snapshot_id` changed, and an artist's releases only as the
  desktop does (§5.3, *As built*: one page when the page opens, kept a week).

Nothing found says App Remote changed in 2026. It is the most important thing to verify
(§9, phase 0).

### 5.2 Client ID and login *(proposal)*

- *As built:* the owner created a new client ID for the phone (2026-11-22), with the redirect
  URI, the debug package and its SHA-1, and Web API and Android ticked; the login works with it
  (§9, phase 0). The proposal was:
- **Use the owner's existing client ID** (the one Jewelcase uses) rather than creating a new
  one. It may be one of the grandfathered apps, and a new one starts fully restricted. Add to
  it in the dashboard:
  - the redirect URI `jewelcase-mobile://callback` (check that Spotify still accepts custom
    schemes for mobile apps);
  - the Android package `io.github.sobakah.jewelcase.mobile` with the SHA-1 fingerprints of
    the debug and release signing keys (App Remote checks them);
  - **Android** as an API/SDK used by the app.
- Like Jewelcase, the client ID is entered by the user in Settings, with step-by-step setup
  instructions (Jewelcase's are in `app/src/spotify/` and Preferences → Spotify). It is never
  built into the APK.
- Web API login: Authorization Code with PKCE in a Custom Tab, returning through the redirect
  URI. Scopes: `playlist-read-private`, `playlist-read-collaborative`, `user-library-read`, and
  `app-remote-control` (plus `streaming` if App Remote asks for it). Editing playlists: §5.5,
  with the `*-modify` scopes.
- Tokens (access and refresh) are stored encrypted with a key in the Android Keystore
  (AndroidX `security-crypto` is deprecated; use Tink or a small Keystore AES-GCM wrapper).
  The app never logs them.
- App Remote connects with the same client ID and redirect URI. The Spotify app must be
  installed and logged in; on first connect it shows its own consent screen.

*As built (phase 2):* Settings → Spotify: the client ID (a dialog with the steps, showing the
redirect URI, the app's package and its signing certificate's SHA-1, read from the installed
app), Connect / Disconnect, the account's name, and whether the Spotify app is installed.
Tokens: `KeystoreTokenStore`, AES-GCM under a key in the Android Keystore, in the no-backup
folder; a file that no longer decrypts counts as logged out. The access token is refreshed
before it expires and once on a 401; a refused refresh (400) logs out and Settings says to
connect again. Changing the client ID disconnects. Disconnect forgets the playlists, not the
decisions (they're about songs).

### 5.3 Reading the library

- On start (at most hourly) and on pull-to-refresh: `GET /me/playlists`. Then
  `/playlists/{id}/items` only for playlists whose `snapshot_id` changed. Liked Songs comes
  from `GET /me/tracks` (it has no snapshot, so read its first page and compare
  `added_at`/`total` before reading everything).
- Others' playlists are listed with a note ("Spotify doesn't share this playlist's songs with
  apps") instead of looking empty. Jewelcase does the same.
- Each entry is matched (§5.4) as it's stored. All entries are matched again after a library
  scan that changed something, so a newly copied album takes over its Spotify entries.

*As built (phase 2):* `spotify/SpotifySync` and `SpotifyApi` (plain Kotlin, tested against a
stand-in server). At start and when the app comes back, at most hourly (the time is kept),
after a login, and on pull-to-refresh: the list, then the songs of playlists whose snapshot
differs from the stored one, then Liked Songs' first page (50), read in full only when its
snapshot (total, newest song's time and URI) changed. Nothing changed costs two requests.
Others' playlists are asked once per snapshot; a 403 marks them hidden. Jewelcase's request
rules: a 401 refreshes once, a 429 up to 10 s is waited out once, a longer one blocks that
kind of request (`requestKind`) until it's over, kept across restarts; requests are counted
by kind in the log after every sync (`JcSpotify`). A rate limit, the network or a lost login
ends a sync; what was read stays. Both 2026 shapes (`items`/`item` and `tracks`/`track`) are
read, relinked songs keep the playlist's URI. Matching runs after the sync (the matcher takes
tens of milliseconds for the stand-in's songs against 707 files).

*As built (2026-11-22), Spotify's albums and artists* *(the owner's choice: as on the desktop,
CONCEPT.md §9.8, discographies included)*: `spotify/SpotifyShelves`. With each sync, after the
playlists: the saved albums (`/me/albums`) only when their first page changed (the total, the
newest), the followed artists (`/me/following`, by cursor; scope `user-follow-read`, added, so
older logins get *Connect Again*; a 403 is no error). Saved albums the library has are left
out (Jewelcase's `same_album` in Rust: barcode, else artists and title, else artists, year,
song count and a word of the title), again after each scan; followed artists whose name is a
library artist's too. Room version 9: `spotify_album`, `spotify_artist`,
`spotify_artist_release`. In the Library: *Saved on Spotify (N)* after the albums and
*Followed on Spotify (N)* after the artists, folded by default and remembered. A Spotify album
opens as an album page (`/albums/{id}`, its songs kept 90 days, `spotify_album_songs`, Room
version 20; songs the matcher is sure of
play from the files, the rest stream); a Spotify artist page shows picture, genres, Albums and
EPs & Singles: the first 10 releases when it opens (`/artists/{id}/albums`, one request, kept a
week), *Show All N Releases* for the rest, "Read from Spotify …" with *Ask Spotify Again*. A
library artist followed under the same name gets "On Spotify" with the releases the library
lacks. Tried on the emulator against a stand-in.

*As built (2026-11-26), saving and following* *(the owner asked; Jewelcase's CONCEPT.md §9.8)*:
*Save* (+, a check once saved) after Shuffle on a Spotify album's page; *Follow* / *Following*
under the name on a Spotify artist's page and on a library artist's page when the app knows a
Spotify artist of that name (`ShelfDao.knownNamed`: followed, opened or found). Both are an
expressive `ToggleButton` (`ui/spotify/SpotifyLibraryButton`), shown while connected, waiting
while the request runs. `PUT`/`DELETE /me/library?uris=spotify:album:…|spotify:artist:…`
(`SpotifyApi.setInLibrary`; the per-type endpoints went in February 2026); the change is stored
at once (`SpotifyShelves.setSaved`/`setFollowed`: saved or followed just now comes first, as in
Jewelcase's `set_position`) and a toast says so; the button is its own undo (the phone has no
snackbars). Opening a page asks `GET /me/library/contains` once per album or artist while the
app runs (`checkSaved`/`checkFollowed`, as Jewelcase does when a page opens), since the Spotify
app may have changed it since the last sync; a change made here counts as asked. Scope
`user-follow-modify` joins `SpotifyAuth.ADDED` (*Connect Again*); saving albums uses
`user-library-modify`, already asked for. A 403 says to connect again. Unfollowing a library
artist's Spotify artist drops "On Spotify" from their page (it follows the followed artist), the
button stays. Tested with `FakeSpotify` and Room's queries (`ShelfDaoTest`); tried on the
phone by the owner against Spotify (2026-11-26).

*A code review (2026-11-26) fixed:* an artist page asking `/artists/{id}` twice
(its releases and its check together; `SpotifyShelves.artist` takes a lock of its own); a
check's answer arriving after a Save or Follow here undoing it (a change made here drops the
check's answer); a Save or Follow left unstored when the page closed while it was sent (sent
and stored `NonCancellable`); a refused check (4xx) asked again each time the page opened;
Follow on a library artist picking any of several unfollowed Spotify artists of the name (now
only a followed one or the only one known, `ShelfDao.knownNamed`; the page keeps the artist
it showed, so an unfollow can be undone: `keepShown`); an answer that isn't JSON crashing the
app (`SpotifyApi.readable`: an `IOException`, for every request); a tap on a cover label
while it fades out showing the labels again (`CoverLabelsTest`). Each with a test that fails
without its fix. Tried on the phone by the owner after these fixes (2026-12-11).

*As built (2026-11-22), sorting:* Jewelcase's `album-sort` (artist, then year, then title;
title; year, newest first; date added) and `artist-sort` (name; date added, an artist's being
their first album's), each Spotify shelf sorted by the same rule on its own (Rust `sort_key`
for Spotify's names; date added is Spotify's order); the Playlists tab in Spotify's order or by
name, Liked Songs first. One `SortMenu` (the sort symbol, the choice checked) in the Library
bar (by view) and the Playlists bar. Others' playlists (not owned, so Spotify shares only their
names) fold at the end of the Playlists tab, *Others' Playlists (N)*, remembered (Jewelcase's
`show-followed-playlists`).

### 5.4 Matching

The same rules as Jewelcase (CONCEPT.md §9.5 and §9.7), run by the Rust `compare`:

1. Same ISRC → **Sure**: plays from the file without asking.
2. Title (cleaned, version notes agreeing), artist (through aliases) and duration within
   ±3 s → **Sure**. Within ±10 s, or a weaker title or artist agreement → **Likely**.
3. Several local copies → the one on the album the Spotify entry names, else the best format
   (FLAC > M4A > MP3).
4. **Likely** matches are offered on the playlist screen: one banner per playlist, "3 songs
   may be in your library", opening a sheet with *Play From Library* / *Keep Streaming* per
   song. Answers go into `match_decision` and are kept across re-reads.
5. Per song (long press or ⋮): *Use Library File…* (pick a local song), *Always Stream From
   Spotify* (`pinned_spotify`), *Go to Album*.

**MusicBrainz ISRCs** *(decided, 2026-11-22)*: fewer than one song in ten on the phone carries
an ISRC (§9, phase 0), so rule 1 would hardly ever apply. As Jewelcase does (CONCEPT.md §9.5,
*As built*): for library songs without an ISRC whose album has a `MUSICBRAINZ_ALBUMID` (the
cyanrip rips have one), **one request per album**,
`https://musicbrainz.org/ws/2/release/<id>?inc=recordings+isrcs&fmt=json`, matched to the
songs by disc and track number. On the desktop this found ISRCs for nearly nine in ten songs
that lacked one.
- Kept in the database (`mb_isrc`, §4.3), **never written to the files**. An ISRC the file
  carries wins. When lyrembed and cdport write ISRCs into the files one day (their CLAUDE.md,
  Open items), this simply finds less to do.
- Each album once; asked again after half a year, and when its release ID changes. At most
  one request a second (MusicBrainz's rule), a `User-Agent` naming the app and its source URL
  (no personal details). A 503 waits and tries later.
- Only with *Online* on (§7.3). It runs after a library scan that found such albums, before
  matching, and all entries are matched again afterwards. Costs nothing from Spotify's
  allowance.
- `read_tags` passes `MUSICBRAINZ_ALBUMID` (the copied `tags.rs` reads it as `mb_album_id`).

*As built (phase 2):* Jewelcase's `matching.rs` copied unchanged (`rust/UPSTREAM.md`); Rust
`LibraryIndex` (its `MatchIndex`) is built from every library song with the file's ISRC, else
MusicBrainz's, and finds the best copy for each Spotify song in one call (`find_all`). **No
aliases on the phone** at first: lyrembed's list isn't there, so "TXT" for "TOMORROW X
TOGETHER" is *Likely* at best (the user confirms once). *Later:* the desktop sync brings the
list (§10, the desktop sync). The
playlist page has the *Likely* banner and sheet (*Play From Library* / *Keep Streaming*), and
per song ⋮ *Use Library File…* (a library search starting from the Spotify title; *Use
Automatic Match* forgets the choice) and *Always Stream From Spotify* (checked while on).
MusicBrainz: `matching/MusicBrainz` and `IsrcLookup` as described above, after the sync and
after a scan that changed something, and when *Online* is turned on; only release IDs that are
MusicBrainz IDs are sent; a 404 counts as looked up (asked again after half a year), a busy
MusicBrainz (503 three times) or the network ends the round. *Online* is off until answered
once: a card on the Playlists tab asks, Settings → Online has the switch. Android 17 blocks
the network for apps in the background, so a round cut short when the app leaves goes on the
next time.

*As built (2026-11-22), several ISRCs:* a recording often has several (a reissue, another
label), and lyrembed and cdport now write every ISRC MusicBrainz knows into the files. Taken
from Jewelcase (commit `99252feb5d68`): the copied `tags.rs` reads all of a file's ISRCs, the
match index and `compare` take any of them, and the MusicBrainz parser keeps all of a
recording's. Matching gets the file's ISRCs, else MusicBrainz's.

### 5.5 Editing Spotify playlists *(design, 2026-11-23; the owner: "like the desktop")*

Jewelcase's model (CONCEPT.md §9.6, its `app/src/spotify/sync.rs` and `core/src/db/spotify.rs`),
in three stages, each committed on its own:

1. **Editing one's own Spotify playlists** (owned or collaborative; rename only the owner's):
   - *Scopes*: `playlist-modify-private`, `playlist-modify-public`, `ugc-image-upload`,
     `user-library-modify` join `SpotifyAuth.ADDED`, so Settings asks to *Connect Again*.
     *As built (2026-11-26, the owner asked):* the app says so at its start too, a toast once
     the stored login is read (`SpotifyAccount.needsConnectAgain`, `SpotifyAuth.lacksAdded`,
     the rule Settings uses).
   - *Requests* (Development Mode keeps them): add `POST /playlists/{id}/items {uris, position}`
     (≤ 100 a call); remove `DELETE /playlists/{id}/items {items:[{uri}], snapshot_id}` (Spotify
     removes every copy of a URI: the others are added back at their places); move `PUT
     /playlists/{id}/items {range_start, insert_before, range_length, snapshot_id}`; rename `PUT
     /playlists/{id} {name}`; the snapshot `GET /playlists/{id}?fields=snapshot_id`. Writes are a
     request kind of their own, so a long 429 on them doesn't stop reading.
   - *Optimistic, then an outbox*: an edit changes the mirror (`playlist_item`) at once and queues
     an op in `spotify_outbox` (Room; JSON as Jewelcase's: `add {uris, position, after, sent}`,
     `remove {uris, restore}`, `move {start, before, length, uri, after}`, `rename {name}`). Ops
     name the song they follow (`after`), so they can be placed again when the playlist changed
     elsewhere (the desktop).
   - *The sender*: 4 s after the last edit, one playlist at a time; with positional ops it asks
     for the snapshot and, when it differs, reads the items and places each op again; sends them
     in order, then reads the playlist back and compares: equal, only the snapshot is kept; else
     Spotify's version is taken ("“{}” was changed elsewhere — merged"). An add whose answer got
     lost (no answer, 5xx) is marked and checked before it goes again; a refusal (4xx but 401 and
     429) drops the op and applies its intent again by URI; offline, 429 and 5xx keep the outbox
     and try again after 60 s or Retry-After. A playlist with changes waiting isn't re-read by
     the playlists sync (that would undo them in the mirror).
   - *A library song added to a Spotify playlist* needs its Spotify version (Jewelcase's
     `find_version`): a sure match or the user's choice already known, else a cached answer, else
     a search (`isrc:` first, then title and artist, as Jewelcase's; at most a few requests a
     song, 250 ms apart), kept per song (a Room table; not found asked again after 30 days). Sure:
     added. Likely: asked first ("On Spotify as “{title} — {artist}”?"). None: not added, said so.
   - *The page*: per song *Remove From Playlist*; *Change Order on Spotify* (the drag handles,
     moves held until *Done*); *Rename on Spotify…* (the owner's only); the source line says
     "sending changes to Spotify…" or "{n} changes waiting". *Add to Playlist…* lists one's own
     Spotify playlists after the phone's. Others' playlists stay read-only ("Only its owner can
     change this Spotify playlist").
2. **Create on Spotify** from a local playlist, which stays linked (as Jewelcase's published
   playlists: a local playlist with a Spotify id, songs not on Spotify kept "only on the phone"),
   and the sync format's link (`"spotify": "<playlist id>"` on a playlist), so that neither app
   shows a published playlist twice (today a playlist published on the desktop comes to the phone
   both as a synced local playlist and as a Spotify playlist). Changes Jewelcase too.
3. **The cover** (`PUT /playlists/{id}/images`, a JPEG of at most 640 px and 190 KB) and **Remove
   from Spotify…** (`DELETE /me/library?uris=spotify:playlist:<id>`: delete one's own, unfollow
   others').

*As built (stage 1, 2026-11-23):* `SpotifyApi`'s changes (`send`, kind "playlists changes"),
`SpotifyEdits` (the outbox in Room version 16, the sender, Jewelcase's op JSON; the playlists
sync keeps a playlist with changes waiting), `SpotifyVersions` (the search for a library song,
its answers in `spotify_version`, Room version 17; a result counts when the library's matching
takes it for that very file). The page: *Remove From Playlist*, *Change Order on Spotify* (the
shared drag handles, a banner with *Done*), *Rename on Spotify…* (the owner's), the line of
changes waiting; *Add to Playlist…* lists one's own Spotify playlists ("From Spotify"), finds
library songs first ("Finding the songs on Spotify…"), asks about likely ones (*Probably the
Same Song*, unticked) and says how many aren't on Spotify; the sender's messages are toasts.
Android's `HttpURLConnection` sends a DELETE's body (an emulator test keeps it so).

*As built (stage 2, 2026-11-23):* `local_playlist.spotifyId` and `spotifySnapshot` (Room version
18). `LinkedPlaylists`: *Create on Spotify…* plans (each song's URI, else `SpotifyVersions`),
asks ("4 of 7 songs were found on Spotify", likely ones to tick), creates the playlist (`POST
/me/playlists`, private, "Made with Jewelcase"), adds the songs in one request, stores the
mirror and the link. The Spotify playlist stays in `spotify_playlist`/`playlist_item` (stage 1's
mirror), hidden from the Spotify lists; the local playlist is the one shown. An edit here
(`LocalPlaylists.afterEdit`) makes the mirror follow (`SpotifyEdits.follow`: removals, then from
the start moves or additions, each an outbox op), library songs added since looked up first
(sure ones only; the rest only on the phone), a rename going along. After a playlists sync or a
send, a linked playlist whose mirror has a snapshot it hasn't followed yet takes Spotify's
version in (`LinkedPlaylists.merged`: Spotify's order, the phone's own rows kept by URI and copy,
songs only on the phone after the song they followed). The sync file's `spotify` field carries
the link both ways (docs/SYNC.md; a file without it doesn't unlink). Tried on the emulator
against a stand-in: a playlist of 7 created with its 4 songs found, a removal here reaching
Spotify, a song added on Spotify taken in with the phone's own songs in place, the playlist
shown once. Jewelcase reads and writes the link too (its commit "Show a playlist published to
Spotify once, also from the phone"): its own copy of a linked Spotify playlist goes, the songs
keep their URIs.

*After the code review (2026-11-23):* *Create on Spotify…* links the playlist as soon as Spotify
made it and sends its songs through the outbox (`follow`), so a lost connection or a page left
leaves no unlinked copy behind. An edit here and Spotify's version taken in share one lock, and
an edit while the playlist's changes go out waits for them (it was dropped and then undone). A
link from the desktop (no snapshot followed yet) has its Spotify playlist read again first,
since the phone's copy may be older than the desktop's version. A Spotify playlist gone from
the list unlinks its local playlist (as Jewelcase's `forget_spotify_playlists`). The sender:
a new edit no longer cuts off a send under way (an addition went twice), the songs' own
snapshot (`readSnapshotId`) decides whether the playlist changed elsewhere, an addition waits
as ops of at most 100 songs, an edit and its ops are stored together, one playlist that can't be
read no longer holds back the others, and a cover never answers busy. Left as on the desktop:
a lost answer to an addition of a song the playlist already had drops it when found there.
Tried on the phone by the owner after these fixes (2026-12-11).

*As built (stage 3, 2026-11-23):* *Change Cover…* on one's own Spotify playlist (the owner's,
`ownerId`) and on a linked one (with the phone's own cover): `PlaylistCovers.forSpotify`, at most
640 px, quality lowered from 90 to 40 until 190 KB, queued as an outbox op (`cover`, the JPEG as
base64), the snapshot asked afterwards and the playlists read again for Spotify's image. *Remove
from Spotify…* (`SpotifyRemoval`, `DELETE /me/library`): one's own deleted ("Delete “…” on
Spotify?", the 90 days), others' unfollowed, *Keep It as a Local Playlist* (on for one's own)
when its songs are readable; its changes waiting dropped, a linked playlist unlinked and kept,
the playlists sync passing over it for 10 minutes; 403 asks to connect again. Tried on the
emulator against a stand-in: a cover sent as base64 JPEG, an own playlist deleted on Spotify and
kept as a local one. Tried on the
emulator against a stand-in: rename, remove, a held move, adding an album (three songs known
from their matches, one found by one search; sent as one addition).
## 6. Playback

### 6.1 The mixed player

`PlaybackService` is a `MediaSessionService` with **one** `MediaSession`. Its player is a
`MixedPlayer`, a Media3 `SimpleBasePlayer` that owns the queue and delegates each song:

- **Local song** → `LocalPlayer` (ExoPlayer, playing the document URI).
- **Spotify song** → `SpotifyPlayer`: App Remote `play(uri)`. Its `PlayerState` subscription
  gives position, pause and track changes. The position is interpolated between events for the
  progress bar and the lyrics.

The system media controls, lock screen, Bluetooth buttons and Pixel's *Now Playing* chip all
see one session, which shows the current song whichever side plays it.

**Handover** (the core of the app, and its biggest risk), modelled on Jewelcase's Soloist
handling (CONCEPT.md §9.7 and the `soloist/` crate):

- Spotify song → next song: when App Remote reports the track ended, Jewelcase's queue
  decides what plays next, not Spotify's autoplay. "Ended" can show up as a track change, or a
  pause near the end. The spike must find out how reliably. Spotify then pauses, and the next
  song starts on its side.
- To shorten the gap between two Spotify songs, the next one may be queued in Spotify
  (`queue(uri)`), as Jewelcase does with Soloist. Its limits too: Spotify's queue can't be
  cleared, so hand over only one song at a time.
- Local song → Spotify song: ExoPlayer ends, App Remote plays the URI. Expect a gap of up to a
  second; measure it. Preparing in advance isn't possible.
- **Audio focus**: when the Spotify app starts playing, ExoPlayer loses focus. That loss is
  expected and must not count as a user pause. When a local song starts, the app takes focus
  and Spotify pauses by itself. Ignore focus loss while the hand-off is in progress, and
  otherwise treat it normally (calls, navigation prompts).
- **Choices made in the Spotify app** (the user skips or picks a song there while a Spotify
  song plays): following Jewelcase's rule, a different song started with more than 15 s of
  ours left is the user's choice. The app lets go and shows "Playing in Spotify" until its own
  queue is started again.
- **Spotify Connect**: if the Spotify app is controlling another device (a speaker, the
  desktop's Soloist), App Remote plays there. Show that ("Playing on …") rather than hide it.
  Local songs still play on the phone.
- The Spotify app shows its own media notification while it plays. Two notifications for a
  moment are acceptable; look for a way to avoid them in the spike, but don't fight the system.

*As built (phase 0 spike, 2026-11-22, the owner's phone, Spotify 9.2.0.2053, App Remote
0.8.0):* App Remote works with a new Development Mode client ID once the dashboard holds the
debug package and its SHA-1 (the dashboard didn't save the package entry at first, and the
error was then `UserNotAuthorizedException`, "Explicit user authorization is required", with
no consent screen: check the dashboard first when that comes). Connecting took 0.4–0.5 s;
commands are acknowledged in 15–80 ms (pause up to 300 ms); a song plays 140–320 ms after
`play(uri)`.
- **How an end looks** (a song started with `play(uri)`, so nothing follows in Spotify's
  context): about 1 s before the stated duration, a state with speed 0 while not paused; then
  a state with no track, twice; then the same song again, paused at 0. A skip gives the same
  sequence mid-song, so what's left of the song tells them apart. With the next song in
  Spotify's queue (`queue(uri)`), the next song's state comes instead. No autoplay came.
  `EndDetector` (`spotify/`) holds these rules, with tests replaying the phone's sequences:
  speed 0 within 2 s of the end, or no track / another song with at most 15 s left → ended;
  more left → the user's choice, and the app lets go.
- **Hand-over Spotify → Spotify** by `play(next)` on the detected end: the next song played
  175–242 ms after the detection, which itself comes about 1 s before the stated end. To the
  owner's ears the song ended cleanly, nothing cut (one song tried; listen again with songs
  that end loud, without a fade, in phase 3).
- Ours paused and resumed: no end detected. Another song chosen in the Spotify app with
  127 s left: the user's choice. With the app in the background or the phone locked, events
  kept coming and the hand-over ran (the process was alive; the real app keeps it alive with
  its media service).
- Notifications: only Spotify's media notification showed (the spike has no media session).
- Not tested yet: Spotify Connect to another device, audio focus against a local player, the
  local ↔ Spotify gap (phase 3, with ExoPlayer).

*As built (phase 3, 2026-11-22; on the emulator against fakes, not yet on the phone):*
`playback/MixedQueue` holds the queue and the hand-over as plain logic (JVM-tested with fake
sides); `MixedPlayer` (Media3 `SimpleBasePlayer`, `@UnstableApi`) makes the session's player of
it; `ExoLocal` is ExoPlayer with the current file and the next one lined up when it is a file
too (gapless as before); `spotify/SpotifyRemote` is App Remote (connects when a Spotify song is
to play, holds commands until then, passes every state to `EndDetector` through the queue).
- **Hand-overs**: file → Spotify: ExoPlayer is *stopped* first (it gives up the audio focus, so
  Spotify taking it is never seen as a pause), then `play(uri)`. Spotify → Spotify: `play(next)`
  on the detected end, no `queue(uri)` (Spotify's queue can't be cleared). Spotify → file:
  ExoPlayer starts and takes the focus, Spotify pauses itself; skipping away from a Spotify song
  pauses it. A seek before Spotify reports the song playing waits for that.
- **Pauses made outside the app** (Spotify's notification, the Spotify app, a call): Spotify's
  state is mirrored into the queue, except within 1.5 s of our own command (its echo).
- **A lost connection** *(2026-11-26; the owner saw playback stop with an error now and then
  while looking at the Spotify app, Play continuing it after a moment; the error itself was no
  longer in the phone's log)*: App Remote's connection that worked and drops while a Spotify
  song plays for the queue (`MixedQueue.playsSpotify`) is made again by itself, at most once a
  minute (`ReconnectRule`: a connection that drops each time it comes up is an error, not an
  endless restart of the Spotify app), commands waiting meanwhile, a pause too (Spotify still
  plays our song); only when that fails too is it the player's error. Logged as "connection lost" / "connecting again" (`JcAppRemote`). A guess at the
  cause until the log shows it.
- **The user's choice in Spotify** (another song with more than 15 s of ours left): the queue
  lets go, pauses at that position and the player shows *Playing in Spotify*; Play starts ours
  again there. **Moving Spotify to another device** (the phone, 2026-11-22) reports no song for
  a moment, then ours at 0:00 paused, then ours where it was within a tenth of a second; a skip
  in Spotify starts the same way and then reports nothing more. So a moment without a song
  with more than 15 s left waits up to 2 s (`EndDetector.settle`): ours back where it was is a
  move and the queue keeps following; another song, or nothing, is the user's choice. Every
  App Remote state is logged (`JcAppRemote`, debug). Tried on the phone (2026-11-22): moves to
  the computer and back are followed, Play starts at once on either device.
- **Errors** (no Spotify app, not logged in, App Remote refused, connection lost) stop the
  queue with the reason in the player; Play tries again; Next goes on to the next song.
  *(2026-12-03)* A pause or seek Spotify refuses is no error (`MixedQueue.spotifyCommandFailed`):
  the owner saw playback stop with "Unable to pause" when a Spotify song should have handed
  over. A refused pause leaves Spotify playing, which its states show (and a library song
  starting takes the focus anyway); as an error it stopped whatever came next, also when it
  arrived after the queue had moved on to another Spotify song. The phone's log had rotated
  (its buffer held about a minute), so which hand-over sent that pause isn't known.
- **Spotify Connect** *(the owner's choice, 2026-11-22: ask once, show it)*: App Remote can't
  tell the device. When the queue starts a Spotify song after starting or resuming (not on each
  hand-over), one `GET /me/player` 2 s later (scope `user-read-playback-state`, added in phase
  3: older logins get *Connect Again* in Settings and ask nothing). Another device than this
  phone (its type "Smartphone" and its name the phone's device name or model): "Playing on …"
  with *Play on This Phone* (App Remote's `connectSwitchToLocalDevice`).
- Shuffle reorders the list, because `SimpleBasePlayer` has no shuffle order of its own; as
  on the desktop *(2026-11-23, the owner's report)*, songs added with *Play Next* or *Add to
  Queue* form a *Next Up* block after the current song (*Add to Queue* goes to its end, not the
  queue's), and turning shuffle on shuffles only what follows the block, the songs played
  staying where they are; a new queue started shuffled plays its first song, then the rest at
  random. Off restores the order, moves made while shuffled included. A move keeps a song in
  its part (Jewelcase's `move_item`); the list is always the play order, so the queue sheet can be rearranged while shuffled.
  *As built (2026-11-26, the owner asked, as Spotify's shuffle feels): the shuffle spreads
  out* (`playback/SpreadShuffle`, `MixedQueue.spreadKey`). An artist's songs get places spread
  evenly over the list (`offset + i / n`, the offset random below `1 / n`, each place moved at
  random by up to a tenth of the gap either way), within an artist its albums take turns the
  same way, within an album at random; songs of unknown artist land anywhere. The first song
  after the current one (or the Next Up block) isn't by its artist when another can lead.
  With *Shuffle Whole Albums* the albums are spread by artist the same way. The artist is the
  credit's first (split at ", ", " & ", " feat. ", " ft. ", " featuring ", "; ", and before
  " (feat"; `leadArtist`), the album as for *Shuffle Whole Albums*. Same-artist neighbours:
  about 2.4 a shuffle at random against 0.3 spread in `MixedQueueTest`'s playlist; two groups
  starting close together can still swap a pair. Jewelcase has the same (7b12023,
  `core/src/spread.rs`). Tried on the phone by the owner (2026-12-11).
  *Shuffle Whole Albums*
  (Settings → Playback, off; Jewelcase's `shuffle-albums`): the albums in random order, each in
  its order, the rest of the playing album first, songs before the current one of its album as
  an album of their own (an album is its title and album artist, so a Spotify song and a file
  of the same album are two albums). Switching while shuffled shuffles again; the shuffle
  button says *Shuffle: Songs* or *Shuffle: Albums*. *(2026-11-23, after the owner asked what
  it was for:)* only a queue of several albums is shuffled by album; one album's songs are
  shuffled one by one all the same (before, its songs played in order), and the button says
  *Albums* only then; the setting's text says what it's for.
- Tested: `MixedQueueTest` (14 sequences), `MixedPlayerTest` on the emulator (a real ExoPlayer
  with the one-second test files and a fake Spotify side answering as the phone did:
  file → Spotify → Spotify → file to the end). By hand on the emulator (no Spotify app there):
  Spotify songs in the queue with their images and badges, the error, Next past it, the queue
  restored with its Spotify songs. **On the owner's phone (2026-11-22):** a mixed playlist
  plays as one queue, the switches between files and Spotify sound clean, pause and resume
  work from the app, the notification and another Spotify device (which sees the phone as the
  player); **only Jewelcase Mobile's notification shows**, not Spotify's; another song chosen
  in the Spotify app lets go, and Play returns to the queue; Search plays from its results.

**Fallback if App Remote proves unusable:** the Web API's `/me/player/*` endpoints, playing on
the phone's Spotify device. They are slower, need the Spotify app to be an active device, and
cost requests from the account's allowance, so they're a fallback only.

### 6.2 Local playback details

- **ReplayGain**: the settings match Jewelcase's (`off`, `auto`, `track`, `album`; default
  `auto`, which uses album gain when the queue plays an album in order and track gain
  otherwise). It's applied as a Media3 `AudioProcessor`, or through ExoPlayer volume per song
  with a limiter against clipping (peak tags). Spotify songs keep Spotify's own normalisation.
  Their loudness differs from ReplayGain's 89 dB reference by about 4 dB (CONCEPT.md §9.4).
  Offer a "Spotify volume offset" later if it bothers the owner (Jewelcase has
  `spotify-volume-offset`).
- **Gapless**: ExoPlayer is gapless between local songs (its playlist API). Crossfade is left out at first.
- The queue is restored at start, paused at the last position (Jewelcase's `restore-queue`).
- Background playback: foreground service type `mediaPlayback`; the Media3 notification.

*As built (phase 1):* `playback/PlaybackService` (`MediaSessionService`, ExoPlayer, the Media3
notification, `onPlaybackResumption`); the UI's `PlayerConnection` holds a `MediaController`
while the app is visible and sends song IDs only (`track:<id>@<origin>`): the service looks up
the files (`onAddMediaItems`). **ReplayGain** is the player volume per song
(`playback/ReplayGain`): Jewelcase's modes and +4 dB pre-amp, automatic = album gain while the
queue is one album unshuffled. A volume only attenuates, so gains above 0 dB play at 0 dB (no
limiter needed); a positive-gain processor can come if quiet songs bother the owner. The queue
is saved on every change and every 5 s while playing, and restored paused at start (the
setting exists, on by default; no Settings screen yet). Gapless between local songs is
ExoPlayer's.

### 6.3 Queue

- Playing a playlist, album or song replaces the queue. *Play Next* and *Add to Queue* add
  to it. Shuffle and repeat (off/all/one) apply to the whole mixed queue.
- The queue sheet in the player can be reordered by drag handle and swipe to remove. Each row
  shows where it plays from: no badge for library songs (the normal case), Spotify's glyph
  for streams, greyed out when unavailable (no local copy and Spotify unreachable).

*As built (phase 1):* the queue sheet (`ui/player/QueueSheet`) has Now Playing, Next Up with
swipe to remove and drag handles (off while shuffled: the order shown is then not the queue's),
and Clear. Not built: *Play Next* / *Add to Queue* menus (the commands exist in
`PlayerConnection`), badges (phase 2).

*As built (phase 2):* `SourceBadge` (the same in every list): nothing for library songs,
Spotify's icon (green, unaltered: Simple Icons' path) for streams, greyed rows for
unavailable songs (a local file in the Spotify app, or not playable in the country). Used on
the playlist page; the queue holds only library songs until phase 3.

*As built (phase 3):* the queue holds Spotify songs too (`stream:<uri>@<origin>`, with title,
artists, album, length and image; Room version 6 keeps them in `queue_entry` for the restore).
The queue sheet, mini and full player show their image and the badge; reordering works while
shuffled.

*As built (2026-11-23, the owner's report that reordering was buggy):* the sheet's rows are
keyed by the queue entry (MixedQueue's uid, passed in the items' extras with the Next Up flag),
no longer by their index, which let a removed or moved row's swipe state pass to the next; it
shows *Next Up* and *Next From: <album>* (or *Next*) as the desktop does; a drag stays in its
part, scrolls the list near its edges, and the other rows move aside (`animateItem`). The
queue is the player toolbar's floating action button, the largest button there.

## 7. Interface

### 7.1 Design language *(decided: Google's current one)*

**Material 3 Expressive**, as on Pixel's own apps on Android 16 and 17. In practice:

- `MaterialExpressiveTheme` with `MotionScheme.expressive()`: spring motion throughout, and
  shapes that morph on press (play/pause, selected items).
- **Colour**: dynamic colour from the wallpaper (`dynamicLightColorScheme`/`dynamicDarkColorScheme`)
  for the app. The **player takes its scheme from the cover**, like Jewelcase's player tinting
  from the cover: generated with Material Color Utilities (the scheme family for content,
  `SchemeContent`, or `SchemeExpressive`; try both on the owner's covers) and animated between
  songs. Light and dark follow the system.
- **Typography**: the Material type scale with the *emphasized* styles for titles and the
  current lyric line. The system font, no bundled one.
- **Shape**: large rounded corners on cards and covers. `MaterialShapes` (for example the
  "cookie" or "sunny" shapes) for the play button and the artist portraits' placeholder, used
  sparingly.
- **Edge-to-edge** everywhere, with predictive back (the full player and sheets collapse
  following the back gesture). A themed (monochrome) app icon layer. The app icon: Jewelcase's
  discs, chosen in Settings as on the desktop (since 2026-11-25 sliding out of the case, §7.3).
- Haptics: a tick on play/pause, on the seek bar crossing lyric lines, and on reordering.

The light theme was tried on the phone by the owner (2026-12-11).

*As built (phase 0):* in Material3 1.5.0, `MaterialExpressiveTheme`, `MotionScheme.expressive()`,
`ShortNavigationBar`, the emphasized type styles and `LinearWavyProgressIndicator` compile
without an opt-in. Still experimental per the 1.5.0 notes: `LoadingIndicator` and
`MaterialShapes`. Icons are Material Symbols (Rounded) as vector drawables in `res/drawable`,
not the old `material-icons-extended`.

*As built (phase 5, 2026-11-22):* the **player's colours from the cover**: MaterialKolor
5.0.1 (Material Color Utilities in Kotlin, Apache 2.0), `PaletteStyle.Content` seeded with the
cover's theme colour from a 112 px copy loaded through Coil, in `DynamicMaterialExpressiveTheme`
(animated between songs; the last colour stays until the next is known; `@OptIn` expressive);
`SchemeExpressive` not tried, Content looked right on the demo covers. The **seek bar** is a
`Slider` with its own track: a wave for the played part while playing (3 dp high, 30 dp long,
a 2 s period), flattening when paused, standing still with *Remove animations*; Material3
1.5's `LinearWavyProgressIndicator` can't be dragged. A **floating toolbar**
(`HorizontalFloatingToolbar`, `@OptIn` expressive) with Lyrics, Queue and the system's output
switcher (`MediaRouter2.showSystemOutputSwitcher`), each with a tooltip. Haptics on play/pause
(`ToggleOn`/`ToggleOff`). The loading indicator shows only after 0.4 s (`DelayedLoadingIndicator`:
lyrics, Search, Playlists). The adaptive icon already had its monochrome layer. Checked at 200 %
font size on the emulator (Library, album page, player, Settings): everything wraps or ends in
an ellipsis. TalkBack not tried.

*As built (2026-11-23):* **the mini player grows into the full player** (`JewelcaseApp`): one
value from 0 (mini) to 1 (full) moves a container from the mini player's bounds to the whole
window, the mini player's contents fading out and the full player's in (laid out at full size,
clipped, not squeezed). Dragging the mini player up or the full player down moves it with the
finger; on release it opens or closes by the flick (125 dp/s, as Material's sheets) or by the
distance (56 dp), else goes back. The back gesture pulls the player a fifth of the way, then
shrinks it into the mini player; a tap on the mini player, the chevron and *Go to…* animate the
same value. The full player is composed (unseen) when a finger touches the mini player: its
first composition took 150 ms in a debug build on the emulator, and a quick flick lost its
movement and speed. The **play button** (`PlayPauseButton`, both players) morphs between a
circle (paused) and `MaterialShapes.Cookie9Sided` (playing), turning once in 12 s while playing
(still with *Remove animations*), shrinking while pressed, with the toggle haptics
(`Morph.toPath`, `@OptIn` expressive). Dragging the seek bar **ticks** (`SegmentTick`) at each
synced line's start while the lyrics are shown (the lyrics view hands its line times up). The
player's ⋮ came with the song menus.

*(Later the same day, the owner's wish:)* the artist and the album under the title open their
pages (links in the line: *Go to Artist*, *Go to Album*), and a Spotify song's symbol opens it
in the Spotify app after a dialog saying the app takes over.

*As built (the app icon, the owner's choice: all of the desktop's discs, as a setting; nine, eighteen
since 2026-12-11 with the desktop's album-cover discs):*
Jewelcase's icon is a jewel case with a disc, and its setting picks the disc. An adaptive icon
is masked to the launcher's shape, so the phone's icon is the disc alone, at the safe zone's
size (a radius of 32 of 108 dp), on the case's dark tray (`#3D3846`), each desktop SVG drawn
unchanged, moved and clipped to its disc (`tools/make-app-icons.py ../jewelcase`, 432 px
lossless WebP foregrounds; a hand-drawn monochrome disc for themed icons). Settings →
Appearance → **App Icon** shows them as the launcher draws them (scrolling). What a desktop SVG
draws on the lid after its glare goes over the phone's disc, moved with it: Red Tape's tape. Android has no setting for
an app's icon: the manifest has one launcher `activity-alias` per disc, one enabled
(`AppIcons`, `setComponentEnabledSettings` with `DONT_KILL_APP`; the package manager keeps the
choice). A home screen shortcut of the old entry is removed by Android: the dialog says so.
*Fixed 2026-11-26 (the owner: choosing an icon closed the app):* Android closes the window
opened through an entry that is switched off, `DONT_KILL_APP` or not (the process lives on; seen
on the emulator). So the choice is kept (`AppIcons.choose`) and switched when the app is left
(`applyChosen` in `MainActivity.onStop`, only when nothing of another app, a picker or the
login's tab, is over it in its task: switching then would close those too; a code review
on 2026-11-26); the dialog says the icon appears then. `AppIconsTest` opens the app through the
water slide's entry and checks it stays resumed, with a folder picker over it too, and that
the home screen switches it.
`MainActivity` itself has no launcher entry any more, so the first install of this build
removes the shortcut once too.

Follow m3.material.io and the Compose Material3 components as they are when building.
Component names below describe the *role*; if a newer component fills it better, use that.

### 7.2 Navigation

A **navigation bar** (the short, flexible kind) with three destinations:

| Destination | What it shows |
|---|---|
| **Playlists** | Liked Songs first, then the Spotify playlists in Spotify's order. Each shows its cover and "38 of 50 from your library" |
| **Library** (start) | Albums (cover grid, the default) / Artists, switched with a connected button group at the bottom, above the mini player *(decided, the owner, 2026-11-22: within the thumb's reach; no Songs view, single songs are found through Search and the playlists)* |
| **Search** | One field (`SearchBar` expanding full screen): library songs, albums and artists first, then Spotify songs (10 results; Spotify's limit), each marked by where it plays from |

Settings is reached from the account avatar in the top app bar.

*(2026-11-23, the owner's choice:)* the app opens on the Library, which stays in the middle of
the bar. Back on another tab's first page goes to the Library (the tab shrinks a
little with the gesture); only there does Back close the app. A tab's pages go back first.

*(2026-11-23, the owner's wish:)* the mini player has **Next** beside play/pause.

*As built (2026-11-23, the owner's report that Details couldn't be scrolled and looked
broken):* the details sheet opened before its details were read, empty and half-open, then
grew; Back first lowered it to half height. It now opens once the details are read, at its
full height without the half-open state (`skipPartiallyExpanded`), scrolls when longer than
the screen (tried at 200 % font size), and one Back closes it.
*(Later, the owner's report that the content jumped at the top:)* what was left of a swipe or
fling that reached the top moved the sheet down and back (or closed it). A list in a sheet
(`SheetScroll`: details, queue, the playlist sheets) now moves the sheet only by a drag that
starts with the list at its top, as Google's apps do.

*As built (2026-11-23, the owner's wish):* **Search's filter chips** under the field: All,
Songs (the library's), Albums, Artists, Spotify; one at a time, a second tap shows all again.
Spotify is asked only with All or Spotify chosen (the allowance); with Spotify alone, songs the
library has are listed among Spotify's too; with Albums alone they are rows, not the strip.

*As built (2026-11-23, the owner's report that going back from album and artist pages was
broken):* the pages slid on the expressive spatial spring, which bounces past the edge and
which the back gesture couldn't seek: the page stood still under the finger, then jumped. They
now slide over 400 ms with Material's emphasized easing, and under the back gesture linearly,
so the page follows the finger and a gesture taken back returns it (checked on the emulator in
a screen recording). The full player and Settings follow the gesture by their own handlers; the
sheets are Material's, which do.

*As built (2026-11-23, the owner's wish):* Albums can be a **list** (a toggle in the bar, kept
in the settings: a small cover, title, artist and year, Spotify's saved albums too) as well
as the cover grid, and the Library has **its own search**: the bar's search button turns the
title into a field that filters the tab shown (Albums by title and artist, Artists by name,
Spotify's shelves too; every word somewhere, case aside, as the playlist's search); Back or
switching the tab closes it.

*As built (phase 2):* the Playlists tab and the Library share one page navigation (`ui/PageNav`,
the same slide and predictive back; each tab its own back stack), so *Show Album* from a
playlist opens the album inside the Playlists tab. Settings is reached from the account
symbol in the Playlists bar (a plain symbol, not Spotify's avatar: that would cost a request)
and from ⋮ in the Library bar.

The **mini player** sits above the navigation bar: cover, title and artist, play/pause, and a
thin progress line. Tapping it or swiping it up opens the full player, with a container
transform from the mini player. Swiping down or the back gesture closes it.

*As built (2026-11-24, the owner's notes from using the app):*
- The **Playlists bar is the Library's** (`ui/components/TabTopBar`): the title, a search that
  filters the phone's and Spotify's playlists by name (others' playlists unfold while
  searching), sort, and ⋮ with *New Playlist…*, *Import Playlist…*, *Read Spotify Again*, then
  as on the Library the desktop sync, *Listening Statistics* and *Settings*. The account symbol
  is gone; Settings is in ⋮ on both tabs.
- **Artists** have a grid as Albums do (the same toggle, kept in the settings, a list at
  first): round pictures as large as the album covers (`ArtistTile`). In lists an artist's row
  is as high as an album's (a 56 dp picture), in Search and on the Spotify shelf too.
- **Predictive back follows the edge** the gesture comes from: from the right edge the page,
  Settings and a tab going back to the Library move left, from the left edge right (Navigation
  3 passes the edge to `predictivePopTransitionSpec`; `BackEventCompat.swipeEdge` for the
  others). Checked on the emulator with gestures held halfway.
- **Search**: Spotify's albums and artists come with its songs, in the same single request
  (`type=track,album,artist`, 10 each, as the desktop's search card); an album that is the
  library's release (Rust `library_albums_for`, as *Go to Album*) opens the library's page and
  isn't listed twice, an artist of a library artist's name likewise; a Spotify artist found is
  kept as a known artist when opened, so its page asks nothing more. The chips are two groups:
  Songs, Albums, Artists (one or none), then Library and Spotify (one or none: both); the kind
  applies to both sources, and with Library alone Spotify isn't asked.
- **Sheets close with a flick down** on their list too: `SheetScroll` took the fling's
  steps (to keep what is left of a scroll in the list), so the fling looked used up and the
  sheet sprang back. A flick down that starts at the top now leaves its speed to the sheet.
  The first adb swipes on the emulator showed no fling at all: `input swipe` sends too few
  moves for a speed; slower swipes and the instrumented tests do.
- *Add to Playlist…* marks the playlists that have the songs already, Spotify's too
  (`SpotifyDao.holding`: a file where it plays the playlist's song, a Spotify song by URI),
  as the desktop's tooltip names them: "Already in this playlist" and a check.
  *As built (2026-12-07, the owner asked):* tapping such a playlist asks first ("Already in
  …": Cancel, **Remove**, **Add Again**), so a song can be taken out of a playlist from the
  player too. Remove takes out every copy: `LocalPlaylists.remove` for the phone's, for
  Spotify's the positions `SpotifyDao.positionsHolding` finds (the rules of `holding`),
  removed from the last up through the queued edits. Of several songs, Remove takes out those
  already in it, Add Again adds all of them.
- *Details* (the sheet and the player's details page) can be copied (2026-12-07, the owner
  asked): *Copy All* copies the title and every "Label: value" line, a tap on a row its value;
  the text stays selectable as well.
- Settings → Playlists: **Sort Songs in Playlists**, the sort of playlists without one of
  their own; choosing that sort on a playlist makes it follow the default again.

### 7.3 Screens

**Playlist** (large flexible top app bar collapsing to the title):
- Header: cover, name, owner, "38 of 50 songs play from your library", **Play** and
  **Shuffle** as a button group. A filter chip: *Only Songs in My Library* (Jewelcase's
  filter of the same name).
- Rows: cover thumbnail, title, artist, the source badge (§6.3), duration. Tapping plays from
  that row. ⋮ offers Play Next, Add to Queue, Use Library File…, Always Stream From Spotify,
  Go to Album, Go to Artist, Details, Copy Title, Open in Spotify.
- The *Likely* banner (§5.4) at the top of the list while there are open questions.
- *As built (as on the desktop):* **Search in Playlist** (a field in the bar: every word in
  the title, artists or album, the file's or Spotify's) and a **sort** per playlist (Spotify's
  order, title, artist, album, date added oldest or newest first, length; Jewelcase's
  `sort_entries`: the file's tags where it plays from a file, an album's songs in album order),
  kept per playlist. Play, Shuffle and the bar's menu take the songs shown, in the order shown.

**Album**: large cover, title, artist, year, Play/Shuffle, then the songs with disc headers.

*As built (2026-11-26, the owner asked): the playlist dot.* On an album page, the library's
and a Spotify album's, a small dot in the scheme's primary colour after a song's title
(`TitleWithDot`, `PlaylistDot`, described "In a playlist") when one of the playlists has it,
as Details lists them: the phone's by the file or the Spotify song, a Spotify playlist where
the file plays its song (a sure match or the user's choice) or by the song's URI. Liked Songs
doesn't count (a dot for songs *added* to a playlist). Two Room queries as flows
(`SpotifyDao.filesInPlaylists`, `songsInPlaylists`), so the dot comes the moment a song is
added; a Spotify album's song counts by its URI or by the library file it plays from.
`SpotifyDaoTest` covers the rules; seen on the emulator after *Add to Playlist*.

**Artist** (library artists only): their albums as a grid, then their songs on other albums
(as Jewelcase's artist page does: a band member's solo track on the band's album is listed on
the member's page). For a followed artist of the same name, "On Spotify" below (§5.3).

*As built (artist pictures, 2026-11-23):* the artist page has the Spotify artist page's head
(`ArtistHeader`: a 160 dp round picture, the name), and the Artists list (and Search) show the
picture in each row. The picture is a followed Spotify artist's of the same name (free, no
request; SQL in `LibraryDao`), else Deezer's: `library/ArtistPictures` with `library/Deezer`,
Jewelcase's choice (`metadata/src/lib.rs` at 8544d30: `deezer_artists_named`, `album_overlap`,
`pick_deezer`, `album_key`, ported to Kotlin as `DeezerPick`): exactly the name; of several
(the first 3 compared), the one whose albums share the library's titles, else one with ten
times the fans of the next, else none. Only with *Online* on; asked once a run for the whole
Artists list (when it shows) and when an artist page opens; one request a second, one artist
at a time (the round takes the lock per artist, so an opened page's comes next); after Deezer refuses (its quota error, a 429 or 5xx) nothing for an hour, a
network error ends the round. Room version 10: `artist_picture` (by artist key: the URL or
none, the source, when checked), a found one asked again after 30 days, a miss after 7. The
page credits "Picture from Deezer". Tried on the emulator against a stand-in Deezer.

*As built (2026-11-23, the owner's wish): choosing the picture.* A tap on the artist page's
picture, or ⋮ → *Change Picture…*, opens a sheet (`ArtistPictureSheet`): *Automatic* (the rule
above); Spotify's pictures of artists of the name the app knows (followed, opened, found), and
*Find on Spotify* (`/search?type=artist`, one request when tapped; the artists found are kept
as known, a followed one's entry untouched); Deezer's artists of exactly the name, best known
first (one request, with *Online* on); and *Choose From Your Photos…* (the system's photo
picker; a copy at most 1200 px in the app's own files, `OwnArtistPictures`, never the music
folder; a new name each time, so the image cache shows the new one). The choice is
`artist_picture.pinned` (Room version 11, a new column): it comes before Spotify's and
Deezer's and is never looked up again; *Automatic* deletes it (and the copy) and looks up
again. The credit under the picture names Spotify or Deezer. Tried on the emulator: Deezer's
second artist, a photo, and back to Automatic.

*As built (2026-12-10, the owner's wish: the desktop's list, behind a setting, off by default):
the Popular section.* Jewelcase's (CONCEPT.md §4.2, `widgets/popular_songs.rs`), above the
albums on library and Spotify artist pages, as Settings → Library → *Popular Songs* says: *Off*
(the phone's default; the desktop's is the songs played most), *Your Most Played*, or *Yours and
Deezer's* (Deezer's part needs *Online*). *Your Most Played*: up to 5 of the artist's songs from
the play log, most plays first, then the latest (`StatsDao.artistMostPlayed`, Jewelcase's
`artist_most_played`: library songs on their albums or with them as a track artist, Spotify
songs whose artist or first artist has the name; a song whose file is gone is left out; the
desktop's plays count too); a tap plays them from there. *Popular on Deezer*: Deezer's
`/artist/{id}/top` (5), `library/PopularSongs`: the Deezer artist through a barcode of their
Spotify albums known (`/album/upc:`, 3 tried; Deezer's error 800 is `Deezer.NotFound`), else
by name as for pictures (`DeezerPick`, all artists of the name, not only those with a picture),
kept under the followed Spotify artist's ID or "name:" and the name for good, a miss a week;
the list kept a day, and on while Deezer can't be asked; requests 250 ms apart. Its songs play
from the library when the matcher is sure (`Matcher.find`, the file's cover then); the others
are found on Spotify only when played or chosen in the ⋮ menu (*Play Next*, *Add to Queue*,
*Add to Playlist…*, which find it first): the song's ISRC from Deezer (`/track/{id}`), then
`isrc:`, `track:"…" artist:"…"`, title and artist, the title, 250 ms apart, stopping at a sure
one, compared by the library's own matching (`Matcher.compare`, a one-song index); the best by
sureness, then length. A found one is kept (`deezer_spotify_match`, Spotify's data: it goes
with *Keep Spotify's Data*), a miss isn't (it says "wasn't found on Spotify"). Without Spotify
connected, such a song says "Not in your library; connect Spotify to play it". Room version
23: `deezer_artist`, `deezer_popular` (JSON), `deezer_spotify_match`. *Kept on This Phone* has
*Popular Songs From Deezer*. Phone differences from the desktop: a tap on a Deezer song replaces the
queue with it (as Search's Spotify songs do). *(The owner, 2026-12-11: more compact, side by
side.)* With both parts they are two pages (`PopularPages`, a `HorizontalPager` under a
connected button group, `ui/components/ConnectedChoice`, which the Library's Albums / Artists
and the statistics' periods now use too): *Your Most Played* each time the page opens, a flick
or the buttons for *Popular on Deezer* and back. Rows of 56 dp with a 40 dp cover instead of
list items; the pages as high as the current one's list, following the flick (measured as high
as the longer, shown clipped), so a short list leaves no gap. In the pages a sideways swipe
turns the page, so their rows don't swipe to the queue (⋮ has *Add to Queue*); one part alone
shows as before, its rows swiping to the queue. `PopularSectionTest` (instrumented). `PopularSongsTest`, `DeezerTest`, `LibraryDaoTest.anArtistsSongsPlayedMost`, the
migration; tried on the emulator against a stand-in Deezer (the matched song with its cover,
the unmatched one, *Your Most Played* after a play, the list not asked again on reopening).
Not tried: finding a song on Spotify (no Spotify app or login on the emulator; JVM tests only).

**Player** (full screen, the cover's colour scheme):
- A large cover (rounded), the title and artist (marquee for long ones), the source badge.
- A seek bar with a **wavy** active track while playing that flattens when paused, as in
  Android's own media controls. Use the expressive wavy progress component if a seekable one
  is stable, else a `Slider` with a custom-drawn track. Elapsed and remaining time.
- Controls as a button group: shuffle, previous, **play/pause** (larger, shape-morphing),
  next, repeat. Shuffle and repeat have labels that name the current mode.
- A floating toolbar at the bottom: **Lyrics**, **Queue**, output device (the system output
  switcher), ⋮.
- When a Spotify song plays on another device: "Playing on <device>" under the title.

**Lyrics** (inside the player, the cover shrinks to a small header):
- Synced lines centred, the current one large in the emphasized style. Upcoming lines
  dimmed, past lines faded. The current line moves into place with a spring, like Jewelcase's
  `AdwSpringAnimation`.
- Dual-line: the romanization under (or over) the original, smaller, following the
  *Lyrics layout* setting. Lines without a second line stay single.
- Tapping a line seeks to it (also for Spotify songs, through App Remote). Manual scrolling
  pauses following for 3 s.
- A small label says where the lyrics come from: *In the File*, *LRC File*, *Text File*,
  *LRCLIB* (Jewelcase's wording). Plain lyrics scroll as text; instrumentals say
  "Instrumental".

**Queue** (a sheet over the player): the current song, then *Next Up* with drag handles and
swipe to remove, and *Clear*.

*As built (2026-11-24, the owner's notes):* the **player** lost its floating toolbar. The
output switcher sits in the top row before ⋮; the **queue is a bar along the whole bottom**
(edge to edge, a sheet's handle on top), saying *Next* and the next song with its cover, or
*Queue* when nothing follows; a tap or a flick up opens the queue. **Lyrics and Details are
flicks of the cover**: to the left the lyrics (the cover and lyrics slide past each other), to
the right the file's details (library songs only: a streamed song has none). The cover follows
the finger, leaning a little; past the line a tick, and the side's label grows. Labels on the
cover's sides (*Details ›*, *‹ Lyrics*) show for 3.5 s when the player opens, and the first
player of a run nudges its cover to the left. A flick to the right on the lyrics, or a tap on
their small cover, brings the large one back; TalkBack has *Show Lyrics* and *Show Details* as
the cover's actions. **Repeat is first and shuffle last** (the owner's order); both are
`FilledIconToggleButton`s that fill (primary container) and turn from round to square while
on: with a white accent on the dark theme the old colour-only change couldn't be seen. The
cover shrinks a little while paused, as Google's players do.
Fixed on the way: the unseen mini player inside the opened player took taps at the top of the
screen, so the upper half of *Close Player* opened the player again (`PlayerLayers` removes it
once the full player shows; `PlayerLayersTest`).
**Playfulness, within Material 3 Expressive:** album and artist tiles give under the finger
and spring back (`PressScale`); the artist page's picture is Material's twelve-sided cookie,
180 dp; empty states put their symbol on Material's "sunny" shape in the primary container.

*As built (later on 2026-11-24, the owner's notes from the phone):* the hand-made cover flick
is replaced by a **pager** (`PlayerPager`): the details, the cover and the lyrics are pages,
swiped with the pager's own physics; a slow swipe turns the page once it has gone a fifth of
the width (`snapPositionalThreshold` 0.2; at half the owner's short swipes didn't count, and the
hand-made one could stop halfway). The short stop before the lyrics came from waiting for the
*lyrics open* setting to be written and read back; the page is now the player's own state,
written to the setting once it settles (the details page isn't kept). The cover leans and
shrinks a little as it is swiped away. The labels sit at the cover's bottom corners and show
only after a tap on the cover or while it is swiped (no nudge, nothing at opening); the tick
and the growing label at the line stay. A tap on a shown label turns to its page (the owner,
2026-11-26); hidden, the tap goes to the cover and shows them. **Details are the page to the left**, laid out as the
lyrics (the small cover and title above, labels and values below), also from the player's ⋮;
Back from it goes to the cover. **Details for Spotify songs** too, everywhere (as the desktop):
what a playlist (Spotify's or the phone's) or the player knows of it (artists, album, length,
ISRC), *Plays From: Spotify*, the playlists that have it (`SpotifyDao.playlistsWithUri`;
the phone's by name for every song now, `LocalPlaylistDao.namesHolding`) and its Spotify URI;
the sheet stays for the menus outside the player. **The queue is a standard bottom sheet**
(`BottomSheetScaffold`, `@OptIn` experimental) whose top always shows below the controls: the
handle and the next song (or *Queue*), turning to *Queue* when open; it opens to the whole
height below the status bar, the list fading in as it comes up, so there is no separate bar
to hand over from (closing by the handle left that bar half-open). Back closes it first. Page
slides are 300 ms, and a back gesture let go finishes in at most 250 ms (the owner: too slow).
*(Then:)* the queue's rows lie on the sheet's colour (they had a darker box of their own;
`QueueRowTest`). Details come in the owner's order: plays from (Spotify or *Your Library*),
length, format, playlists, lyrics, ReplayGain, channels, artist, album, ISRC, Spotify URI, then
the rest. A tap on the time after the seek bar switches between what is left and the song's
length (the desktop's `show-remaining-time`; on the phone what is left stays the default, as it
was).
*(A code review, 2026-11-24:)* a gesture that scrolled a sheet's list and flicked it back
to the top gave its speed to the sheet, which closed (`SheetScroll` now keeps a gesture that
moved the list with the list); the player keeps clear of side insets again (landscape); a
file gone since a search or match shows the Spotify song's details; Details stays open when
the activity restarts (`SongRefSaver`); Search keeps only Spotify's answer and finds the
library's copies anew each time; while searching, the Playlists tab's *Others' Playlists*
header shows open and doesn't fold. Tried on the phone by the owner (2026-12-11): the landscape
player and a Spotify song's details in the player.

*As built (2026-11-25, the owner's notes from using the app):*
- **Pages in their cover's colours** (`ui/components/DiscSheen`: `CoverPage`, `SheenHeader`):
  album, artist and playlist pages (the library's, Spotify's, the phone's) take the scheme of
  their cover or picture as the player does (`CoverTheme`, whose seeds are now kept for the
  run, so a page opened again starts in its colours). The owner liked Oto Music's streaked
  backdrop but not a copy; the owner chose a **disc sheen** from three proposals: the cover's
  colour at a low tone behind the bar and header, fine concentric grooves centred on the cover
  (brighter and dimmer bands, as a disc's tracks), and the "bow tie" of light a disc throws,
  two opposite wedges of hues near the cover's, turning a little with the scroll; all of it
  fades out at the header's lower edge. *(Then, the owner's note from the phone: the cover's
  colours should count for more; mostly white, black or grey covers showed only a rainbow.)*
  The wedges take the cover's main colours (`coverPalette`: greys by lightness, colours by hue
  and lightness, the most common first, `LocalCoverColors` from `CoverTheme`), lifted to light
  tones, 70 % of the light, the rainbow the rest: a grey cover shines silvery with a hint of
  colour. Such covers had no theme colour at all (`themeColorOrNull`), so the page fell back to
  the app's scheme: their most common colour seeds a quiet scheme now. Drawn behind the page (one `Canvas` with an offscreen
  layer; the header reports where the cover is), so banners, pull-to-refresh and grids stay as
  they were; the page bars are transparent over it. Tried on the emulator with generated
  covers (dark theme). *(The owner, 2026-11-26: scrolled, the cover was cut off at the bar's
  lower edge, which the clear bar left invisible.)* A first fix filled the bar with the
  sheen's tint once scrolled; the owner wanted the page to slide on behind a clear bar, the
  cover still seen, and chose a fade over a blur (a backdrop blur needs a library such as
  Haze and draws the page twice). *As built (2026-11-26):* `CoverPageLayout` (a
  `SubcomposeLayout`) lays the bar (and a banner with it, the arranging one) over the list and
  hands the list the bar's height as its top content padding; once the list can scroll back
  (`canScrollBackward`), a fade in the sheen's tint lies behind the bar (88 % under the status
  bar, 55 % at the bar's edge, nothing 28 dp below), faded in with the expressive effects spec.
  Pull to refresh comes out below the bar (`CoverPageIndicator`); dragging a playlist's songs
  scrolls at the visible edge, inside the content padding (`edgeStep`). `SheenBarTest` checks
  the header starting below the bar and the cover showing through it once scrolled (seen
  failing with the list placed below the bar); tried on the emulator, portrait and landscape.
- **Artist pages**: the picture is a rounded square (28 dp, up to 260 dp; the owner: lists
  keep round pictures, so the page stands apart). Pulling the page down asks Spotify again
  (as *Ask Spotify Again*; the library artist's page only when a Spotify artist of the name is
  known).
- **Albums and Artists are pages** of a `HorizontalPager`, swiped between; the button group
  follows. The tab's search closes when the page settles on the other.
- **Playlists tab**: *Import* and *New* are small buttons beside *Your Playlists* (the owner:
  used less often than the playlists; New on the right); the bar's ⋮ keeps both.
- **Sorts as on the desktop**: the phone's playlists sort as Spotify's do (one `sortedSongs`
  for both: the file's tags, an album's songs in album order; dragging and *Move Up/Down* only
  in *Custom Order*), chosen per playlist; Settings → Playlists has the desktop's two defaults
  (*Your Playlists*, *Spotify Playlists*). *Add to Playlist…* has the desktop picker's sort
  (`playlist-picker-sort`: last changed or name, either way round; playlists that have the songs
  first; Spotify's playlists have no time of change, so "changed" keeps Spotify's order).
- **The app icon**: first the disc sliding out of its case (the owner's choice of three); on
  the phone it looked worse than the disc alone, so it is the disc again, drawn with depth as
  Google's current icons are rather than flat: light from the upper left fading to shade at the
  lower right, a light rim, a shadow line round the hub, and a faint "bow tie" of rainbow as on
  the pages (`tools/make-app-icons.py`). *(Then, the owner: no circle inside a circle.)* The
  disc fills the launcher's circle (radius 38.5 of 108, a little beyond the mask's 36, so no
  background shows when the launcher moves the layer; the rim at 35.2), so it has no shadow;
  the background (`ic_launcher_background_tray`, the tray lit from above) shows only in other
  launchers' shapes. The themed icon is the plain disc filling the circle too, and the **media
  notification's symbol** the same disc (`media3_notification_small_icon`, Media3's resource
  name, replacing its generic note).
- **About an artist** (the owner: the desktop's text and links, but only when a dropdown below
  the name opens): *About* with a chevron; opened, Wikipedia's summary ("From Wikipedia") and
  chips for Spotify, Wikipedia, MusicBrainz and the website. `library/ArtistAbout` ports
  Jewelcase's `metadata` crate at 99252fe (`parse_artist_links`, `parse_wikidata`,
  `parse_wikidata_search`, `artist_from_release`, `parse_search` + `pick_candidate`,
  `path_segment`; its test cases too) and `links_and_bio`'s order: the MBID from the tags
  (`mbAlbumArtistIds` beside the artist's name), else the releases' credits, else a confident
  search; a Spotify artist's through Wikidata's P1902 (whose P434 is the MBID); then
  MusicBrainz's URL relations, Wikidata (by P434 when MusicBrainz has no link), and Wikipedia in
  the phone's language, else English. With *Online* on; MusicBrainz shares the ISRC lookup's
  one request a second. Room version 19 (`artist_about`, a new table): kept 30 days, nothing
  found a week, again in another language; pulling the page down with *About* open asks again.
  Tried on the emulator against a stand-in.
  *As built, 2026-12-03* (the owner: it took a while and wasn't kept): asked when the page
  opens instead of when *About* opens, still shown only when opened; the lookup runs in the
  app's scope, one per artist, so leaving the page no longer throws its answer away (Room's
  write ran in the page's cancelled coroutine), and coming back waits for the same lookup. As
  on the desktop, a failed Wikidata or Wikipedia request costs only its part; a MusicBrainz
  failure still keeps nothing. The artist picture's lookup and the Spotify releases on both
  artist pages run in the app's scope too. Not done: Wikidata's `wbgetentities` instead of
  `Special:EntityData` (213 instead of 265 KB for a large artist; not worth leaving the
  desktop's request). Tried on the emulator against a stand-in with a slow Wikipedia.
- **A playlist's cover** (the owner: the artist picture's sheet): `PictureSheet` and its parts
  (`ui/components/PictureSheet`) now make both sheets. *Automatic* (the phone's playlists only:
  Spotify keeps a cover once sent), the covers of the albums in it (one per album, at most 40,
  rounded squares), and a photo. An album's cover is loaded through Coil and saved or sent as a
  photo is. A tap on the page's cover opens it (one's own playlists), as on artist pages.
- **Search by kind** (the owner asked whether Spotify's search can be limited): `/search` takes
  `type` (any of track, album, artist) and `offset`, 10 a page in Development Mode, and filters
  in the text (`artist:`, `album:`, `year:`…). With *All* it stays one request for the three;
  with Songs, Albums or Artists chosen before searching only that type is asked, and *More From
  Spotify* reads the next 10 (one request a tap, while Spotify's answer has a `next`). A chip
  chosen after searching narrows the answer there without asking again; switching back to *All*
  after a one-kind search asks once more. Typing waits 450 ms; a chip doesn't. *(The owner's note from the
  phone: "where is the search by kind": the chips showed only after typing.)* They show before
  typing too, and the field's hint says what is searched ("Search Albums", "Search Albums on
  Spotify"). Tested in
  `SpotifySearchTest` against the fake; not tried on the emulator (no Spotify stand-in for it).
- **The song menu** (the owner: 13 entries for a Spotify song in a playlist were too many;
  ideas were a long press, more symbols, something that opens on the song; the owner chose a
  sheet plus choosing several): every song's ⋮ (`ui/SongSheet`: `SongMenu`) opens a bottom
  sheet with the song (cover, title, artist, source badge), *Add to Playlist…*, *Add to Queue*
  and *Play Next* as three tonal tiles (the owner's order; the selection bar's too), then groups: *Go to Album*, *Go to Artist*, *Details*,
  *Copy Title*; *Use Library File…*, *Always Stream From Spotify* (a switch), *Open in Spotify*;
  *Remove From Playlist*. *Move Up/Down* left the menu (the handle, and TalkBack's actions on the
  row, remain). Album and playlist bars keep their dropdown. **A swipe to the right** adds a
  song to the queue (`SwipeToQueue`: Material's `SwipeToDismissBox`, springing back; a tick
  and a note) on album, playlist, artist and search rows; the queue keeps its swipe to remove.
  **A long press chooses songs** (`SongSelection`, `songClicks`) on album pages (the library's
  and Spotify's) and playlist pages (Spotify's and the phone's): chosen rows on the secondary
  container with a check, a tap then chooses or drops, Back drops all; the page's bar becomes
  `SelectionBar` ("2 Selected": Play Next, Add to Queue, Add to Playlist, Remove where the
  playlist can be changed; several Spotify songs are removed from the last place up). Symbols:
  Material Symbols Rounded `queue_play_next`, `add_to_queue`, `playlist_add`,
  `playlist_remove`, `info`, `content_copy`, `open_in_new`. `SongSelectionTest`.
- *Fixed before release:* the first build of the phone playlists' sort had the sort in Settings
  but no sort button on the page, and *Move Up/Down* and *Remove* saved the order shown; now
  only *Custom Order* drags and moves, and removing keeps the playlist's own order
  (`moveTarget`, `withoutSongs`, tested).

**Settings** (Material settings list, grouped):
- *Library*: the music folder (change, rescan), the number of songs, the last scan.
- *Spotify*: client ID with step-by-step setup instructions, Connect/Disconnect, the account
  name, whether the Spotify app is installed and App Remote is allowed (with a check mark per
  step, like Jewelcase's streaming guide).
- *Playback*: ReplayGain (Off / Automatic / Track / Album), restore the queue at start.
- *Lyrics*: **Layout** (Original on Top / Romanization on Top / Original Only; Jewelcase's
  `lyrics-layout`), **Lyrics from LRCLIB for Spotify songs** (Jewelcase's `lyrics-lrclib`;
  off since 2026-12-10, as on the desktop: Spotify's Developer Policy, binding from 2027-01-07,
  III.5 forbids another service's lyrics with its songs).
- *Online*: Look up lyrics and ISRCs online (the master switch for LRCLIB and MusicBrainz,
  off until asked once, like Jewelcase's `online-metadata`).
- *Keep Spotify's Data* (in *Online*, above *Kept on This Phone*; Jewelcase's `spotify-keep-days`,
  the owner, 2026-12-10): a week, a month (default), three months or for good. Spotify's
  Developer Terms (8 Dec 2026, binding from 2027-01-07; IV.3.1, IV.3.2) allow only temporary
  caching of metadata and cover art. Older Spotify answers (the *Spotify* kind) and older
  pictures in Coil's cache (Spotify's covers, Deezer's pictures with them) go when the app
  comes to the foreground and when the setting changes (`KeptData.expireSpotify`,
  `AppContainer.expireSpotify`). Not in it: the user's own (playlists, saved albums, followed
  artists, choices) and `spotify_version` (a library song's Spotify version, confirmed by the
  user when likely).
- *Kept on This Phone* (in *Online*; as Jewelcase's *Kept on This Computer*, 2026-12-06; the
  owner the same day: folded, with only the total, and one general cleanup): a row with the
  total and a chevron; opened, each kind with how much is kept and *Clear* (with a question):
  pictures from Spotify and Deezer (Coil's disk cache), covers from your songs (the small
  copies), Spotify (artists' releases, albums' songs, songs' links; saved albums and followed
  artists stay; Deezer's popular songs found on Spotify), lyrics from LRCLIB, romanized
  lyrics, artist information, artists' pictures found (chosen ones stay), popular songs from
  Deezer. Below it, *Clear Older Data…*: a week, a month (chosen first),
  three months or a year, each with how much it would clear, for every kind at once. Ages:
  the rows' times (song links' `keptAt` since Room version 21, 0 before), the files' modified
  time (a Coil entry is as old as its newest file; Coil drops an entry whose files went). The
  database's sizes are its text's bytes. `library/KeptData`, `KeptFiles`, `db/KeptDao`,
  `ui/settings/KeptSettings`.
- *About*: version, licences (including the Spotify SDK's terms), source.

*As built (phase 1):* `ui/settings/SettingsScreen`, opened from ⋮ in the Library bar until the
account avatar comes (phase 2); it slides in from the right and follows the back gesture.
Library (the folder's name, tap to choose another; Rescan with the song count), Playback
(ReplayGain in a dialog of radio buttons with one line each; Restore the Queue at Start),
About (version). The last scan's details, licences and source are not shown yet.

*As built (phase 2):* the **Playlists tab** (Liked Songs with a heart, the playlists with
Spotify's images, "38 of 50 from your library" or why there's nothing to count, pull to
refresh, the *Online* question, sync problems such as Spotify's wait until a time) and the
**playlist page** (as the album page: cover, name, owner for others' playlists, "x of y songs
play from your library", Play / Shuffle, *Only Songs in My Library* remembered per playlist,
the *Likely* banner, the songs with their badge, ⋮ in the bar with Play Next / Add to Queue /
Open in Spotify). Play, Shuffle and tapping a library song play the playlist's library songs;
tapping a Spotify song opens it in the Spotify app (phase 3 plays it in the queue).
Settings → Spotify and → Online as above. `LoadingIndicator` is still
`ExperimentalMaterial3ExpressiveApi` (Material3 1.5); `PullToRefreshBox` is stable.

*As built (the menus, as on the desktop):* every song's ⋮ is one component (`ui/SongActions`:
`SongMenu`), in the song rows, the queue and the player's top bar (where the toolbar's ⋮ was
planned): **Go to Album**, **Go to Artist**, **Details**, **Copy Title**, besides the actions
above. *Go to* opens the page on the current tab and closes the player (`SongLinks`, as
Jewelcase's player links): a song with a library file goes to its album, and to the library
artist of the song's artist's name or else the album's artist; a Spotify song goes to the
library's artist of that name, a Spotify artist the app knows, or asks Spotify
(`GET /tracks/{id}`, once per song, kept for good in `spotify_track_links`, version 20) and
opens Spotify's artist, and for the
album reads it (`GET /albums/{id}`, which its page uses too) to open the library's album when
it is the same release (Rust `library_albums_for`), else Spotify's. No answer: a toast.
**Details** (songs with a file; a sheet, selectable) shows what the desktop's track details
show: artist, album, album artist, number, year, release type, genre, length, format, channels,
ReplayGain, ISRCs, barcode, the playlists that play the file, the kind of lyrics (embedded,
`.lrc`, `.txt`) and the file. Album and playlist menus have Copy Title, the album's *Go to
Artist*. Android shows its own note when something is copied.

### 7.4 Empty and error states

Every screen has its empty state with one clear action: no folder chosen (*Choose Music
Folder*), Spotify not connected (*Connect Spotify*), the Spotify app missing (a link to it in
the Play Store), Spotify blocking requests (the wait, from `Retry-After`), offline. Loading
uses Material's shape-morphing loading indicator, and only after 0.4 s (Jewelcase's rule
against flicker).

### 7.5 Accessibility

Touch targets of at least 48 dp. Every icon button has a content description. Common symbols
(play, pause, next, close, ⋮) need no tooltip. The app must work with TalkBack, with font
scaling up to 200 % (the lyrics too), and with the system's *Remove animations* (springs
become instant).

*As built (the TalkBack pass, 2026-11-23; the owner's order: before the next features):* every
screen's accessibility tree checked on the emulator (what TalkBack reads: names, touch targets),
and `AccessibilityTest` runs Google's Accessibility Test Framework (Compose's
`enableAccessibilityChecks`) over the screens a test reaches without data (Library, Playlists,
Search, Settings). Fixed: Settings' switches were unnamed controls beside their text (now the
whole row is the switch, `SwitchRow`); Settings' list was drawn over its bar's lower edge,
cutting the Back button to 32 dp (now a `Scaffold`); the artist page's picture had no name; the
album page's artist link was 40 dp high; album tiles cut off at the screen's edge had no name
(now their own label). Added: section titles are headings (TalkBack can jump between them);
the queue's rows have *Move Up*, *Move Down* and *Remove From Queue* as actions (TalkBack
can't drag or swipe); the seek bar says "0:23 of 3:41"; the mini player says it opens the
player. Not tried with TalkBack speaking (the emulator can't be listened to): for the owner on
the phone.

### 7.6 Spotify attribution

Spotify's design guidelines ask apps showing Spotify content to use Spotify's logo or icon
(unaltered), link back to Spotify, and use Spotify's artwork as given. In practice: the glyph
as the source badge, *Open in Spotify* in menus, covers as Spotify serves them. Read the
current guidelines at developer.spotify.com before the first release.

### 7.7 Wording

British spelling, title case for buttons and menu items (as in Jewelcase), and the family's
terms (folder, settings, …; see CLAUDE.md). Strings live in `strings.xml` from the start, in
English only at first (the owner's choice); `strings.xml` keeps a translation possible later.

### 7.8 Other screen sizes

It is designed for the Pixel 11 Pro in portrait. Landscape must not break: the player puts
the cover and the controls side by side. With `targetSdk` 37, large screens can't lock the
orientation, so lay out with window size classes and keep the layouts flexible rather than
designing a tablet layout. The landscape player tried on the phone by the owner (2026-12-11).

## 8. Lyrics

- **Local songs**: in Jewelcase's order (CONCEPT.md §5): sidecar `Song.lrc`, the embedded
  tags (LRC inside `USLT`/`LYRICS`/`©lyr` counts as synced), then `Song.txt` or plain
  embedded text. Romanization: duplicate timestamps, `Song.ja-Latn.lrc`/`.romaji.lrc`/
  `.roman.lrc` sidecars, or a second embedded field. The Rust `load_lyrics` does the pairing.
- **Spotify songs**: LRCLIB `GET /api/get` with title, artist, album and duration, asked again
  without the album if that finds nothing. Only for the song that plays and only while the
  lyrics are on screen (Jewelcase's rule). Every answer is cached, misses included (asked again
  after 30 days); an hour's pause after a 429 or 5xx, one request at a time. A `User-Agent`
  naming the app and its source URL, no personal details.
- **Romanization on the phone**: none at first. On the desktop it comes from lyrembed
  (Python, pykakasi), which can't run here. Lyrics the owner's files already carry in
  dual-line form (most of the non-Latin ones) show as dual-line. LRCLIB lyrics show the
  original only. A later option: ICU's transliterators (`android.icu.text.Transliterator`:
  Hangul-Latin, Katakana/Hiragana-Latin, Han-Latin). They are weaker than lyrembed (Japanese
  kanji would come out as Chinese pinyin), so if added at all, Hangul and kana only, off by
  default, and marked "automatic". Ask the owner first.

*As built (phase 4, 2026-11-22):* Jewelcase's `jewelcase-lyrics` crate copied into
`rust/src/lyrics/` (`lrc.rs` unchanged; sidecars passed in as text, the file as an open file
descriptor: `rust/UPSTREAM.md`); UniFFI: `read_lyrics`, `romanized_sidecar_name`,
`online_lyrics`. `lyrics/SongLyrics`: a library song's sidecars are found in its folder through
the Storage Access Framework (the path's folders walked from the music folder, a few queries,
only for the song shown); `LyricsFinder` keeps the last 20 songs' lyrics in memory, and the
romanizations made on the phone in Room (`auto_romanized`, version 20: by a hash of the lines
and `ROMANIZER_VERSION`, what needs none too; `KeptRomanizations`).
`lyrics/Lrclib`: LRCLIB as Jewelcase asks it (`app/src/lrclib.rs`): only from the lyrics view,
every answer kept in Room (`online_lyrics`, version 7), misses for 30 days, an hour's pause
after a 429 or 5xx (`Retry-After` if longer), 10 minutes after a network error, one request at
a time, once more without the album; *Online* (now the switch for MusicBrainz and LRCLIB, as
Jewelcase's `online-metadata`) and *Lyrics From LRCLIB* (off by default since 2026-12-10) must both be on. The player's
*Lyrics* button (a `ToggleButton` next to *Queue*, remembered while the app runs) shrinks the
cover to a header; `ui/player/LyricsView`: the current line a third of the way down, large and
emphasized, moved there with `animateScrollToItem`; past lines faded, coming ones dimmed, an
empty line as ♪; a tap seeks (also for Spotify songs); a scroll by hand (touch input only, via
nested scrolling) stops following for 3 s; plain lyrics scroll as text; *Instrumental*; the
source label (*In the File*, *LRC File*, *Text File*, *LRCLIB*). Settings → Lyrics: *Lyrics
Layout* (*Original on Top*, *Romanization on Top*, *Original Only*) and *Lyrics From LRCLIB*.
The player's position updates every 100 ms. Tried on the emulator with generated songs (lyrics
in the tags with romanization lines, a `.lrc` with a `.ja-Latn.lrc`) and a stand-in LRCLIB;
on the phone since (phase 4), the romanization of the owner's Japanese and Chinese songs too
(the owner, 2026-12-11). No romanization of its own (above). Not built: word-level highlighting
(enhanced LRC; the word stamps are removed), a loading indicator.

*As built (2026-11-22), romanizations from LRCLIB* *(the owner's wish: there's no lyrembed on
the phone)*: when LRCLIB's lyrics for a Spotify song are in a non-Latin script without a
romanization, one more request, once: `/api/search` (track and artist; LRCLIB holds every
upload, at most 20 answers), 300 ms after the first, under the same pauses. Rust
(`rust/src/romanization.rs`, the phone's own) picks the version that romanizes most lines,
of a length within 3 s: a two-line version holding most of the same original lines replaces
them; a romanized one is paired line by line (by order when both have as many lines, else by
time within a second); at least 60 % of the lines needing one must get one. *(2026-11-23,
after a Spanish translation was taken for one:)* the second lines must read like the first:
lines in Hangul or kana get a rough transliteration (`rust/src/transliterate.rs`: Revised
Romanization without its sound changes, Hepburn kana; Han characters have no reading), and at
least half its letter pairs must be in the other version's line, over all such lines
(romanizations by other systems scored 0.63 to 0.89 in the tests, translations 0.03 and 0.21).
Lines only in Han characters can't be checked. The check runs when shown too, so a
translation kept before is dropped. The chosen text is
kept with the lyrics (`online_lyrics.romanized`, version 8); nothing found is asked again after
30 days. Uploads under a romanized title ("Yoru ni Kakeru") aren't found by the original's
title. Tried on the emulator with a stand-in.

*As built (2026-11-22), Android's romanization* *(the owner's choice, after LRCLIB had no
romanized "Growl" by EXO: all 20 uploads the same Hangul lyrics; Android's built-in rather than
a port of lyrembed's `korean-romanizer`, for LRCLIB's lyrics and the files', as a setting)*:
Settings → Lyrics → *Romanize Automatically* (on). Lyrics without any romanization (none in
the file, none from LRCLIB's other versions) get one line by line from ICU's `Hangul-Latin;
Hiragana-Latin; Katakana-Latin` (`lyrics/AutoRomanization`), marked "Romanized Automatically"
beside the source; Latin lines stay single, and so do lines with Han characters (ICU would read
kanji as pinyin), so Japanese songs get it only on their kana lines. ICU spells letter by letter,
without Korean's sound changes: 사랑해 → salanghae (lyrembed: saranghae), 학교 → haggyo; its
hyphens between syllables are dropped unless the line has its own. Nothing is written to the
files; it's done when the lyrics are shown.

*As built (2026-11-25), Japanese and Chinese* *(the owner: Korean works well, Japanese and
Chinese struggle; of three proposals the owner chose two crates over Android's ICU only)*:
lines with kana or Han go first to the Rust core (`rust/src/cjk.rs`, `romanize_cjk`), modelled
on lyrembed's `text.py`: the line in script runs (the prolonged mark ー is kana only beside
kana, the middle dot ・ punctuation); kana, and Han when the song has any kana
(`lyrics_japanese`; lyrembed's first hint), go to **kakasi** 0.1 (a Rust port of pykakasi with
its dictionary, GPL-3.0, so the readings are the desktop's, quirks included: 今日は →
"konnichiha"); Han in a song without kana goes to **pinyin** 0.11 (by pypinyin's author, MIT)
with tone marks, a syllable each (我爱你 → "wǒ ài nǐ"). Kanji reach kakasi with the kana after
them (見つけた, not 見 + つけた); the crate spaces okurigana apart ("mitsu ketayo"), so the
word is glued back when kakasi's last word is shorter than the kana alone (lyrembed's
`_join_kakasi` does this with pykakasi's tokens): "mitsuketayo", but "kimi no". Han kakasi
can't read (simplified forms) becomes pinyin, as in lyrembed. Full-width punctuation becomes
Latin (、 → ", "; lyrembed keeps it). Hangul (and anything left) then goes to ICU as before.
Not ported: lyrembed's character-set evidence for Han in a kana-less song, and the file's
language tag as a hint. The two dictionaries add about 2 MB to the library (3.5 → 5.4 MB on
arm64). Tested in `cjk.rs`, `AutoRomanizationTest` (through the bindings) and
`AndroidRomanizerTest` on the emulator; not yet on the owner's songs.

*Cantonese (2026-12-07, the owner asked, with Jewelcase's and lyrembed 1.3.0's Jyutping)*: Han
reads as one of three (`HanReading`, `lyrics_han_reading`, as lyrembed decides): Japanese with
kana; Cantonese with two or more colloquial Cantonese characters (lyrembed's list: 嘅咗喺啲冇嘢佢哋…);
else by the language tag (`jpn` Japanese, `yue` Cantonese; now a hint here too) and Mandarin
without one. A library song whose genre is Cantopop (Cantonese, Hong Kong, HK-Pop) and whose tag
says no more than Chinese counts as `yue` (`lyrics_with_genres`, Jewelcase's
`hinted_by_genres`). Cantonese goes to `rust/src/jyutping.rs`: rime-cantonese's dictionary
(CC BY 4.0, lyrembed's ToJyutping's source) as rust-canto 0.3.4 converted it, with rust-canto's
segmentation (fewest words, then the most frequent; MIT), for Han runs only. Copied, not a
dependency (the owner's choice): the crate is a Typst plugin whose exports call functions only
a Typst host has (the library didn't load), and its tree of maps took 56 MB of memory; here
`build.rs` makes a sorted table (word, first reading, frequency) deflated into the library
(1.3 MB), unpacked on first use (16 ms, a few MB) and searched by binary search. It segments
30,000 generated lines exactly as rust-canto does. Kept romanizations are keyed by the
language tag too (`ROMANIZER_VERSION` 2). Spotify songs get no hint (no genres from Spotify;
the desktop asks Wikidata, the phone doesn't): their lyrics are Cantonese only by colloquial
characters.

*The reading chosen by hand (2026-12-09, the owner asked, as Jewelcase's pill: many Cantonese
songs read as Mandarin)*: beside the source label over the lyrics, *Mandarin ▾* or
*Cantonese ▾* names the reading (`chineseReading`: Chinese without kana that the phone
romanizes, not lyrics with a romanization of their own; not with *Original Only*; not Korean
lyrics with a few Hanja (more Hangul than Han), nor kanji-only lyrics tagged Japanese, which
kakasi reads), and its menu offers *Mandarin (Pīnyīn)*, *Cantonese (Jyutping)* and
*Automatic*. The choice decides the reading (`songReading`): over the language tag, the genre
and colloquial Cantonese characters too (else choosing Mandarin there changed nothing); lyrics
read as Japanese stay so. Kept romanizations of a chosen reading are keyed by the choice as
well, apart from the lyrics' own. The view takes a choice only for the song it was read for
(`Choice.forSong`), so a song change doesn't romanize the next song with the last one's. Kept per song in `song_language` (version 22): a Spotify song by its URI, a library
song by `file:` and its path in the music folder; *Automatic* removes it. A choice, not kept
data: *Clear Older Data* leaves it. Not synced with the desktop. Seen on the emulator: Pīnyīn
to Jyutping and back, the choice kept after the app was stopped.

## 9. Phases

Each phase ends with something the owner can try on the phone, and a commit. These are
rough sizes in Jewelcase's sense of a phase (several sessions).

**Phase 0: toolchain and spikes** (one or two sessions). Ask the owner before installing
anything (CLAUDE.md, Working rules).
1. Android SDK, platform 37, build tools, an emulator image (API 37 and API 35), the NDK,
   rustup with the Android targets, `cargo-ndk`. Android Studio or not is the owner's choice.
2. An empty Compose app with `MaterialExpressiveTheme`, edge-to-edge, the navigation bar and
   dynamic colour, installed on the phone by the owner (`adb install`; ask first, §10).
3. **App Remote spike** (decides the app's design): connect, `play(uri)`, pause, seek,
   `queue(uri)`, the `PlayerState` events, and how reliably a song's end can be told apart from
   a pause or a skip. Also: whether it keeps working while the app is in the background with a
   media session running, how long the hand-over gap is in both directions, what happens with
   the two notifications, and Spotify Connect to another device. Write the results into this
   document (§6.1 *As built*).
4. **Tag spike**: `read_tags` through UniFFI on a file descriptor from a SAF document, with
   generated FLAC, M4A (with an `xid ` atom and `©lyr`) and MP3 (`TSRC`, `USLT`) files.
   Measure a full scan of a folder of 700 generated files.
5. **Login spike**: PKCE in a Custom Tab against the owner's client ID with the custom-scheme
   redirect.

*As built (2026-11-22):*
1. Done, except an API 35 emulator image (not now, the owner's choice): platform 37.2, NDK r30
   and build tools from Android Studio; rustup's toolchain apart from Fedora's (`tools/env.sh`).
2. Done: `MaterialExpressiveTheme` with dynamic colour, edge to edge, the short navigation bar
   with the three destinations and their empty states. On the emulator (API 37) and, installed
   over adb, on the owner's phone (Android 17, API 37.2): it runs, and the colours follow the
   wallpaper and dark theme.
3. Done (2026-11-22, on the phone with the owner): App Remote works; ends, pauses, skips and
   the user's choices can be told apart; hand-over in a quarter of a second. Results in §6.1,
   *As built*. The spike is on the Playlists tab under the login (App Remote Test).
4. Done. `read_tags` through UniFFI reads the ISRC from FLAC `ISRC`, the M4A `xid ` atom and MP3
   `TSRC`, and the lyrics from `LYRICS`, `©lyr` and `USLT`, on the emulator too
   (`ReadTagsTest`). The Library tab holds the spike for now: *Choose Music Folder* (the picker
   opens in Music), then a walk with `DocumentsContract` and `read_tags` on every file. **700
   generated songs** (`tools/make-test-media.py --copies 700`, in 70 album folders) on the API
   37 emulator: listing 0.7 s, reading the tags 2.8 s (4 ms a file; how that splits between
   opening the document and lofty is unmeasured). Unoptimized Rust took 6.7 s, so the Rust
   dependencies are optimized in debug builds too.
   **On the phone** (the owner's Music folder, 2026-11-22; the counts are in
   `CLAUDE.local.md`): a few hundred songs, none unreadable; listing 1.4 s, reading the tags
   **25 ms a file**. Real files are far larger than the generated ones (embedded covers, which lofty
   reads in full; `read_release_comment` parses the file a second time); not profiled yet. The
   incremental scan (§4.2) reads only new and changed files, so this is the first start's
   cost; phase 1 should look at it (cover art read only when wanted, one parse per file).
   **Fewer than one song in ten has an ISRC** (FLAC `ISRC` and M4A `xid `, counted
   independently on the phone with the same result): most of the owner's rips carry none.
   Nearly all songs have synced lyrics, all embedded: the copy has **no `.lrc` sidecars**
   (§4.1).
5. Done (2026-11-22, on the phone): the Playlists tab takes the client ID (DataStore), opens
   Spotify's login in a Custom Tab (Authorization Code with PKCE), and the
   `jewelcase-mobile://callback` redirect comes back to `MainActivity` (`singleTask`, which
   closes the tab). The code is exchanged and `/v1/me` names the account. Spotify granted all
   four scopes (`playlist-read-private`, `playlist-read-collaborative`, `user-library-read`,
   `app-remote-control`). The owner made a **new client ID** for the phone (§5.2): created
   after 2026-02-11, so all Development Mode limits apply; the request allowance is the
   account's either way. Tokens stay in memory until phase 2.

**Phase 1: local library and player**: folder choice, scan, Room, Library tab (albums,
artists, songs), album and artist screens, `PlaybackService` with ExoPlayer, mini and full
player, queue, ReplayGain, queue restore, the media notification.

*As built (2026-11-22):* all of the above (§4.3, §6.2, §6.3, §7.3), tried by the owner on
the phone: 410 songs scanned in 1.7 s; covers, editions, multi-disc albums, artists, playback,
the queue, locking the phone and the restored queue all as expected. Built: the Library tab's
top bar (Rescan, Settings), Albums / Artists as a connected button group at the bottom *(the
owner's choice; no Songs view)*, album and artist pages that slide in and out, opaque so they
don't show through each other (also under the back gesture; the owner found Navigation 3's
default fade odd), the album page (Play / Shuffle, tap a song, ⋮ menus), the artist page
(Albums, Collaborations, Appears On, by Jewelcase's `artists.rs`: names compared without case,
the most frequent spelling shown, joint credits linked, an artist's songs on other albums), the
mini player, the full player (predictive back follows the gesture; shuffle and repeat name their
mode), the queue sheet, *Play Next* / *Add to Queue* in one shared ⋮ menu, and Settings.
Material3 1.5: `ToggleButton`, the connected shapes, `FilledIconButton` with
`IconButtonDefaults.shapes()` need no opt-in; `ModalBottomSheet` is still
`ExperimentalMaterial3Api`; Media3's `onPlaybackResumption(…, isForPlayback)` is
`@UnstableApi`. Left for later: the cover colour scheme (phase 5, built), artist aliases
(lyrembed's list; the desktop sync brings it), a positive-gain processor if quiet songs bother
the owner.

**Phase 2: Spotify playlists**: Settings → Spotify (client ID guide, login), playlist and
Liked Songs reading with snapshots, MusicBrainz ISRCs (§5.4), matching, the Playlists tab and
playlist screen with badges, the *Likely* sheet and per-song overrides. Spotify songs aren't playable yet (or
open in the Spotify app).

*As built (2026-11-22):* all of the above (§4.3, §5.2–5.4, §6.3, §7.2, §7.3); the spikes are
gone from the Playlists tab (`EndDetector` stays for phase 3). Tried on the emulator against a
stand-in Spotify and MusicBrainz (a throwaway script with fictional playlists, and a demo
library of two albums): login through the Custom Tab, the first sync (5 requests), the counts
(sure matches by title and by the M4A's ISRC; "TQH" for "THE QUIET HOURS" *Likely*; an
instrumental and a live version not taken for the plain song; a song found only through
MusicBrainz's ISRC once *Online* was on), a refresh with nothing changed (2 requests), the
*Likely* sheet, *Use Library File…* and back, the filter, *Show Album*, playing from a
playlist, and the login kept across a restart without asking Spotify again within the hour.
On the owner's phone (2026-11-22): 47 playlists (24 read, 23 others' hidden), Liked Songs, 157
requests for the first sync; matches by ISRC once MusicBrainz's or the files' ISRCs were there;
the filter as expected.

**Phase 3: the mixed queue**: `MixedPlayer` with `SpotifyPlayer`, the hand-over, audio focus,
the Spotify app's choices, Connect devices, Search with Spotify results.

*As built (2026-11-22):* the mixed queue, the hand-overs, audio focus, the Spotify app's
choices, Connect (§6.1, §6.3), and **Search** (§7.2): a field at the top of the Search tab
(`SearchBarDefaults.InputField`, not the expanding `SearchBar`); the library's songs, albums
and artists as you type (SQL `LIKE`), then Spotify's songs (`/search?type=track&limit=10`, 450
ms after typing stops, each query once while the app runs, Jewelcase's rule), matched against
the library: a sure match plays from the file and isn't listed twice. Albums and artists open
in the Search tab's own pages. The playlist page queues the songs shown, library and Spotify;
a tap plays from that row. Tried on the owner's phone (2026-11-22), as described in §6.1.
Later the same day, as on the desktop: **Recent Searches** for an empty field (the last five,
newest first, once each, at least two characters; a search counts once a result is played or
opened, or Search is pressed on the keyboard; *Clear*), and the player's lyrics view stays open
or closed across restarts (Jewelcase's `lyrics-pane-open`).

**Phase 4: lyrics**: local sources, dual-line, the layout setting, LRCLIB, synced following
for both players, tap to seek.

*As built (2026-11-22):* all of the above (§8), tried by the owner on the phone: the files'
lyrics, LRCLIB, and Android's romanization (Growl by EXO, which LRCLIB has only in Hangul).

**Phase 5: polish and release**: motion and shape details, the cover colour scheme, empty and
error states, accessibility pass, release signing, the first release (§10).

*Performance review of the app's own code (2026-12-11; the owner, after one of the desktop):*
1.2.0 already had the desktop's fixes that apply to shared code (one read per file, matches
written only when changed). Measured on the emulator with the 724 generated songs (main-thread
CPU from `/proc`, in 1/100 s; frame stats from `dumpsys gfxinfo`), the rest was:
- **The play position ticked through the whole app**: `PlayerConnection.State` carried
  `positionMs`, updated every 100 ms, and `JewelcaseApp` read the state at its top, so the app
  shell, the mini player and the whole full player (pager, lyrics) were composed again ten
  times a second while playing. The position is its own flow now (`PlayerConnection.position`),
  read inside lambdas: the mini player's line draws it, the seek bar is its own composable
  (`SeekBar`), the lyrics take the current line through `derivedStateOf`. Playing with the
  Library in front (animations off, so only the tick counts): 46–63 → 24–31 per 20 s; the full
  player on the lyrics: 120–134 → 95–121 (the seek bar and its wave still move).
- **The turning play button** (the cookie, while playing) made its shape again and redrew it at
  every frame; it turns as the layer's rotation now, drawn again only while it morphs: 341–448
  → 241–257 per 60 s with the Library in front. Still a frame each refresh while it turns
  (120 Hz on the phone); `Modifier.preferredFrameRate` (stable in Compose 1.13) could ask for
  less, not tried: the emulator can't show its effect.
- **Covers** were Coil's `SubcomposeAsyncImage`, which Coil calls slow in lazy lists, in every
  tile and row; now `AsyncImage` over the placeholder: flinging the album grid, frames slow on
  the UI thread 115–117 → 82–102, janky 46–51 % → 42–49 % (the emulator's GPU dominates).
- **The scan's walk** listed one folder after another; now a level's folders four at a time
  (`walkLevels`, `WalkLevelsTest`): listing a scan that finds nothing new 427–455 → 170–290 ms.
Looked at and left: the queue's save (debounced, one small row every 5 s), the matcher (one
index, matches written only when changed), the statistics' queries (a few thousand plays), the
pages' sheen (drawn without composing). Not measured: `PlayerConnection.update` builds every
queue song again at each player event (linear in the queue; a long queue on the phone would
show it), folder covers (`f:`) aren't kept small as embedded ones are.

*Power review (2026-12-11; the owner asked):* where the app spends the battery, measured as
above (every thread of the process, in 1/100 s per 20 s, with frame counts):
- **In the background it's quiet**: playing with the screen off 22 (nearly all ExoPlayer's
  decoding), with another app in front 32; paused 2 a minute. No wake locks of its own (Media3
  holds what playback needs), no alarms, no polling of the Web API; the NAS pull is a job the
  user starts; `PlayerConnection`'s position ticks stop with the activity.
- **With the screen on, the endless motions were nearly everything**: the play button's turn
  and the seek bar's wave asked for a frame at every refresh, and each frame draws the whole
  window: the full player on the lyrics 1,101, the Library with the mini player 1,044; with
  the animations off 157 and 79. They step at about 30 frames a second now (`steadyFrames`,
  `ui/components/SteadyFrames.kt`), and the position's ticks wake on the same 33 ms grid
  (`FrameGrid`, from `SystemClock.uptimeMillis` for both: from the frame's time the two drifted
  apart by the frame's work and made 41 frames a second instead of 30): the full player 293–308
  (32 frames a second), the Library 188–215 (31). A new endless motion uses `steadyFrames`.
  Short ones (a page turning, a sheet) keep the display's rate.
- **Two timers that ran all the time**: the crossfade's check every 200 ms through every song
  while a fade was pending now sleeps until the fade is due (at most 5 s, again after a seek;
  tried on the emulator: the fades start 4 to 5 s before each end as before), and the queue's
  save every 5 s runs only while playing.
Then, untried on the phone (the emulator has neither): ExoPlayer's **audio offload**
(`AudioOffloadPreferences` in `PlaybackService.offload`), which hands the decoding to the
phone's audio hardware and lets the CPU sleep with the screen off, the largest saving left.
Only where the hardware plays gapless, and off while *Crossfade* is on (two songs at once, and
volume in small steps); ReplayGain is the player's volume, which offload keeps. `JcPlayback`
logs "audio offload on" when it's used. And `steadyFrameRate` (`Modifier.preferredFrameRate`
with 30) on the cookie, the wave and the mini player's line, so the phone's display may drop
to 30 Hz while only they move. To try on the phone: gapless albums, ReplayGain, a pause and
seek with the screen off, the lyrics staying in time; the battery's use over an hour played
with the screen off (Settings → Battery), before and after.

## 10. Testing and releases

- **JVM unit tests** for everything not tied to Android: the Web API client against a stand-in
  server (a throwaway script in the scratchpad, as for Jewelcase), the queue and hand-over
  state machine with a fake `SpotifyPlayer`, the scanner with a fake document tree, and the
  migrations. **Rust tests** come over from Jewelcase with the copied code.
- **Instrumented tests and screenshots** on the emulator, with generated media (FFmpeg or
  GStreamer in the scratchpad; never the owner's music). Compose UI tests for the screens;
  screenshot tests (Compose Preview screenshot testing or Roborazzi) for the theme in light and
  dark and at 200 % font size.
- **Spotify**: App Remote can't be faked end to end. The `SpotifyPlayer` interface has a fake
  for tests. Real App Remote runs only on the owner's phone, with the owner's say-so (it plays
  on their account).
- **The owner's phone is real hardware**: installing on it, reading logs from it
  (`adb logcat`) and playing on it only when the owner says so. The emulator is the default.
- Debug builds take `JEWELCASE_MOBILE_SPOTIFY_TEST_SERVER`-style overrides through a debug
  settings screen or build config, never in release builds.
- **Releases**: signed APKs attached to GitHub releases of this repository (private), titled
  "Jewelcase Mobile X.Y.Z", following the family's release rules. The release key lives
  outside the repository (path in `CLAUDE.local.md`); its SHA-1 is registered with Spotify
  (§5.2). An update check like Jewelcase's banner could come later (tags on GitHub releases);
  sideloaded updates install over the old APK when signed with the same key.

*As built (the release build, 2026-11-23, not yet signed):* `assembleRelease` runs R8
(`isMinifyEnabled`, `isShrinkResources`) and gives an arm64 APK of 8.6 MB. App Remote's own
rules miss two classes it refers to but doesn't bring (its unused Jackson mapper, an
annotation): `app/proguard-rules.pro` has `-dontwarn` for them. R8 keeps the Spotify types'
names and fields, which App Remote maps with Gson. They also keep only the name of
`ReleaseSpotifyLocator`, which App Remote builds by reflection to find the Spotify app: the
first release build on the phone said the Spotify app isn't installed. A keep rule holds its
constructor and interface, and `checkReleaseR8Seeds` (in `assembleRelease`) reads R8's seeds
to fail the build when they're dropped again. `-PreleaseOnEmulator` adds x86_64 to try a
release build on the emulator (signed with the debug key, by hand): the scan, covers, album
grouping, tags, lyrics (in the file and LRC, romanized), search, playback, the play log and the
statistics all ran there with no exception, so UniFFI's JNA calls survive R8. Everything reads
JSON with `org.json` (no reflection). On the phone (the owner, 2026-11-23; signed with the
debug key): Spotify songs play through App Remote, after the locator's keep rule above. No
signing config yet: the key, its backup and its SHA-1 with Spotify come with the first
release.

*Decided (the owner, 2026-11-22):* **no public release for now**; the app stays an APK built
here and installed on the phone over adb: no GitHub repository, tags or GitHub releases until
the owner asks. A signed release build (the key in `CLAUDE.local.md`'s place, its SHA-1 with
Spotify) is the owner's call too; until then the phone runs the debug build.

*As built (listening statistics, 2026-11-23; the owner's first of the four):* as Jewelcase's
(CONCEPT.md §6.3). **The log**: `play_log` (Room version 12), never trimmed, what played copied
in (a library song's tags, a Spotify song's title, artists, album, length and image), so it
outlives rescans. `MixedQueue.onLeft` reports a song when it's left (it ended, another was
chosen, it started over, it was removed, the queue was replaced, the Spotify app took over)
with how far it played; `PlayLog` keeps it under Jewelcase's rule (half of it, or 30 s;
at most its length), with *Listening Statistics* on (Settings → Playback, on; *Delete
Statistics…* asks first). **The ranking** is Jewelcase's own code (`rust/src/stats.rs`, the
pure part of its `core/src/db/stats.rs`, UPSTREAM.md): songs by title and artist, every
credited artist (the library's names kept whole), albums by title and album artist, the first
genre, the change against the period before. **The page** (the Library's ⋮ → *Listening
Statistics*): Week, Month, Year, All Time (kept); time listened, plays, songs, artists;
listening time as bars (Jewelcase's buckets: days, months, years beyond three years); the top
8 artists (their pictures; the library's open their page), 8 albums (the library's open), 20
songs (*Play* makes them the queue; a tap plays from there) and 6 genres, each with ↑, ↓ or
*New*. Tried on the emulator: four songs past the rule counted, one skipped after 5 s not.

*As built (playlists on the phone, 2026-11-23; the owner's choice: local ones first, Spotify
stays read-only):* as Jewelcase's local playlists, library files and Spotify songs mixed. Room
version 13: `local_playlist` and `local_playlist_item` (in order; a library song's or Spotify
song's details copied in, so a playlist still names a file that's gone and a Spotify song can
play). A Spotify song plays from the file the user chose or a sure match points to, as in
Spotify's playlists (`LocalSong.of`). The Playlists tab starts with *Your Playlists* (the
latest changed first, a mosaic of the first covers, *New Playlist…*), also without Spotify;
Spotify's follow under *From Spotify*. *Add to Playlist…* in every song menu (a Spotify song
with its details) and in the album page's menu (the whole album) opens a sheet: *New
Playlist…*, then the playlists, those already holding some of the songs first ("Has 1 of
these 3"); added at the end. The playlist's page: Play, Shuffle, its songs (*Move Up*, *Move
Down* and *Remove From Playlist* in each song's menu, the moves as TalkBack actions too),
*Rename…* (the name selected, typing replaces it) and *Delete…* (asks first). *Later
(2026-11-23):* songs are dragged by their handles as in the queue (`ui/components/DragReorder`,
which the queue uses too: the moved order shows until the saved one comes back). A Spotify
playlist's ⋮ has *Duplicate as Local Playlist* (Jewelcase's name), which opens the copy: its
name and songs in Spotify's order, Spotify songs as themselves (they play from a file as in any
playlist), Spotify's "local files" as the file they match, else left out; not for others'
playlists, whose songs Development Mode hides. *Change Cover…* (the photo picker, no
permission) keeps the picture scaled to at most 640 px as a JPEG in the app's
`files/playlist-covers` (`PlaylistCovers`; Room version 15, `local_playlist.cover`), shown
wherever the mosaic is; *Use Automatic Cover* goes back. Covers aren't synced; a cover whose
playlist went (here or by the sync) is deleted. *Import Playlist…* (the Playlists tab) and
*Export…* (a playlist's ⋮) read and write M3U/M3U8 and XSPF as Jewelcase does
(`library/PlaylistFiles`, Kotlin with `javax.xml`, after its `core/src/playlist_files.rs`), but
with paths below the music folder (the phone has no other): XSPF as relative URI references,
also a Spotify song's URI as `<identifier>` (Jewelcase passes over it), M3U8 files only. An
import finds a file by the path its location ends with (Jewelcase's absolute paths too), else by
title, artist and length (±3 s, one fitting), else a Spotify song by its identifier, and keeps
the rest as unavailable songs ("Imported: 2 of 3 songs are in your library", as the desktop
says). The file goes where the user saves it with the system's picker (the music folder is
where relative paths work; the app writes there only by that choice).

*As built (crossfade, 2026-11-23; the owner's third of the four):* Jewelcase's rules (CONCEPT.md
§6): Settings → Playback → *Crossfade*, 0–12 s (off); near a library song's end the next one
starts on a second ExoPlayer and the two fade with an equal-power curve, each at its own
ReplayGain volume (`ExoLocal`, `Crossfade`). Not for Spotify songs, the same song again (Repeat
One), songs shorter than three fades, and not within an album playing in order unless
*Crossfade Within Albums* is on (gapless otherwise, the next song lined up in the same player as
before). The queue follows the new song when the fade starts; the fading player's events are
ignored; pause, seek or a new queue ends the fade at once. The audio focus goes with the song:
the old player lets go of it before the new one asks, so they never pause each other and the
Spotify hand-over is unchanged. Jewelcase's *smart* fade needs its song analysis (the phone has
none): the last seconds fade. Tried on the emulator: two fades in a row (two players active for
about 5 s each, then one), ReplayGain on the new song. Not heard (the emulator has no sound):
for the owner.

*As built (the desktop sync, the phone's half, 2026-11-23; the owner's choices):* docs/SYNC.md
is the format. Settings → *Sync With the Desktop*: a folder (the system's folder picker, kept
with its permission); this phone writes `jewelcase-sync-<device>.json` there and reads the
other devices' ones switched on in Settings (*opt-in since 2026-11-26, the owner: a device
found starts off; those synced before stayed on, `Settings.startSyncOptIn`, once; both ways
after updating the phone and the desktop tried by the owner, 2026-12-11*), when it
comes to the foreground (at most every five minutes), when it's left, and
on *Sync Now* (`SyncController`, `DesktopSync`, `SafSyncFolder`: a temporary file renamed into
place). *Later (the owner, 2026-11-23: going into Settings to sync was too much):* the
Library's ⋮ has *Sync With the Desktop* (a toast says how it went); coming to the foreground
syncs at once when another device's file changed since the last sync (the folder's dates, one
query, against those the last sync saw, kept in DataStore; `othersChanged`); and unplugging the
phone (`ACTION_POWER_DISCONNECTED`, while the app runs) does the same 3 s later, so after the
desktop's sync over USB nothing is left to do on the phone. Merged: song choices and lyrics by the latest time per Spotify song (a forgotten choice
syncs too), MusicBrainz ISRCs by release, plays by id (only this phone's are written; *Delete
Statistics* remembers the others' ids), local playlists by UUID (the latest change wins whole;
deletions are kept so they hold), and the desktop's lyrembed aliases, which now reach the
grouping and matching (new aliases group the artists again). Room version 14: the choices'
times, forgotten choices, others' plays, skipped plays, playlists' UUIDs, their songs' paths
and ISRCs, deleted playlists. A library song is found by its path below the music folder, else
its ISRC, else title, artist and length. Tried on the emulator with a desktop file written by
hand: its playlist (one song on the phone, one not, both kept), its play in the statistics, the
phone's own file next to it. The desktop's half is Jewelcase's.

## 11. Later, perhaps

*The owner's list (2026-11-22)*, for after the desktop features: listening statistics, local
playlists, crossfade, the desktop sync and a TalkBack pass are built (§7.5, §10); the sync and
the statistics tried on the phone (the owner, 2026-11-23). What's left:

- New releases of followed artists *(low priority, the owner)*.
- Editing Spotify playlists: §5.5 (built, 2026-11-23; tried on the phone against the owner's
  account, the code review's fixes too, 2026-12-11).
- Local playlists: all the owner's additions are built (2026-11-23: dragging, copying a Spotify
  playlist, a cover of one's own, importing and exporting, publishing to Spotify).
- **Android Auto** (Media3 makes the library browsable there): later, before the widget (the
  owner, 2026-11-23).
- A home screen widget: not needed for now (the owner, 2026-11-23).
- ISRCs **in the files** *(the owner's idea, 2026-11-22)*: written by lyrembed (existing files)
  and cdport (new rips), noted in their CLAUDE.md, Open items. Jewelcase itself never writes
  music files. This app's own lookup (§5.4) stays useful for files without them.
- The desktop sync: the queue isn't synced. The owner syncs over USB (docs/SYNC.md) rather
  than install an app that keeps a cloud folder in step on the phone (2026-11-23); with the
  NAS, through its sync folder (§4.4).
- **A shared Rust crate with Jewelcase instead of copies** (§3.2): *the code stays copied for
  now (the owner, 2026-11-23).* It would change both repositories: the copied parts (tags,
  grouping, titles and artists, matching, lyrics, the statistics' ranking) would move into a
  crate of their own in Jewelcase's repository, without GTK, GStreamer or the database, with
  the phone's differences (tags from an open file) in it, and both apps would build from it
  (the phone pinned to a commit). The copies in `rust/` haven't
  drifted (none of the copied files changed in Jewelcase since, checked 2026-11-23).
  *Looked into again (2026-12-11, the owner asked):* still no drift. Of the ten copied files,
  `titles.rs`, `grouping.rs`, `artists.rs`, `matching.rs` and `lrc.rs` (about 2,660 lines) are
  identical to Jewelcase's HEAD and none changed there since copying; `tags.rs`, `flac.rs` and
  the lyrics' `mod.rs`/`sources.rs` differ only by the phone's changes (open files instead of
  paths, sidecars as text); `stats.rs`'s copied part is unchanged (Jewelcase changed only its
  database half). The one change upstream, the Cantonese reading in the lyrics crate (59a9492),
  the phone has in its own `cjk.rs`. A shared crate would mean, in Jewelcase: a crate without
  GTK, GStreamer, glycin, bliss and rusqlite split out of `core` (library, matching, the
  statistics' ranking, `spread.rs`), and tags, FLAC length and lyrics reading from open files
  (`Read + Seek`) instead of paths; here: a git dependency on a private repository (the build,
  cargo-ndk inside Gradle, then needs GitHub access) or a path to a checkout beside this one.
  It wouldn't cover the Kotlin ports of Jewelcase's logic (`SpreadShuffle`, `Deezer`'s
  reading, `PlaylistFiles`, `Sorting`, the ReplayGain rule, `Lrclib`, the Spotify edits),
  where drift is likelier. With the copies this still, staying copied costs little; a script
  comparing them with Jewelcase at their `UPSTREAM.md` commits would catch drift cheaply.

## 12. Risks and open questions

| # | Question | How it's settled |
|---|---|---|
| R1 | Does App Remote still work, for this client ID, in Development Mode, in 2026? Can a song's end be told reliably? | **Settled** (phase 0, §6.1): yes, with Spotify 9.2. The SDK is unmaintained since 2023 (no deprecation notice), so a Spotify update could still break it; the fallbacks stay |
| R2 | Gaps at hand-over, two media notifications, audio focus races | **Settled** (phase 3, on the phone, §6.1): the switches sound clean to the owner's ears, only our notification shows, pauses from anywhere follow. Not measured in milliseconds; songs ending loud, without a fade, also handed over cleanly (the owner, 2026-11-23) |
| R3 | Does Spotify still accept a custom-scheme redirect, and an Android package on a client ID? | **Settled** for the redirect and the login: `jewelcase-mobile://callback` works on a new client ID (§9). The package entry is App Remote's, tested with it |
| R4 | Rust toolchain for Android on Fedora | **Settled**: rustup apart from Fedora's rust, cargo-ndk and the NDK build the library from Gradle; it runs on the emulator (§3.2, §9) |
| R5 | The account's request allowance shared with the desktop | Few requests by design (§5.1); counted by kind in the log after every sync (phase 2: an unchanged library costs two requests) |
| Q1 | How does the music get onto the phone? | **Answered**: copied into the phone's Music folder (§4.1) |
| Q2 | German translation from the start? | **Answered**: not at first (§7.7) |
| Q3 | Release key: where is it kept? | **Answered**: outside the repository, its password in the GNOME keyring (path in `CLAUDE.local.md`); created 2026-11-23, backed up by the owner. Before the repository goes public, check whether the Spotify SDK's `.aar` may be in it |

**If App Remote stops working (R1; the owner, 2026-11-23: noted for then, nothing to do now).**
Not tried; ordered by promise. Soloist (the desktop's way) doesn't run on Android (a Linux
program playing through PipeWire), and Spotify refuses librespot on the owner's account.

1. **The Spotify app's media session** (Android's media controls, with notification access
   granted once: `MediaSessionManager.getActiveSessions`): play, pause, seek, skip, the song
   and its position, which is what `EndDetector` reads from App Remote now. Open: whether
   Spotify's session plays a given song (`playFromUri`/`playFromMediaId` with a `spotify:`
   URI); a spike on the phone first.
2. **The Web API to start a song** (`PUT /me/player/play` on the phone's Spotify device;
   Premium, the scope is already asked for) **with the media session to follow it**: no
   polling `/me/player`, which the request allowance (R5, §5.1) rules out.
3. **Open in Spotify** (built): always works, but Spotify takes over and the mixed queue ends.

The queue talks to Spotify only through `SpotifySide` (`MixedQueue.kt`) and the states
`EndDetector` reads, so a replacement is a new implementation of that, not a new queue.
