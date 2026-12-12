<p align="center"><img src="app/src/main/res/drawable-xxxhdpi/ic_launcher_fg_water_slide.webp" width="128" alt=""></p>

# Jewelcase Mobile

A music player for Android, for your own music files and Spotify. It's the phone companion of [Jewelcase](https://github.com/sobakah/jewelcase), the GNOME music player.

## Features

- **Albums and artists** from your music folder, as a grid or a list. Album, artist and playlist pages take their colours from the cover. Artist pages show a picture, a short text from Wikipedia and links, and if you turn on Settings → Library → *Popular Songs*, the artist's songs you played most and their most popular songs on Deezer (with *Online* on; songs you don't have play from Spotify). With both, *Your Most Played* shows first; flick sideways or tap *Popular on Deezer* for the other list.
- **Search** across your library and Spotify, for songs, albums and artists, or only one kind.
- **Quick song actions**: swipe a song to the right to add it to the queue, or press and hold to select several. The ⋮ menu has *Add to Playlist…*, *Add to Queue* and *Play Next* at the top; on a playlist that has the song already, *Add to Playlist…* offers to remove it or add it again. A song's details can be copied, all at once or a row with a tap.
- **Player** with the lyrics and the song's details beside the cover (swipe the cover, or tap it and then a label), a queue you can reorder, a shuffle that keeps an artist's songs apart, ReplayGain and crossfade.
- **Synced lyrics** from your files and `.lrc` files; for Spotify songs from LRCLIB if you turn on Settings → Lyrics → *Lyrics From LRCLIB* (off by default: Spotify's developer terms don't allow lyrics from another service next to its songs). Japanese, Chinese and Korean lyrics show a romanized line under each line; Cantonese in Jyutping (songs tagged `yue` or with the genre Cantopop, or written in colloquial Cantonese). When Chinese lyrics come out in the wrong reading, *Mandarin ▾* or *Cantonese ▾* over the lyrics changes it for that song.
- **Playlists** that mix your files and Spotify songs. Import and export M3U8 and XSPF, sort them, and give them a cover. On album pages, a dot after a song's title shows that it's already in one of your playlists.
- **Listening statistics**: your most played artists, albums, songs and genres by week, month, year or all time.
- **Sync with Jewelcase**: playlists, statistics, lyrics and your song choices are kept the same on the phone and the computer, through a shared folder, your NAS or over USB. Set it up in Settings → *Sync With the Desktop*, and switch on each device to sync with.
- **English and German**, in the phone's language or the one you choose in Settings → Appearance → *Language*.
- **Eighteen app icons** to choose from in Settings → Appearance, the desktop's discs.
- **Fewer requests**: what Spotify, LRCLIB, MusicBrainz, Wikipedia and Deezer answered is kept on the phone (Deezer's popular songs for a day), and so are small copies of your covers. Settings → Online → *Kept on This Phone* shows how much is kept, clears each kind, and *Clear Older Data…* clears what was kept more than a week, a month, three months or a year ago. What Spotify told is kept for a month, as Spotify's developer terms allow keeping its data only for a while; *Keep Spotify's Data* above it sets a week, three months or for good.
- **Your library from your NAS**: the pull copies your music from a NAS to the phone, and later only what's new or changed there.
- **Your music stays as it is**: Jewelcase Mobile never changes a music file. The pull from a NAS only copies whole files from it, and deletes only its own copies of files gone from the NAS, when you agree.

## Spotify

- Your Spotify playlists and Liked Songs show next to your own playlists.
- Songs you have as files play from them; the rest play through the Spotify app in the same queue.
- Spotify songs are matched to your files by ISRC, or by title, artist and length. If a match is uncertain, you're asked. With *Online* on, missing ISRCs are looked up on MusicBrainz.
- Your saved albums and followed artists show at the end of the Library. *Save* on a Spotify album's page and *Follow* on an artist's page change them on Spotify too (an older login asks you to connect again once, for one more permission; the app tells you when it starts).
- You can edit your own Spotify playlists here: their songs, order, name and cover. *Create on Spotify…* uploads one of your playlists and keeps it linked.
- When Spotify plays on another device, the player shows it and can move playback back to the phone.

## Requirements

- Android 15 or newer.
- Your music in a folder on the phone, or on a NAS with a WebDAV server to pull it from.
- For Spotify: Spotify Premium, the Spotify app, and a Spotify client ID of your own.

## Install

Download `jewelcase-mobile-*.apk` from the [releases page](https://github.com/sobakah/jewelcase-android/releases) on the phone and open it. Then open Jewelcase Mobile and choose your music folder.

New releases install over the old one and keep your data. To install a release over a copy you built yourself, uninstall that copy first.

## Connecting Spotify

1. Create an app at <https://developer.spotify.com/dashboard> with *Web API* and *Android* ticked.
2. Add the redirect URI and the package that Settings → Spotify shows, and the release SHA-1 fingerprint `94:71:D1:6D:9E:EE:06:75:4C:E1:25:DE:F9:F1:32:6E:00:B8:4A:DB`.
3. Paste the app's client ID into Settings → Spotify and tap *Connect*.

## Your library from a NAS

With your music on a NAS, Jewelcase Mobile copies it to the phone over your home Wi-Fi, through a WebDAV server on the NAS (the family's NAS setup has one, behind its HTTPS proxy).

1. In Settings → NAS → *Server*, enter the server's address (such as `https://nas.local:8447`), the user and password it has for the phone, and its music and sync folders (`Music` and `jewelcase-sync` unless yours differ). *Save* tests the connection.
2. If the NAS's certificate comes from an authority of its own (such as Caddy's), choose that authority's root certificate (`root.crt`) under *Certificate*.
3. Allow *Local Network* when asked: Android 17 asks before an app reaches devices at home.
4. Choose the music folder (Settings → Library) again if Settings asks: the pull needs to write into it.
5. Tap *Pull From the NAS*: it lists what's new or changed on the NAS, and a second tap pulls it. *Check Again* below it looks at the NAS anew first, when it may have changed since. The pull goes on when you leave the app, with a notification; *Stop the Pull* stops it, and the next pull goes on where it stopped.

- The pull mirrors the NAS's music folder: new files, and files changed there (new lyrics, for example), come whole. Before it starts, it checks the phone has room (and keeps 1 GB free).
- Files you copied to the phone yourself stay. One that's already at the same place, with the same size and not older than the NAS's, counts as pulled and isn't downloaded again.
- When files are deleted on the NAS, Settings → NAS → *Gone From the NAS* offers to delete the phone's copies. Only copies the pull made are deleted, and only when you agree; there's no trash.
- *Through the NAS* in Settings → Sync With the Desktop puts the sync files in the NAS's sync folder, so the phone and Jewelcase on your computer sync without meeting.

## Limits

- Only available as an APK, not in the Play Store.
- No crossfade or gapless playback between your files and Spotify songs.
- With *Crossfade* on, your files are played by the processor, not the phone's audio hardware, which uses a little more battery with the screen off.
- The songs of Spotify playlists you follow but don't own aren't shown.
- Spotify search gives ten results per kind at a time.
- Korean is romanized letter by letter.
- The pull runs when you start it, on Wi-Fi; it doesn't run on its own yet.

## Building

You need the Android SDK (platform 37.2, NDK r30), Java 25, and Rust through rustup with the Android targets and cargo-ndk. Then run:

```sh
. tools/env.sh && ./gradlew assembleDebug
```

This builds *Jewelcase Dev*, which installs next to a release. [CLAUDE.md](CLAUDE.md) has the details.

## License

GPL-3.0-or-later. The app as built is GPL-3.0-only, because it includes kakasi. Settings → *Licences* lists all components.
