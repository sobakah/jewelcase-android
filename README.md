<p align="center"><img src="app/src/main/res/drawable-xxxhdpi/ic_launcher_fg_water_slide.webp" width="128" alt=""></p>

# Jewelcase Mobile

A music player for Android that plays your Spotify playlists from your own music files where you have them.

Jewelcase Mobile is the phone companion of [Jewelcase](https://github.com/sobakah/jewelcase), the GNOME music player: the same idea, made for Android in Material design, not a copy of the desktop app. Songs you have play from your files, the rest through the Spotify app, in one queue, with synced lyrics and their romanization. The design is in [DESIGN.md](DESIGN.md).

## Your files and Spotify together

- **What you own plays from your files**, also inside Spotify playlists and Liked Songs. Jewelcase Mobile matches Spotify songs to your files by ISRC, or by title, artist and length, and asks when it isn't sure. With *Online* on, MusicBrainz fills in ISRCs your files lack.
- **What you don't own plays through the Spotify app** in the background, in the same queue and controlled from here. When Spotify plays on another device, the player says so and offers to bring it back to the phone.
- **Your Spotify playlists can be changed here**: add and remove songs, change their order, name and cover. *Create on Spotify…* makes a Spotify playlist of one of yours, and keeps the two linked.
- **Search** finds your albums, artists and songs and Spotify's together. The chips show one kind, and only your library or only Spotify; choose a kind before searching, and *More From Spotify* lists Spotify's next ten.

## Features

- **Library**: your albums and artists as a grid or a list; swipe between them. Album, artist and playlist pages take their colours from the cover, with a disc's sheen behind it. Artists show a picture from Spotify or Deezer, or a photo of your own (tap it to choose), and *About* under the name opens a short Wikipedia text and links.
- **Songs**: swipe one to the right to queue it. Press and hold to choose several, then play them next, queue them, add them to a playlist or remove them. A song's ⋮ opens a sheet with *Add to Playlist…*, *Add to Queue* and *Play Next* on top, then its album, artist and details.
- **Player**: drag the mini player up for the full player. Swipe the cover for the lyrics or the song's details; the queue opens from below the controls. ReplayGain and crossfade between your own songs are in Settings → Playback.
- **Lyrics**: synced lyrics from your files and `.lrc` files, and from LRCLIB for Spotify songs (with *Online* on). Romanized lines show under the original: from your files (lyrembed writes them), from LRCLIB, or made on the phone for Japanese, Chinese and Korean (*Romanize Automatically*).
- **Your own playlists**: *New* or *Import* (M3U, M3U8, XSPF) on the Playlists tab. They mix your files and Spotify songs; drag to reorder, sort, choose a cover from their albums or your photos, export. *Duplicate as Local Playlist* copies a Spotify playlist to the phone.
- **Listening statistics**: what you played most this week, month, year or ever, in the Library's ⋮ menu. They stay on the phone; Settings → Playback turns them off or deletes them.
- **Sync with Jewelcase**: choose a folder in Settings → *Sync With the Desktop*. Your choices of which file plays a Spotify song, the ISRCs, lyrics, statistics and playlists become the same on both. The phone's own Music folder works over USB without any other app: connect the phone (*File Transfer*) and Jewelcase offers to sync. Nothing goes anywhere else.
- **Your own icon**: Settings → Appearance → *App Icon* picks one of the desktop's nine discs.
- **Your files stay yours**: Jewelcase Mobile only reads your music folder; it never changes your files.

## What you'll need

- An Android 15 or newer phone (made for the Pixel 11 Pro).
- Your music in a folder on the phone.
- For Spotify: Spotify Premium, the Spotify app on the phone, and a client ID of your own (see below).

## Install

Jewelcase Mobile isn't in the Play Store. On the phone, download `jewelcase-mobile-*.apk` from the [releases page](https://github.com/sobakah/jewelcase-android/releases) and open it; Android asks once to allow installing apps from your browser or Files app. Then open Jewelcase Mobile and choose your music folder.

A newer release installs over the old one and keeps your library, playlists and settings. A copy you built yourself is signed with another key, so uninstall it first; the sync with the desktop brings your choices, plays and playlists back.

## Connecting Spotify

Settings → Spotify walks you through it:

1. Create an app at <https://developer.spotify.com/dashboard> and tick *Web API* and *Android*.
2. Enter what Settings shows: the redirect URI, the package `io.github.sobakah.jewelcase.mobile` and the releases' SHA-1 fingerprint `94:71:D1:6D:9E:EE:06:75:4C:E1:25:DE:F9:F1:32:6E:00:B8:4A:DB`. Without them the Spotify app won't play for Jewelcase Mobile.
3. Paste the app's client ID into Settings and tap *Connect*.

## Limits

- An APK for Android 15 and newer, outside the Play Store; English only so far.
- No crossfade or gapless playback between a song from your files and one from Spotify.
- Spotify doesn't let apps list the songs of playlists you follow but don't own, so they can't be played or copied here.
- Spotify search gives ten results of a kind at a time, and artists' releases can be read only a few times a day per account; the phone shares this allowance with the desktop Jewelcase.
- Korean is romanized letter by letter (사랑해 shows as "salanghae"); lyrembed's romanization in your files reads better.

## Building

Building needs the Android SDK (platform 37.2, NDK r30), Java 25, and Rust through rustup with the Android targets and cargo-ndk; [CLAUDE.md](CLAUDE.md) has the details. In short, `. tools/env.sh && ./gradlew assembleDebug` builds *Jewelcase Dev*, which can sit next to a release on the same phone.

## License

Jewelcase Mobile's code is GPL-3.0-or-later. It uses kakasi for Japanese romanization, which is GPL-3.0-only, so the app as built is GPL-3.0-only. Settings → *Licences* lists everything it's built from.
