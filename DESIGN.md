# Jewelcase Mobile: Design

How Jewelcase Mobile works and why it's that way, for people changing the code. The code cites these sections by number, so the numbers stay. What users see is described in [README.md](README.md); rules, commands and traps are in [CLAUDE.md](CLAUDE.md).

*Jewelcase* alone means the desktop player. Its `CONCEPT.md` is cited where the phone follows the same rule.

## 1. What it is

An Android music player that does on the phone what makes Jewelcase worth having:

- Spotify playlists play from your own files where you have them. The other songs play through the Spotify app, in the same queue.
- Lyrics are synced and shown with their romanization.

It follows Jewelcase's idea and isn't a port of it. Good players for local music exist; the gap this app fills is Spotify playlists filled with your own files.

### 1.1 Goals

1. Spotify playlists and Liked Songs, each song played from the library when a copy matches.
2. One queue for files and Spotify songs, handed over song by song without the listener noticing.
3. Synced, dual-line lyrics: from the files, and from LRCLIB for Spotify songs.
4. A local library with albums and artists, small but done well.
5. A native app in Google's current design language (§7).

### 1.2 Not in scope

- The rest of the desktop: song analysis, smart shuffle, visualizer, companion tools, the feed of new releases.
- Changing music files. Tags, lyrics and covers are only read. The pull from a NAS copies whole files (§4.4).
- Other streaming services, the Play Store, layouts for tablets and foldables (§7.8).

## 2. Platform

| | |
|---|---|
| Android | `minSdk` 35 (Android 15), `targetSdk` 37 (Android 17), designed for a Pixel 11 Pro |
| Language and UI | Kotlin, Jetpack Compose, Material 3 Expressive |
| Playback | Media3 (ExoPlayer, `MediaSessionService`), Spotify's App Remote |
| Data | Room for the database, DataStore for settings |
| Shared code | a Rust library called through UniFFI (§3.2) |
| Build | Gradle with a version catalogue, `cargo-ndk` for the Rust part |

Versions are in `gradle/libs.versions.toml`. Release builds are for arm64 only.

Android 17 has two rules that matter here: an app needs the `ACCESS_LOCAL_NETWORK` permission to reach devices at home (§4.4), and large screens can't be locked to one orientation (§7.8).

## 3. Architecture

```
app (Kotlin)
  ui/        Compose screens and theme
  playback/  PlaybackService ── MixedPlayer ── MixedQueue
               ├─ ExoLocal: ExoPlayer, for files
               └─ SpotifyRemote: App Remote, the Spotify app plays
  library/   folder scan, Room, pictures, playlists on the phone
  spotify/   login, Web API, reading and changing playlists
  matching/  which file plays a Spotify song
  lyrics/    the files' lyrics, LRCLIB, romanization
  nas/       the pull from a NAS
  sync/      the sync with Jewelcase
  settings/  DataStore, language, app icon
  updates/   newer releases of the app itself
      │ UniFFI
rust/ (jewelcase-mobile-core)
  tags, album grouping, matching, lyrics, romanization, statistics' ranking
```

### 3.1 Kotlin side

- One Gradle module. Objects are built by hand in `AppContainer`, without a DI framework.
- Screens use ViewModels with `StateFlow`; data flows one way, from Room to the screen.
- Work that must outlive a screen (logins, lookups, changes sent to Spotify) runs in the app's scope. A lookup started by a page is kept even when the page is left.
- Failures carry a text for the user in the app's language and an English message for the log (`WordedException` in `Failures.kt`).

### 3.2 Why Rust for tags, matching and lyrics

Jewelcase has these rules in Rust, with tests, and they took long to get right: matching titles and versions, splitting artist credits, grouping albums, pairing lyric lines. lofty also reads tags that Android's own interfaces leave out, such as all ISRCs of a file and the lyrics.

- The files are **copied** from Jewelcase with their tests. [rust/UPSTREAM.md](rust/UPSTREAM.md) lists each file's commit and differences.
- They are copies and not a shared crate: they hardly change, and a shared crate would mean splitting Jewelcase's `core` and giving this build access to another private repository.
- The Rust side is functions without stored state: no database, no network. The exception is the matching index, an object built from the library.
- Android hands out open files, not paths. So the tag and lyrics readers take a file descriptor, and Kotlin reads the sidecar files and passes their text.

### 3.3 Updates

The app finds its own new releases on GitHub (`Updates`), as Jewelcase does, because no store does it.

- **The check** runs when the app comes to the foreground, at most twice a day. The answer is kept, so a release found is offered again after a restart without asking. A refusal counts as an answer.
- **Installing** uses Android's `PackageInstaller`. Android asks the user, and refuses an APK of another package or signed with another key. The SHA-256 that GitHub lists is checked first, which finds damaged downloads.
- Android's question can only appear over the app, so a finished download waits until the app is visible.
- Debug builds have another package and key and don't look for updates, except with a stand-in server.

## 4. Local library

### 4.1 The music folder

You choose one folder with the system's picker. The app keeps the permission and reads everything below through the Storage Access Framework.

- `MediaStore` isn't used: it doesn't show `.lrc` files, and it leaves out the tags needed here.
- The permission includes writing, only for the pull from a NAS (§4.4).

### 4.2 Scanning

- A scan runs at start and when the app comes to the foreground after five minutes. It compares path, date and size, and reads only new and changed files.
- When an update reads more of a file, its migration marks the songs (`TrackEntity.readAgain`), and the next scan reads them once more.
- A folder that gives no listing (its card is out, it was renamed) fails the scan. Taken for an empty one, it deleted every song and the choices for them.
- A level's folders are listed four at a time; listing was most of the time of a scan that finds nothing.
- Albums and artists are grouped by Jewelcase's rules (CONCEPT.md §3.3, §3.4) when anything changed.
- Covers are the embedded picture, else `cover`, `folder` or `front` as an image in the album's folder. Lists use small copies of embedded covers in the cache.

### 4.3 Data model (Room)

The entities in `library/db/` describe the tables, and `app/schemas/` holds every version from 18 on, the first release's; older databases can't be opened. What isn't obvious there:

- **Liked Songs is a row among the Spotify playlists**, with the ID `liked`, so one code path serves both.
- **Where a Spotify song plays from isn't stored** as a state. `matching/Source` works it out when the song is shown: your choice first, then the best match.
- Your choices are stored per Spotify song, not per playlist, and survive reading the playlists again and disconnecting.
- The play log and the playlists on the phone copy the song's details, so an entry keeps its name when the file is gone.
- Every change of the schema is a new migration with a test. A migration that a build has run is never edited.

### 4.4 The pull from the NAS

The phone mirrors the music folder of a NAS over WebDAV. The transfer is the app's own, so no sync app is needed on the phone.

**The rule: the pull copies whole files from the NAS. It replaces a file that isn't its own unchanged copy only after you agree, and what is gone from the NAS it deletes only from its own copies**, also after you agree. `PulledFiles` records what it wrote, with the date the phone gave each copy, and your answers. Older records have no such date and can't tell a copy from one edited to the same size: that file counts as yours.

How a file is planned (`PullPlan`), before anything is written:

| The file | What happens |
|---|---|
| is in the record, with the NAS's size and date | nothing |
| is on the phone without a record, same size, not older than the NAS's | counted as pulled, not downloaded |
| isn't on the phone, or is there as the pull wrote it | downloaded |
| is on the phone as another file: copied by hand, or changed since the pull | left alone and asked about |
| is gone from the NAS, and on the phone as the pull wrote it | offered for deletion; checked again just before it's deleted |
| is gone from the NAS, and changed on the phone | stays, and leaves the record: it's yours |

**Folders left out** (`ExcludedFolders`; Settings → NAS → *Folders to Pull*) are left alone on both sides: nothing in them is downloaded, asked about or offered for deletion. Copies pulled earlier stay, and so does their record: a file missing from the filtered list isn't gone from the NAS. Another music folder on the NAS forgets the choice.

**Names** (`PhoneNames`): Android changes a name it can't store when it makes the file (`Album: Live` becomes `Album_ Live`), and ignores upper and lower case. So the pull plans with the names the files get on the phone, and `RemoteFile.nasPath` remembers the NAS's. Without that, such files were missing at every check and came again.

The answers are saved, because the job plans anew and Android may start it again later. *Replace* holds for exactly the two files asked about, and ends when you stop the pull. *Keep* holds until the NAS's file changes. A file that appears or changes on the phone during the pull stays, and counts as failed.

How the pull runs (`Puller`):

- It starts only if there is room for everything plus 1 GB.
- Each file is written to a hidden part file beside its place, checked against its size, then renamed over the old copy. A part of the same version is resumed, and a whole one is renamed without downloading it again. The part's date is saved before the rename, so the next plan knows the file as the pull's when the app ended before the record was saved.
- It runs as a user-initiated data transfer job, on an unmetered network only. It goes on in the background and resumes when Android stopped it.
- `SafPullTarget` remembers each folder's listing during a pull. Without that, each step of each file lists all folders above it again.

Connection:

- HTTPS with a user and password of the phone's own. The password is encrypted with a key in the Android Keystore.
- A root certificate chosen in Settings is trusted besides the system's, for a NAS with its own authority.
- The whole tree is listed in one request (`Depth: infinity`), or level by level if the server refuses that; folders left out aren't looked into then. An index file on the NAS was rejected: something would have to keep it current, and a stale one would hide changes.

The sync files can go through the NAS too ([docs/SYNC.md](docs/SYNC.md)).

## 5. Spotify

### 5.1 Constraints

Spotify's rules for apps in Development Mode, as of 2026 ([migration guide](https://developer.spotify.com/documentation/web-api/tutorials/february-2026-migration-guide), [changes in March](https://developer.spotify.com/documentation/web-api/references/changes/march-2026)):

- The app's owner needs Premium.
- The songs of a playlist are given only to its owner and collaborators. Of other playlists, only the name is shown.
- A search returns at most 10 results per request and kind. Requests for several songs at once and for an artist's top songs are gone.
- Saving and following go through `/me/library`.
- **The allowance for requests belongs to the account**, not to the client ID. The phone and the desktop share it, so a block on one blocks the other.
- Spotify's data may be kept only for a while (§7.3, *Keep Spotify's Data*), and lyrics from another service may not stand next to its songs (§8). These are its Developer Terms and Policy, binding from 2027-01-07.

So requests are few by design: nothing is polled, unchanged playlists aren't read again, and answers are kept. Requests are counted by kind in the log after each sync (`JcSpotify`).

### 5.2 Client ID and login

- You enter a client ID of your own. It's never built into the app. Settings shows the steps, the redirect URI, the package and the certificate's SHA-1, which the Spotify dashboard needs for App Remote.
- The login is Authorization Code with PKCE in a browser tab and comes back through `jewelcase-mobile://callback`.
- Tokens are encrypted with a key in the Android Keystore and left out of backups.
- Permissions added later are listed in `SpotifyAuth.ADDED`. A login without them works on, and the app asks to *Connect Again*.
- Disconnecting forgets the playlists, saved albums and followed artists. Your choices for songs stay, and so do the names of artists, for the statistics (§7.3).

### 5.3 Reading the library

**Playlists** are read at start and when the app returns, at most once an hour, and when you pull the list down:

1. The list of playlists.
2. The songs of playlists whose snapshot changed. A playlist that Spotify refuses is marked and asked again only after a change.
3. Liked Songs' first page; the rest only if that page changed.
4. Saved albums, if their first page changed, and followed artists.

**Answers with an error:** an expired login is refreshed once. A short wait is waited out; a longer one blocks that kind of request until it's over, also across restarts. What was already read stays. A sync that Spotify refuses counts as the hourly one; after a failure on its side (5xx), as offline, the next return to the app tries again.

**Albums and artists** follow Jewelcase (CONCEPT.md §9.8):

- Saved albums and followed artists stand apart from the library, folded at the end of its lists, without those the library has.
- An artist page reads one page of releases when it opens and keeps it for a week; *Show All* reads the rest. An album's songs are kept for 90 days, unless *Keep Spotify's Data* ends earlier.
- *Save* and *Follow* change Spotify at once. Opening a page checks their state once per run, as the Spotify app may have changed it.

### 5.4 Matching

`matching.rs` is Jewelcase's (CONCEPT.md §9.5):

1. The same ISRC is a sure match.
2. The same title, version and artist with a length within 3 seconds is sure as well. Weaker agreement is *Likely*.
3. *Likely* matches are offered in a banner on the playlist's page and play from Spotify until you confirm them.
4. Your choice for a song (*Use Library File…*, *Always Stream From Spotify*) comes before any match.

All Spotify songs, those in the phone's playlists too, are matched again when the library, the playlists or the known ISRCs change.

**ISRCs from MusicBrainz:** few files carry an ISRC. With *Online* on, albums with a MusicBrainz ID are looked up, one request per album and at most one per second. The answers stay in the database and never go into the files. An album is asked again after half a year.

**Artist aliases** ("TXT" for "TOMORROW X TOGETHER") come from lyrembed's list on the desktop, through the sync. Without them such matches are *Likely* at best.

### 5.5 Editing Spotify playlists

You can edit playlists you own or collaborate on, by Jewelcase's model (CONCEPT.md §9.6):

- **An edit shows at once** and waits in an outbox (`spotify_outbox`) until it's sent, a few seconds after the last one. Offline or blocked, it waits longer.
- **Changes made elsewhere:** positions may no longer fit. So each edit names the song it follows, and is placed again if the playlist changed. At the end the playlist is read back; if it differs, Spotify's version is taken.
- **A lost answer** to an addition is checked before it's sent again, so songs aren't added twice.
- A playlist with waiting edits isn't read by the sync, which would undo them.
- Spotify removes every copy of a song at once, so the other copies are added again.
- **Liked Songs** are changed only in *Add to Playlist…*, through `/me/library`, 40 songs a request. They have no places and a song only once, so nothing is placed again; afterwards the first page is read back, the rest only if it differs.
- **A library song** needs its Spotify version. It's searched once and the result is kept; uncertain ones are asked about first (`SpotifyVersions`).

**Linked playlists** (*Create on Spotify…*, `LinkedPlaylists`): a playlist on the phone is created on Spotify and stays linked.

- Songs that aren't on Spotify stay in the phone's version, after the song they followed.
- Edits go from the phone's version to Spotify, and changes on Spotify come back. Both share one lock.
- Only one of the two is shown. The sync passes the link to the desktop.
- If the playlist disappears from Spotify, the link goes and the phone's version stays.

***Remove from Spotify…*** deletes your own playlist or unfollows someone else's, and offers to keep the songs as a playlist on the phone.

## 6. Playback

### 6.1 The mixed player

One media session serves the whole system: notification, lock screen, Bluetooth. Its player is `MixedPlayer`; behind it, `MixedQueue` decides what plays next, as plain logic that tests drive with fake players. Files play through ExoPlayer, Spotify songs through the Spotify app, controlled with App Remote.

**Play while the app isn't running** (headphones, a car): `PlayButtonReceiver` starts the service, which restores the last queue as at every start and plays it. Android ends an app whose service is started this way and stays silent, so the receiver first checks that there is a song to play.

**Changing over:**

- *File to Spotify:* ExoPlayer is stopped first, which releases the audio focus. So Spotify taking the focus never looks like a pause.
- *Spotify to file:* ExoPlayer takes the focus and Spotify pauses by itself.
- *Spotify to Spotify:* the next song is started when the end is detected. Spotify's own queue isn't used because it can't be cleared.

**Detecting the end** (`EndDetector`): App Remote doesn't report it. These are the signs, found on a real phone:

- About a second before the end the speed drops to 0 without a pause; then there's no song, then the same one at 0:00.
- A skip in the Spotify app looks the same but leaves more of the song. With more than 15 seconds left it counts as your choice: the queue lets go and shows *Playing in Spotify*; Play returns to the queue.
- Moving Spotify to another device also looks like a skip at first. So the detector waits up to two seconds for the song to come back where it was.

**Detecting the start** (`MixedQueue.Start`): a Spotify app that was just started, or has no connection, says it plays seconds before anything sounds, then begins again at the same place. So a song counts as playing once two of Spotify's states show its position moving. Until then the queue is buffering, the position stands still and the players say *Waiting for Spotify…*. App Remote reports changes only, so the queue asks for the position meanwhile (`askState`; the Spotify app on the phone answers, not the Web API). Without an answer, Spotify is believed after five seconds; while its answers show the song standing still, only after thirty. A song that stays paused for five seconds counts as paused in Spotify. Speed 0 in the middle of a song is buffering too.

**Other cases:**

- A pause made outside the app is mirrored, except right after one of our own commands, when it's an echo.
- A dropped connection is restored, at most once a minute. Commands wait meanwhile.
- A pause or seek that Spotify refuses isn't an error. Treated as one, it stopped the next song.
- App Remote can't name the device it plays on. One request after a start asks for it; another device shows as *Playing on …* with *Play on This Phone*.

If App Remote stops working: §12.

### 6.2 Local playback details

- **ReplayGain** is the player's volume, with Jewelcase's modes and its 4 dB on top, which brings files to about Spotify's loudness. *Automatic* uses the album's gain while an album plays in order. A volume can only lower, so quiet songs aren't raised above their own level.
- **R128 tags** count only without ReplayGain tags (CONCEPT.md §3.5).
- **Gapless** playback between files is ExoPlayer's.
- **Crossfade** (off; up to 12 seconds) plays the next file on a second ExoPlayer. It skips Spotify songs, Repeat One, songs shorter than three fades, and albums playing in order unless *Crossfade Within Albums* is on.
- **Audio offload** lets the phone's audio hardware decode, so the processor can sleep while the screen is off. It's off while crossfade is on, which needs two players.

### 6.3 Queue

- The list is always the order in which songs play. Media3's `SimpleBasePlayer` has no shuffle order of its own, so shuffle reorders the list, and turning it off restores the order. That's why songs can be dragged while shuffled.
- *Play Next* and *Add to Queue* form a block after the current song, *Next Up*. Shuffle leaves it alone.
- **The shuffle spreads out** (`SpreadShuffle`, the same as Jewelcase's `spread.rs`): an artist's songs get evenly spaced places with a little chance, and so do the albums within an artist. Plain chance puts songs of one artist together more often than people expect.
- *Shuffle Whole Albums* shuffles albums and keeps each in order, if the queue has more than one.
- A song from Spotify carries Spotify's symbol everywhere (`SourceBadge`); a library song has no mark.
- *Recently Played*, above the current song, has the last 30 songs that counted as played (§10.1's rule), as Jewelcase's queue does. It has a table of its own: the statistics can be off, are never shortened, and hold other devices' plays. The queue opens with the last two or three in sight and stays at the current song until you scroll. A tap plays a song in the current one's place, like a popular song.
- The queue is stored and comes back paused at start, unless that's turned off.

## 7. Interface

### 7.1 Design language

Material 3 Expressive with spring motion, shapes that change when pressed, and the wallpaper's colours. Light and dark follow the system.

- **Colours from the cover:** the player and the pages of albums, artists and playlists take their colours from the cover (`CoverTheme`). A grey cover gets a quiet scheme from its most common colour.
- **Page headers** show a *disc sheen* (`DiscSheen`): fine grooves around the cover and two wedges of light in the cover's colours, turning a little as you scroll. When the page is scrolled, its content slides on behind a transparent bar with a fade. A blur was rejected because it draws the page twice.
- **The mini player grows into the player.** One value from 0 to 1 moves everything, so a drag, the back gesture and a tap all drive the same motion.
- **The play button** is a circle while paused and Material's cookie shape while playing. The seek bar's played part is a wave.
- **App icon:** Android has no setting for it, so the manifest has one entry per disc and exactly one is enabled. Android closes a window opened through an entry that gets disabled. So a new choice takes effect when the app is left (`AppIcons`).

Follow the current Material guidelines and release notes rather than memory; parts of the expressive library are still marked experimental.

### 7.2 Navigation

A bar with three destinations: **Playlists**, **Library** (where the app opens) and **Search**. Each keeps its own pages. Back goes through the pages, then to the Library, and from there leaves the app. Settings and the listening statistics are in ⋮ on Playlists and Library.

- **Library:** Albums and Artists, switched by swiping or with the buttons at the bottom, within the thumb's reach. There is no list of all songs; Search and the playlists find them. Both views can be a grid or a list.
- **Playlists:** the phone's first, then Liked Songs and Spotify's. Other people's playlists are folded at the end.
- **Search:** the library answers while you type, and Spotify after a short pause. The chips choose a kind and a source. With *Library* chosen, Spotify isn't asked. A library match of a Spotify result isn't listed twice.

Pages slide along a fixed curve and not a spring: the back gesture can't hold a spring halfway.

### 7.3 Screens

**Playlist, album and artist pages** have a header with the cover, then the list.

- Playlists can be searched and sorted; the sort is kept per playlist, and Settings has the default. *Only Songs in My Library* hides songs that would stream.
- On album pages a dot marks songs that are in one of your playlists. Liked Songs doesn't count.
- The artist page lists albums, joint albums and songs on other albums. *About* shows Wikipedia's text and links; they come from MusicBrainz and Wikidata, as on the desktop (`ArtistAbout`).

**Artist pictures** (`ArtistPictures`): your own choice first, then a followed Spotify artist of the same name, then Deezer. Of several Deezer artists with the name, the one whose albums match the library's is taken. If that doesn't decide it, one must have ten times the fans of the next.

**The Popular section** (off by default; `PopularSongs`) shows the artist's songs you played most and, if chosen, Deezer's most popular ones. A Deezer song that isn't in the library is looked up on Spotify only when it's played or added somewhere. *Show More* goes from five songs to twenty; Deezer sends them all in its one answer.

A tap puts the song in the current one's place. With *Play All Popular Songs* the list shown becomes the queue from there: the tapped song starts at once, and those after it are looked up one by one and added at the end. The app stays connected to the player until that's done, also when it's left meanwhile.

**The player** has three pages to swipe: details, cover, lyrics. Below the controls is the top of the queue's sheet with the next song.

**A song's ⋮** opens a sheet, the same everywhere (`SongSheet`): the three frequent actions as large buttons, the others below. A swipe to the right adds a song to the queue. On album and playlist pages a long press selects several songs.

**Settings** in this order: Library, NAS, Spotify, Playlists, Playback, Lyrics, Appearance, Online, Sync With the Desktop, About. Two of them need an explanation:

- *Online* is the switch for MusicBrainz, LRCLIB, Deezer and Wikipedia. It's off until you answer the question on the Playlists tab.
- *Kept on This Phone* lists what is kept, with a way to clear each kind (`KeptData`). *Keep Spotify's Data* is a month by default; older answers and pictures go when the app comes to the foreground. Your own things (playlists, saved albums, choices, chosen pictures) aren't part of it. The names of Spotify's artists stay too, as the statistics need them to keep joint names whole (Jewelcase does the same); an artist's picture is asked for again when their page opens.

### 7.4 Empty and error states

Each empty screen has one clear action, such as *Choose Music Folder*. The loading indicator appears only after 0.4 seconds, so that quick answers don't flicker.

### 7.5 Accessibility

- Controls have names and are at least 48 dp high; section titles are headings.
- What needs a drag or a swipe is also offered as an action to TalkBack, such as *Move Up* in the queue.
- Text can grow to 200 %. With *Remove animations*, the endless motions stand still.

`AccessibilityTest` checks the screens that can be reached without data. The app hasn't been tried with TalkBack speaking.

### 7.6 Spotify attribution

Spotify's symbol marks its songs, unchanged. Menus have *Open in Spotify*, and its covers are shown as delivered. Spotify's design guidelines ask for this.

### 7.7 Language and wording

- English (British spelling, title case for buttons) and German. The app uses Android's per-app language, so its own setting and the one in the phone's settings are the same choice (`AppLanguage`).
- Dates, plurals and decimals follow the app's language.
- Names for shared ideas are Jewelcase's, in both languages.

### 7.8 Other screen sizes

The app is designed for a phone in portrait. In landscape the player puts cover and controls side by side. Tablets and foldables get the same layouts, stretched.

## 8. Lyrics

**Library songs** (CONCEPT.md §5): the `.lrc` file beside the song, then synced lyrics in the tags, then a text file or plain lyrics in the tags. Lines with the same time are paired as original and romanization.

**Spotify songs:** LRCLIB, only if *Lyrics From LRCLIB* is on. It's off by default because of Spotify's policy (§5.1). LRCLIB is asked for the song that plays and only while the lyrics are shown. Every answer is kept, also that there are none.

**Romanization**, if the lyrics have none:

1. *For LRCLIB's lyrics:* another version on LRCLIB that romanizes the same lines. Some versions are translations, so the line's letters are compared with a rough transliteration.
2. *With* Romanize Automatically *on:* the phone makes one. It's shown as *Romanized Automatically* and never written to the files.

| Script | Done by | Note |
|---|---|---|
| Japanese | kakasi, as lyrembed | the same readings as on the desktop, with the same mistakes |
| Mandarin | pinyin crate | with tone marks |
| Cantonese | rime-cantonese's dictionary in Jyutping | copied from rust-canto, which can't be used as a library and took far more memory |
| Korean | Android's ICU | letter by letter, without sound changes |

**Which language Chinese characters are:** with kana in the song, Japanese. With colloquial Cantonese characters, Cantonese. Otherwise the file's language tag or a Cantopop genre decides, and without those it's Mandarin. The button *Mandarin ▾* or *Cantonese ▾* over the lyrics changes it for that song. The choice wins over all of these except Japanese.

Romanizations are kept; raise `ROMANIZER_VERSION` when their result changes.

**The view:** the current line is large, and a tap on a line seeks to it. Scrolling by hand stops the following for three seconds. The label says where the lyrics come from.

## 9. Performance and battery

What made a difference, and has to stay that way:

- **The play position is a flow of its own** (`PlayerConnection.position`). As part of the player's state it composed the whole app again ten times a second. Read it only inside lambdas or small composables.
- **Endless motions use `steadyFrames`**, about 30 frames a second on a shared grid. At the display's full rate, the turning play button and the seek bar's wave were nearly all the app used with the screen on. Short motions keep the full rate.
- The play button turns as a layer and isn't drawn again for it.
- Covers use Coil's `AsyncImage`; `SubcomposeAsyncImage` is slow in lists.
- The timers for crossfade and for storing the queue run only when needed.
- The Rust dependencies are optimized in debug builds too; the scan is more than twice as slow otherwise.

In the background only the decoding is left. The app holds no wake locks or alarms of its own.

## 10. Statistics, playlists and sync

### 10.1 Listening statistics

As Jewelcase's (CONCEPT.md §6.3). A play counts after half the song or 30 seconds. The log is never shortened, because the statistics of past years come from it. The ranking is Jewelcase's own code (`rust/src/stats.rs`).

**The artists of a play** are kept one by one (`PlayLogEntity.artists`): Spotify lists them, and so do some files. A file's single credit is split by `rust/src/stats.rs`, with the library's artist names staying whole. Plays from a Jewelcase that only writes joined names are split as they arrive, and take Spotify's list when it's known (`StatsDao.takeSpotifysLists`). So the names of Spotify's artists needn't stay for the statistics.

**Plays and their songs.** A file that went and came back gets a new track ID. After each scan and sync, `StatsDao.relinkPlays` points plays without a song at the song of the same title and artist, on the same album first.

**Pictures** come from the song, then from the library's album of that name, then from any Spotify image the phone keeps for it. The sync files carry no images, so `PlayPictures` asks Spotify for what is still missing on screen: one request per song or artist. Artists are searched by name only with *Online* on. The answers, also that there is no picture (for 30 days), have tables of their own: they go with Spotify's other data, the plays stay. An artist found this way isn't kept as a known one, because it may be a namesake, whom *Go to Artist* and *Follow* would then offer. A tap on such an artist opens their Spotify page, found through the links of a song that was played and credits them by their whole name (`SongLinks.artistNamed`), for the same reason. Without one, only a followed artist of the name, or the only one the phone knows, is taken. Version 1.3.0 kept those found by name; database 25 removes the Spotify artists neither followed nor with releases kept.

### 10.2 Playlists on the phone

- They mix files and Spotify songs. A Spotify song plays from a file where one matches, as everywhere.
- M3U8 and XSPF can be imported and exported. Paths are relative to the music folder, because the phone knows no others. Only XSPF carries a Spotify song's address.
- A file is found by the end of its path, then by title, artist and length. Songs that can't be found stay in the playlist as unavailable.
- After each scan, `LocalPlaylistDao.relink` looks the same way for songs without their file (by path, ISRC, then title, artist and length): a file that went and came back has a new track ID. It leaves the playlist's time alone, so the sync doesn't take it for an edit.
- Covers are the songs' covers, an album's, or a photo. They aren't synced.

### 10.3 The sync with Jewelcase

[docs/SYNC.md](docs/SYNC.md) describes the files and how they're merged. On the phone:

- The sync runs when the app is left, and when it comes to the foreground: at once if another device's file changed, else at most every five minutes.
- It also looks for changes shortly after the phone is unplugged, because the desktop may just have synced over USB.
- A device found in the folder starts switched off.

## 11. Ideas

Not built:

- Android Auto, where Media3 makes the library browsable.
- New releases of followed artists.
- A pull from the NAS that starts by itself at home.
- Continuing the queue on the other device.
- A home screen widget.
- Raising quiet songs with ReplayGain, which needs an audio processor and a limiter.
- Highlighting single words in lyrics that have word times.
- Following a Spotify Jam (below).

**Spotify Jam.** The app can't join one by itself: the Web API has no Jam endpoints, [a reply in Spotify's developer forum](https://community.spotify.com/t5/Spotify-for-Developers/Web-API-info-for-Jams/td-p/6235408) says not to expect them, and App Remote has no call for it. What could be built:

| Option | Effort | Open questions |
|---|---|---|
| Open a Jam's link in the Spotify app, where you tap *Join* | small | adds little: the link opens Spotify without the app |
| Follow a Jam joined in Spotify: show its current song and lyrics, keep the queue from playing into it, perhaps add songs | medium | see below |
| Join through Spotify's private interfaces | rejected | undocumented, may break any time, and may put the account at risk |

Following would build on App Remote's player states, which the app reads already, and its `queue` call. None of this was tried. A test in a real Jam has to show first:

- whether App Remote reports the Jam's songs and position to a guest,
- whether `queue` adds to the Jam, and `play` changes the song for everyone,
- how the app can tell that a Jam is on; App Remote has no sign of it.

Files can't be part of a Jam. By [Spotify's rules](https://support.spotify.com/gh/article/jam/) hosting one and joining from afar need Premium, and the host can limit guests to adding songs.

## 12. Risks

**App Remote** is the weakest part: Spotify's library for it hasn't been updated since 2023, and an update of the Spotify app could break it. The queue knows Spotify only through `SpotifySide` (in `MixedQueue.kt`) and the states that `EndDetector` reads, so a replacement would be a new implementation of those. The candidates, none of them tried:

1. The Spotify app's media session, with access to notifications: it can play, pause, seek, and report the song and position. It's open whether it can start a given song.
2. The Web API to start a song, with the media session to follow it. Following it through the Web API would use up the request allowance.
3. *Open in Spotify* for each song, which ends the mixed queue.

Soloist, which the desktop uses, doesn't run on Android.

**The request allowance** is shared with the desktop (§5.1). A feature that asks Spotify often affects both.
