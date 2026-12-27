<p align="center"><img src="app/src/main/res/drawable-xxxhdpi/ic_launcher_fg_water_slide.webp" width="128" alt=""></p>

# Jewelcase Mobile

A music player for Android, for your own music files and Spotify. Your Spotify playlists play from your files where you have the songs, and through the Spotify app where you don't. It's the phone companion of [Jewelcase](https://github.com/sobakah/jewelcase), the GNOME music player.

## Features

- **Your library:** albums and artists from your music folder, as a grid or a list. Pages take their colours from the cover.
- **Playlists** that mix your files and Spotify songs. You can sort them, give them a cover, and import and export them (M3U8 and XSPF).
- **Synced lyrics** from your files and `.lrc` files. Japanese, Chinese and Korean lyrics get a romanized line under each line.
- **The player** shows lyrics and details beside the cover. It has a queue you can reorder, ReplayGain, crossfade, and a shuffle that keeps songs of the same artist apart.
- **Search** across your library and Spotify.
- **Artist pages** with a picture, a short text from Wikipedia and links. If you turn on Settings → Library → *Popular Songs*, they also show your most played songs and the most popular ones on Deezer, five of each until you tap *Show More*. A tap on one plays it in place of the current song and your queue goes on after it; *Tapping a Popular Song* can make the popular songs the new queue instead.
- **Listening statistics** by week, month, year or all time.
- **Sync with Jewelcase** on your computer: playlists, statistics, lyrics and your choices for songs.
- **Music from your NAS,** copied to the phone.
- **English and German,** and eighteen app icons, in Settings → Appearance.

## Requirements

- Android 15 or newer.
- Your music in a folder on the phone, or on a NAS with a WebDAV server.
- For Spotify: Spotify Premium, the Spotify app, and a Spotify client ID of your own (free, see below).

## Installing

1. On the phone, download `jewelcase-mobile-*.apk` from the [releases page](https://github.com/sobakah/jewelcase-android/releases) and open it.
2. Open Jewelcase Mobile and choose your music folder.

A copy you built yourself has to be uninstalled first.

### Updates

The app asks GitHub for a newer release at most twice a day, when you open it. A banner then shows what's new, and *Install* downloads the release.

- The first time, Android asks you to allow Jewelcase to install apps. It also asks before each update. The app closes while it's updated and keeps your data.
- Google Play Protect may offer to scan the app, because it doesn't come from the Play Store.
- Settings → About has *Check Now*, and *Check for Updates* turns the daily checks off.

You can also install a newer APK from the releases page over the old one.

## Using it

- **Swipe a song to the right** to add it to the queue. **Press and hold** a song on an album or playlist page to select several.
- **⋮ on a song** has everything else: *Add to Playlist…*, *Play Next*, *Go to Album*, *Details* and more.
- **In the player,** swipe the cover for the lyrics or the song's details. Pull up the bar at the bottom for the queue, and scroll up in it for the songs you played last.
- **Play on your headphones or in the car** goes on where you stopped, also when the app isn't running. It needs *Restore the Queue at Start* in Settings.
- **On album pages,** a dot marks songs that are already in one of your playlists.
- **Chinese lyrics in the wrong reading?** Tap *Mandarin ▾* or *Cantonese ▾* over the lyrics to change it for that song.

### Online services

Settings → *Online* lets the app ask other services: MusicBrainz (song codes that help to find your files), Deezer (artist pictures), Wikipedia and LRCLIB (lyrics). It's off until you say yes.

Lyrics for Spotify songs also need Settings → Lyrics → *Lyrics From LRCLIB*. It's off because Spotify's developer terms don't allow lyrics from another service next to its songs.

Answers are kept on the phone so that services are asked less often. *Kept on This Phone* shows how much that is and clears it. What Spotify sent is kept for a month; *Keep Spotify's Data* changes that.

## Connecting Spotify

1. Create an app at <https://developer.spotify.com/dashboard> with *Web API* and *Android* ticked.
2. Add the redirect URI and the package that Settings → Spotify shows, and the SHA-1 fingerprint of the releases: `94:71:D1:6D:9E:EE:06:75:4C:E1:25:DE:F9:F1:32:6E:00:B8:4A:DB`.
3. Enter the app's client ID in Settings → Spotify and tap *Connect*.

Your playlists, Liked Songs, saved albums and followed artists then appear in the app.

- **Which songs play from your files:** the app compares ISRC codes, or title, artist and length. If it isn't sure, it asks you. ⋮ → *Use Library File…* and *Always Stream From Spotify* let you decide for one song.
- **Editing:** you can change your own Spotify playlists here, add songs to your Liked Songs with *Add to Playlist…*, and *Save* albums and *Follow* artists. *Create on Spotify…* uploads one of the phone's playlists and keeps both the same.
- **Other devices:** when Spotify plays on another device, the player shows it and can bring it back to the phone.

## Music from a NAS

The app copies your music from a WebDAV server at home and later fetches only what changed.

1. In Settings → NAS → *Server*, enter the address (such as `https://nas.local:8447`), the user and password, and the music and sync folders on the NAS. *Save* tests the connection.
2. If your NAS has a certificate authority of its own (such as Caddy's), choose its root certificate under *Certificate*.
3. Allow *Local Network* if the app asks, and choose the music folder again if Settings says so.
4. Tap *Pull From the NAS* to see what's new, and tap again to copy it.

To leave folders out, such as audiobooks, take their tick away under *Folders to Pull*. What's already on the phone from them stays.

The pull goes on when you leave the app, and continues later where it was stopped. It keeps 1 GB free on the phone.

**What happens to your files:**

- Files that are only on the phone stay.
- If you copied a file to the phone yourself or changed it there, and the NAS has another version, the app asks whether to replace it. There's no trash. A file you keep is asked about again only when it changes on the NAS.
- If files were deleted on the NAS, the app offers to delete the copies it made. It asks first, and there's no trash.

Nothing else in the app changes your music files.

## Syncing with Jewelcase

In Settings → *Sync With the Desktop*, choose one of these:

- a folder that your computer reaches too, such as a cloud folder,
- a folder on the phone, such as `Music`; Jewelcase finds it when you connect the phone over USB,
- *Through the NAS,* if you set one up.

Then turn on the devices to sync with, on the phone and on the computer. [docs/SYNC.md](docs/SYNC.md) describes the files.

## Limits

- It's only available as an APK, not in the Play Store.
- There's no crossfade or gapless playback between your files and Spotify songs.
- Spotify doesn't show apps the songs of other people's playlists.
- Spotify search gives ten results per kind at a time.
- Korean is romanized letter by letter, so it can differ from how it's spoken.
- The pull from a NAS runs only when you start it, and only on Wi-Fi or another unmetered network.

## Building

You need the Android SDK (platform 37.2, NDK r30), Java 25, and Rust through rustup with the Android targets and `cargo-ndk`.

```sh
. tools/env.sh && ./gradlew assembleDebug
```

This builds *Jewelcase Dev*, which installs next to a release. [CLAUDE.md](CLAUDE.md) has the other commands and [DESIGN.md](DESIGN.md) explains how the app works.

## License

GPL-3.0-or-later. The app as built is GPL-3.0-only, because it includes kakasi. Settings → *Licences* lists all components.
