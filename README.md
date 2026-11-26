<p align="center"><img src="app/src/main/res/drawable-xxxhdpi/ic_launcher_fg_water_slide.webp" width="128" alt=""></p>

# Jewelcase Mobile

A music player for Android, for your own music files and Spotify. It's the phone companion of [Jewelcase](https://github.com/sobakah/jewelcase), the GNOME music player.

## Features

- **Albums and artists** from your music folder, as a grid or a list. Album, artist and playlist pages take their colours from the cover. Artist pages show a picture, a short text from Wikipedia and links.
- **Search** across your library and Spotify, for songs, albums and artists, or only one kind.
- **Quick song actions**: swipe a song to the right to add it to the queue, or press and hold to select several. The ⋮ menu has *Add to Playlist…*, *Add to Queue* and *Play Next* at the top.
- **Player** with the lyrics and the song's details beside the cover (swipe the cover, or tap it and then a label), a queue you can reorder, a shuffle that keeps an artist's songs apart, ReplayGain and crossfade.
- **Synced lyrics** from your files, `.lrc` files and LRCLIB. Japanese, Chinese and Korean lyrics show a romanized line under each line.
- **Playlists** that mix your files and Spotify songs. Import and export M3U8 and XSPF, sort them, and give them a cover. On album pages, a dot after a song's title shows that it's already in one of your playlists.
- **Listening statistics**: your most played artists, albums, songs and genres by week, month, year or all time.
- **Sync with Jewelcase**: playlists, statistics, lyrics and your song choices are kept the same on the phone and the computer, through a shared folder or over USB. Set it up in Settings → *Sync With the Desktop*, and switch on each device to sync with.
- **Nine app icons** to choose from in Settings → Appearance.
- **Read-only**: Jewelcase Mobile never changes your music files.

## Spotify

- Your Spotify playlists and Liked Songs show next to your own playlists.
- Songs you have as files play from them; the rest play through the Spotify app in the same queue.
- Spotify songs are matched to your files by ISRC, or by title, artist and length. If a match is uncertain, you're asked. With *Online* on, missing ISRCs are looked up on MusicBrainz.
- Your saved albums and followed artists show at the end of the Library. *Save* on a Spotify album's page and *Follow* on an artist's page change them on Spotify too (an older login asks you to connect again once, for one more permission; the app tells you when it starts).
- You can edit your own Spotify playlists here: their songs, order, name and cover. *Create on Spotify…* uploads one of your playlists and keeps it linked.
- When Spotify plays on another device, the player shows it and can move playback back to the phone.

## Requirements

- Android 15 or newer.
- Your music in a folder on the phone.
- For Spotify: Spotify Premium, the Spotify app, and a Spotify client ID of your own.

## Install

Download `jewelcase-mobile-*.apk` from the [releases page](https://github.com/sobakah/jewelcase-android/releases) on the phone and open it. Then open Jewelcase Mobile and choose your music folder.

New releases install over the old one and keep your data. To install a release over a copy you built yourself, uninstall that copy first.

## Connecting Spotify

1. Create an app at <https://developer.spotify.com/dashboard> with *Web API* and *Android* ticked.
2. Add the redirect URI and the package that Settings → Spotify shows, and the release SHA-1 fingerprint `94:71:D1:6D:9E:EE:06:75:4C:E1:25:DE:F9:F1:32:6E:00:B8:4A:DB`.
3. Paste the app's client ID into Settings → Spotify and tap *Connect*.

## Limits

- Only available as an APK, not in the Play Store. English only.
- No crossfade or gapless playback between your files and Spotify songs.
- The songs of Spotify playlists you follow but don't own aren't shown.
- Spotify search gives ten results per kind at a time.
- Korean is romanized letter by letter.

## Building

You need the Android SDK (platform 37.2, NDK r30), Java 25, and Rust through rustup with the Android targets and cargo-ndk. Then run:

```sh
. tools/env.sh && ./gradlew assembleDebug
```

This builds *Jewelcase Dev*, which installs next to a release. [CLAUDE.md](CLAUDE.md) has the details.

## License

GPL-3.0-or-later. The app as built is GPL-3.0-only, because it includes kakasi. Settings → *Licences* lists all components.
