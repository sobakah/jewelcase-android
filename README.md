# Jewelcase Mobile

An Android music player that plays your Spotify playlists from your own music files where you
have them, and streams the rest through Spotify, all in one queue. With synced lyrics,
romanized lines included.

It is the phone counterpart of [Jewelcase](https://github.com/sobakah/jewelcase), the GNOME
music player, made for Android in Google's Material design. It is not a copy of the desktop app.

**Status:** early. Pre-releases are on the
[releases page](https://github.com/sobakah/jewelcase-android/releases) as APKs (see
[Installing](#installing)). The design is in [DESIGN.md](DESIGN.md).

## What it does

- Shows your Spotify playlists and Liked Songs. Each song you have in your music folder plays
  from the file; the others play through the Spotify app, in the same queue, controlled from
  Jewelcase Mobile (the Spotify app plays in the background). If you choose another song in the
  Spotify app, Jewelcase Mobile stops following its queue until you press Play there again.
  When Spotify plays on another device (a speaker, your computer), the player says so and
  offers to bring it back to the phone.
- Finds your copies by ISRC, or by title, artist and length. When it isn't sure, it asks.
  If your files carry no ISRC, it can ask MusicBrainz for them (only if you allow it).
- Lets you browse your own albums and artists (each as a grid or a list; swipe between them,
  or use the buttons at the bottom), and search them and
  Spotify's songs, albums and artists in one place; the chips under the field show one kind,
  only your library or only Spotify, or both together. Choose a kind before you search, and
  Spotify is asked for that kind alone, with *More From Spotify* for the next ten (Spotify gives
  ten at a time; each tap is one request). Artists show
  their picture: a followed Spotify artist's of the same name, else Deezer's (with *Online* on;
  asked once a run for the Artists list and when an artist page opens, kept for 30 days, and a
  week when none was found). Tap an artist's picture to choose another: Spotify's, one of
  Deezer's artists of that name, or a photo of your own (kept in the app, not in your music
  folder), or go back to *Automatic*. Album, artist and playlist pages take their colours from
  the cover or picture, with a disc's grooves and sheen behind it; pull an artist's page down to
  ask Spotify again for their releases. *About* under an artist's name opens a short text from
  Wikipedia and links to Spotify, Wikipedia, MusicBrainz and their website (with *Online* on;
  looked up through MusicBrainz and Wikidata only when you open it, in your phone's language
  where Wikipedia has it, and kept for 30 days). Swipe a song to the right to add it to the
  queue; press and hold songs to choose several, and the bar plays them next, queues them, adds
  them to a playlist or removes them from yours. A song's ⋮ opens a sheet: *Play Next*, *Add to
  Queue* and *Add to Playlist…* on top, then the rest. It goes to its album or artist (yours, or
  Spotify's when you don't have it), shows its details (a file's tags, or what's known of a Spotify song, and the playlists that have it)
  and copies its title.
- Shows synced lyrics from your files (`.lrc` files and lyrics in the tags), with the original
  and its romanization on two lines, and lyrics from LRCLIB for Spotify songs (with *Online*
  on in Settings; asked only while the lyrics are on screen). Romanizations come from your
  files (lyrembed writes them), for Spotify songs from another version on LRCLIB when one
  fits, and otherwise from the phone itself (*Romanize Automatically* in Settings): Japanese
  with the same dictionary as the desktop's lyrembed (kakasi), Chinese as pinyin with tone marks
  (Han in a song without kana counts as Chinese), and Korean from Android (spelt letter by
  letter, so 사랑해 shows as "salanghae" rather than lyrembed's "saranghae").

Your own playlists live on the phone: *New* (or *Import*) beside *Your Playlists* at the top
of the Playlists tab, or *Add to Playlist…* in any song's or album's ⋮ menu (its sort button
lists your playlists by when they changed or by name). They can mix your files and Spotify songs
(Spotify songs play from your files where you have them); drag a song by its handle to move
it (as in the queue), or use its menu to remove it; the sort button lists
the songs by title, artist, album, date added or length instead (dragging is for *Custom
Order*), and the playlist's
menu renames or deletes it, or gives it a cover of your own (*Change Cover…*, or tap the
cover: one of its albums' covers or a picture from your photos; *Automatic* goes back to its
songs' covers). *Import* on the
Playlists tab reads an M3U, M3U8 or XSPF file (the desktop Jewelcase's too: songs are found by
the end of their path, else by title, artist and length; the rest stay in the playlist, greyed
out); a playlist's *Export…* writes XSPF (your files and Spotify songs) or M3U8 (your files
only), with paths below your music folder, so saved there other players find the songs. A Spotify playlist's menu has *Duplicate as Local Playlist*: a
copy on the phone you can change (Spotify hides the songs of other people's playlists, so those
can't be copied).

Your own Spotify playlists (and collaborative ones) can be changed here too, as on the
desktop: *Add to Playlist…* lists them after the phone's (songs from your files are looked up
on Spotify first; a version that may not be yours is asked about, and songs Spotify doesn't
have are left out), a song's menu removes it, and the playlist's menu has *Change Order on
Spotify* (drag the songs, then *Done*) and *Rename on Spotify…*. Changes show at once and go to
Spotify a few seconds later; without a connection they wait, and if the playlist changed
elsewhere meanwhile (on the desktop), Spotify's version wins. After an update, Settings asks to
*Connect Again* once, for Spotify's permission to change playlists.

*Create on Spotify…* in a playlist's menu makes a Spotify playlist of it: your files are looked
up on Spotify first, and the dialog says how many were found (a version that may not be yours
can be ticked). The playlist stays linked ("Also on Spotify"): what you change here goes to
Spotify, and what changes there comes back; songs Spotify doesn't have stay in it only on the
phone. *Stop Syncing With Spotify* unlinks it; deleting it here leaves the Spotify playlist.

*Change Cover…* on your own Spotify playlist (or a linked one) sends the picture to Spotify too.
*Remove from Spotify…* deletes your own playlist there (Spotify keeps it 90 days, to restore at
spotify.com/account/recover-playlists) or unfollows someone else's; it can stay on the phone as a
local playlist.

To sync with the desktop Jewelcase, choose a folder in Settings → *Sync With the Desktop*.
Each side writes its own sync file there and reads the other's: your choices of which file
plays a Spotify song, MusicBrainz's ISRCs, LRCLIB's lyrics, the listening statistics and your
playlists end up the same on both, and the desktop's artist aliases make more matches sure.
The phone syncs when you leave the app, when you open it (at once if the desktop wrote since,
else at most every five minutes), when you unplug the phone while the app runs (so after the
desktop's sync over USB, unplugging is all it takes), and with *Sync With the Desktop* in the
Library's ⋮ menu or *Sync Now* in Settings. Nothing goes anywhere else.

The simplest folder is the phone's own Music, Download or Documents folder, and it needs no
other app: when you connect the phone to the computer over USB (*File Transfer*), Jewelcase
finds the sync file there and offers to sync (or syncs at once, with *Sync With a Connected
Phone* in its Preferences). Settings lists the other devices in the folder, each with a
switch: one turned off isn't read. Devices pass on what they read, so to keep one apart, turn
it off on each. Then open Jewelcase Mobile, or tap *Sync Now*, to read what the
desktop wrote. A cloud folder works too, if an app keeps it in step on the phone and on the
computer (Syncthing, for example).

The Library and the Playlists tab share their bar: a search of that tab (albums, artists or
playlists by name), sort, and a ⋮ menu with *Listening Statistics* and *Settings*. *Listening
Statistics* shows what you played most this week, month, year
or ever, as on the desktop (a song counts once half of it, or 30 seconds, has played; Settings
→ Playback turns the log off or deletes it; nothing leaves the phone except through the sync
with the desktop).

Drag the mini player up (or tap it) for the full player, and flick it down (or go back) to
close it. Swipe the cover to the left for the lyrics, to the right for the song's details
(tap the cover to see which way is which); swipe back, or tap the small cover, to return. The
queue's top shows below the controls with the next song; drag it up or tap it to open the queue.
The output switcher is at the top, beside ⋮. Tap the time after the seek bar to switch between
the time left and the song's length. With the lyrics shown, dragging the
seek bar ticks at each line. Back gestures move the page the way your finger goes, from
either edge.

Settings → Playlists sorts every playlist you haven't sorted yourself, as on the desktop: one
default for *Your Playlists*, one for *Spotify Playlists*; choose that same sort on a playlist
to make it follow the setting again.

The app icon is a disc sliding out of its jewel case; Settings → Appearance → *App Icon* picks
the disc, from the desktop's nine. The media controls show the same symbol.
Android removes a home screen shortcut when the icon changes; add it again from the app list.

## What you'll need

- An Android 15 or newer phone (made for the Pixel 11 Pro).
- Your music in a folder on the phone. Jewelcase Mobile only reads it; it never changes your
  files.
- For Spotify: a Spotify Premium account, the Spotify app on the phone, and a client ID of your
  own from developer.spotify.com (Settings will walk you through it). If you connected before
  the Spotify app's songs played in the queue, Settings offers *Connect Again* once, for the
  permission to see which device Spotify plays on.

## Installing

Jewelcase Mobile isn't in the Play Store; each release comes as an APK.

1. On the phone, download `jewelcase-mobile-<version>.apk` from the
   [releases page](https://github.com/sobakah/jewelcase-android/releases) (under *Assets*).
2. Open it. Android asks once to allow installing apps from your browser or Files app; allow
   it, go back and tap *Install*.
3. Open Jewelcase Mobile, choose your music folder, and connect Spotify in Settings → Spotify.
   Settings shows what your client ID needs in Spotify's dashboard: the redirect URI, the app's
   package `io.github.sobakah.jewelcase.mobile` and its SHA-1 fingerprint
   (`94:71:D1:6D:9E:EE:06:75:4C:E1:25:DE:F9:F1:32:6E:00:B8:4A:DB` for the releases). Without
   them the Spotify app won't play for Jewelcase Mobile.

A newer release installs over the old one and keeps your library, playlists and settings. A
copy you built yourself is signed with another key and can't be updated by a release (or the
other way round): uninstall it first. The sync with the desktop brings back your song choices,
ISRCs, lyrics, plays and playlists.

## Building

Building needs the Android SDK (platform 37.2, NDK r30), Java 25 and Rust through rustup with
the Android targets and cargo-ndk; [CLAUDE.md](CLAUDE.md) has the details and commands. In
short: `. tools/env.sh && ./gradlew assembleDebug` builds a development copy, *Jewelcase Dev*,
which can sit next to a release on the same phone.
