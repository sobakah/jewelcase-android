# Changelog

All notable changes to Jewelcase Mobile are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow
[Semantic Versioning](https://semver.org/).

## [Unreleased]

### Added

- **Syncing with the desktop without going into Settings**: *Sync With the Desktop* in the
  Library's menu; opening the app syncs at once when the desktop wrote since, and so does
  unplugging the phone while the app runs.

- **Spotify playlist covers and removing**: give your own Spotify playlist a new cover, and
  delete or unfollow a Spotify playlist (keeping it on the phone if you like).
- **Create on Spotify**: a playlist on the phone becomes a Spotify playlist too and stays
  linked; changes go both ways, songs Spotify doesn't have stay on the phone.
- **Change your Spotify playlists** (your own and collaborative ones), as on the desktop: add
  songs (also from your files, found on Spotify), remove them, change the order, rename the
  playlist. Changes wait when there's no connection. Settings asks to *Connect Again* once.

- Development builds are called *Jewelcase Dev* and carry a badge on their icon, so they
  can sit next to the app on the same phone; in the sync folder they're *Jewelcase Mobile
  Dev*.
- **Choose the devices to sync with**: Settings → Sync With the Desktop lists the other
  devices in the sync folder, each with a switch; a device turned off isn't read.

- **Sync with the desktop Jewelcase** (Settings → Sync With the Desktop): choose a folder both
  reach (a cloud folder, or one you copy), and your song choices, ISRCs, lyrics, listening
  statistics and playlists are brought together with the desktop's; the desktop's artist
  aliases make more matches sure.
- **Crossfade** (Settings → Playback, 0–12 seconds, off): the end of a song from your files
  fades into the next, as on the desktop; albums playing in order stay gapless unless you
  choose *Crossfade Within Albums*.
- **Your own playlists** on the phone, mixing your files and Spotify songs: *New Playlist…*
  on the Playlists tab, *Add to Playlist…* in every song's and album's menu; drag songs by
  their handles or move them up and down, remove them, rename or delete the playlist; copy a
  Spotify playlist with *Duplicate as Local Playlist*; give a playlist a cover of your own;
  import and export M3U8 and XSPF files (also the desktop Jewelcase's). Spotify songs play from your files where
  you have them.
- **Listening Statistics** (the Library's menu), as on the desktop: a week, a month, a year or
  all time; time listened, plays, your top artists, albums, songs and genres, and how they
  moved. A song counts once half of it, or 30 seconds, has played. Settings → Playback turns
  the log off or deletes it; nothing leaves the phone.
- **TalkBack**: settings' switches read with their names, section titles are headings, queue
  songs can be moved and removed from TalkBack's actions menu, the seek bar reads the time,
  and the artist picture and album artist link are named and large enough to tap.
- The app opens on the **Library** tab, and Back on another tab returns there before closing
  the app.
- The mini player has a **Next** button.
- **Details** open at their full height, scroll when long, and close with one Back. Scrolling
  to the top of a sheet no longer makes it jump.
- **Search filters**: chips for only your songs, albums, artists or Spotify's songs.
- **Going back follows your finger** on album, artist and playlist pages, and the pages no
  longer bounce.
- In the player, the **artist and album open their pages**; a Spotify song's symbol opens it in
  the Spotify app, after asking.
- **Albums as a list** (a button in the Library's bar), and a **search in Albums and Artists**
  that looks only in that tab.
- **The mini player grows into the full player** as you drag it up, and the full player
  shrinks back as you flick it down or use the back gesture.
- The play button changes shape: a circle while paused, a slowly turning scalloped shape while
  playing.
- Dragging the seek bar ticks at each line of the lyrics shown.
- **Artist pictures** in the Artists list and on artist pages: a followed Spotify artist's
  picture, else one from Deezer with *Online* on, chosen as on the desktop. Tap the picture
  to choose another (Spotify's, one of Deezer's, or one of your photos) or go back to
  *Automatic*.
- **Search and sort in a playlist**: a search in the playlist's bar, and its songs by title,
  artist, album, date added or length, kept per playlist.
- **Recent Searches**: an empty search field lists your last five searches.
- The player remembers whether the lyrics were open, also after a restart.
- **Shuffle Whole Albums** (Settings → Playback): for a queue of several albums (a playlist,
  albums you queued), shuffle plays the albums in random order, each from start to end, as on
  the desktop. One album is still shuffled song by song.
- **App Icon** (Settings → Appearance): the nine discs of the desktop's app icons, as on the
  desktop; *Water Slide* by default.
- **More in the song menus**, as on the desktop: **Go to Album** and **Go to Artist** (your
  own album or artist page when you have it, else Spotify's), **Details** of the file (format,
  ReplayGain, ISRCs, the playlists it plays in, its lyrics, the file) and **Copy Title**. The
  player and the queue have the menu too; album and playlist menus copy their title.
- **Sorting**: albums by artist, title, year or date added, artists by name or date added (as
  on the desktop, Spotify's shelves too), playlists in Spotify's order or by name.
- Others' playlists, of which Spotify shows only the names, sit folded at the end of the
  Playlists tab.
- **Spotify's saved albums and followed artists** at the end of Albums and Artists, apart from
  your library (albums you have are left out). Spotify albums open like your own, playing your
  files where you have the songs; artist pages show their albums, EPs and singles. Settings →
  Spotify offers **Connect Again** once to allow this.
- **The player takes its colours from the cover**, changing smoothly from song to song.
- Spotify songs' covers in the full player and on the lock screen come in Spotify's largest
  size (640 px instead of 300 px).
- The seek bar waves while a song plays; a floating toolbar holds Lyrics, the queue and
  **Output** (Android's switcher for headphones, speakers and casting).
- Settings → About → **Licences**.
- **Lyrics** in the player: synced lines that follow the song, the current one large; tap a
  line to go there. Lyrics come from your files (tags, `.lrc` and `.txt` files), with the
  romanization line under (or over) the original where the lyrics have one. Spotify songs get
  their lyrics from LRCLIB, while the lyrics are on screen, with *Online* on. Lyrics in a
  non-Latin script get their romanization from another version on LRCLIB when one fits
  (a translation is not taken for one).
- **Romanize Automatically** (Settings → Lyrics, on): Korean and Japanese kana lyrics without a
  romanization get one from Android, marked as such; lines with kanji stay as they are.
- Settings → Lyrics: **Lyrics Layout** (*Original on Top*, *Romanization on Top*, *Original
  Only*) and **Lyrics From LRCLIB**.
- **Spotify songs play in the queue**: playlists, Liked Songs and search results play as one
  queue, your files where you have them and the rest through the Spotify app, controlled from
  Jewelcase Mobile (also from the notification, the lock screen and headphones). Choosing
  another song in the Spotify app lets go of the queue until you press Play again.
- **Search**: your songs, albums and artists as you type, then songs on Spotify; a Spotify song
  you have plays from your file.
- When Spotify plays on another device, the player shows which, with **Play on This Phone**.
  Settings → Spotify offers **Connect Again** once to allow this.
- Shuffle reorders the queue around the current song, so the queue can be rearranged while
  shuffled too.
- **Spotify playlists and Liked Songs** on the Playlists tab. Connect your account in Settings,
  which walks you through making a client ID. Playlists are read again only when they changed
  on Spotify; pull down to read them now.
- **Your own files for Spotify songs**: every playlist shows how many of its songs play from
  your library. Songs are recognised by ISRC, or by title, artist and length (an instrumental
  or live version never stands in for the original). Songs that are probably yours are
  offered to confirm (*Play From Library* or *Keep Streaming*).
- Per song: **Use Library File…** to pick the file yourself, and **Always Stream From
  Spotify**. **Only Songs in My Library** shows just the songs you have, remembered per
  playlist.
- **Look Up ISRCs Online**: Jewelcase Mobile can ask MusicBrainz for the ISRCs of your albums
  (once per album, nothing about you is sent), so more songs are recognised for sure. A song
  with several ISRCs (a reissue, another label) is recognised by any of them.
- **Your music folder as a library**: choose the folder once; songs are read again only when
  they change. Albums are grouped the way Jewelcase groups them (editions, disc folders,
  singles and EPs), with covers from the files or the album folder.
- **Library**: Albums and Artists, album pages, and artist pages with their albums, joint
  albums and their songs on other artists' albums.
- **Play Next** and **Add to Queue** for songs and albums: they form *Next Up* after the
  current song, as on the desktop; shuffle leaves Next Up and the songs played as they are.
- **The queue**: *Next Up* and *Next From: <album>*, songs dragged within their part (the list
  scrolls at its edges) and swiped away; the player's queue button is its largest.
- **Settings**: the music folder, Rescan, Spotify, ReplayGain, restoring the queue, online
  lookups. Open it from the account symbol on the Playlists tab or the Library's menu.
- **Playback** in the background with the media notification: a mini player, the full player
  with shuffle and repeat, and the queue (swipe to remove, drag to reorder).
- **ReplayGain** as in Jewelcase (automatic: album gain for an album played in order), and the
  queue comes back paused where it was.
