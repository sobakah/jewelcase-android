# Changelog

All notable changes to Jewelcase Mobile are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow
[Semantic Versioning](https://semver.org/).

## [Unreleased]

### Added

- **Settings → Online → *Kept on This Phone***: how much the app keeps from Spotify, LRCLIB,
  MusicBrainz, Wikipedia and Deezer, and to be quicker. Open it to see each kind with a *Clear*
  button; *Clear Older Data…* clears what was kept more than a week, a month, three months or
  a year ago, of every kind at once. Your saved albums, followed artists, chosen pictures and
  playlists stay.

### Changed

- **Fewer requests to Spotify**: a Spotify album's songs are kept for 90 days, and where a
  Spotify song's *Go to Album* and *Go to Artist* lead is kept for good, instead of asking
  Spotify again after every start.
- **Album grids fill faster after a start**: the covers in your music files are kept as small
  copies, so they aren't read from the songs again.
- **Romanized lyrics show sooner** when a song plays again: the romanization made on the phone
  is kept.
- An artist page opened while the Artists list is still looking up pictures gets its picture
  next, instead of after the whole list.

## [0.6.1] — 2026-12-03

A faster pull from the NAS, and artist pages that keep what they find.

### Changed

- **A faster pull from the NAS**: the check reads the NAS's whole music folder in one request
  instead of one per folder, and the pull starts downloading at once instead of looking up
  each song's folder on the phone first; a pull of many small files takes about 40 % less time.
- **An artist's *About* is ready sooner**: it's looked up as soon as the artist's page opens,
  so it's usually there by the time you open *About*.

### Fixed

- **An artist's *About*, picture and releases on Spotify are kept when you leave the page**
  before they've arrived, instead of being looked up again next time.
- An artist's *About* keeps what was found on MusicBrainz when Wikipedia or Wikidata doesn't
  answer.
- Playback no longer stops with an error when Spotify refuses to pause (“Unable to pause”),
  for example on the way from a Spotify song to the next song.
- A pull from the NAS stopped early in a month (the 1st to the 9th) picks up where it left off
  instead of downloading the unfinished file again.
- After *Stop the Pull*, Settings → NAS no longer keeps showing the pull as running.

## [0.6.0] — 2026-12-02

Your library pulled from your NAS, and syncing with the desktop through it.

### Added

- **Your library from your NAS**: Settings → NAS pulls your music from a WebDAV server on your
  NAS into the music folder, and later only what's new or changed there. It checks for room
  first, goes on in the background with a notification, and picks up where a stopped pull left
  off. *Check Again* looks at the NAS anew before a pull. Copies of files deleted on the NAS are
  deleted only when you agree.
- **Sync through the NAS**: *Through the NAS* in Settings → *Sync With the Desktop* keeps the
  sync files in the NAS's sync folder instead of a folder on the phone.

### Changed

- Choosing the music folder asks to write into it too, which the pull from a NAS needs.
  Jewelcase Mobile itself still never changes a music file.

## [0.5.0] — 2026-11-26

A shuffle that keeps an artist's songs apart, syncing only with the devices you choose, and
fixes for shuffling, the app icon and the connection to the Spotify app.

### Changed

- **Syncing with a device is now your choice**: a device that turns up in the sync folder starts
  switched off in Settings → *Sync With the Desktop*; switch it on to sync with it. Devices you
  were syncing with before stay on.
- **Shuffle spreads artists and albums out**: an artist's songs no longer come one after
  another, and an artist's albums take turns. With *Shuffle Whole Albums*, an artist's albums
  are spread out too.

### Fixed

- **Choosing an app icon no longer closes the app**: the new icon appears once you leave it.
- **A shuffled queue no longer shuffles again** each time you leave the app.
- When the connection to the Spotify app drops while a Spotify song plays, Jewelcase Mobile
  connects again by itself instead of stopping with an error.

## [0.4.0] — 2026-11-26

Save albums and follow artists on Spotify, a dot for songs already in a playlist, and pages
that slide on behind their bar.

### Added

- **Save albums and follow artists on Spotify**: *Save* on a Spotify album's page, *Follow* on
  a Spotify artist's page and on your library artists' pages when the artist is known on
  Spotify. Your Spotify library changes at once, and so do the shelves in the Library. Settings
  → Spotify asks to connect again once, for the permission to follow artists.
- Tap a label on the player's cover (*Details*, *Lyrics*) to turn to that page.
- **A dot after a song's title** on album pages, your library's and Spotify's, when the song is
  in one of your playlists (the phone's or a Spotify one; Liked Songs doesn't count).
- When Spotify needs you to connect again for a new permission, a message says so when the app
  starts.

### Fixed

- Album, artist and playlist pages no longer cut off the cover at an invisible line below the
  bar when scrolled: the page slides on behind the bar, the cover still in sight, with a soft
  fade in the cover's colour behind the bar's buttons.
- An answer from Spotify that can't be read (a Wi-Fi sign-in page, say) no longer closes the
  app; it counts as a network error.

## [0.3.0] — 2026-11-25

Pages in their covers' colours, a song menu that's quicker to use, and more from the desktop:
an artist's text and links, sorting your own playlists, romanized Japanese and Chinese lyrics.

### Added

- **Album, artist and playlist pages in their cover's colours**, with a nod to the disc: fine
  grooves and a disc's sheen behind the cover, shining in the cover's own colours, fading into
  the song list.
- **Swipe between Albums and Artists** in the Library.
- **Pull an artist's page down** to ask Spotify again for their releases.
- **Sorting your own playlists**: title, artist, album, date added or length, as Spotify's
  playlists. Settings → Playlists has a default for each kind, as on the desktop.
- A sort button in *Add to Playlist…*: by when the playlists changed or by name.
- **About an artist**: *About* under the name opens a short text from Wikipedia and links to
  Spotify, Wikipedia, MusicBrainz and their website, as on the desktop (with *Online* on).
- **Swipe a song to the right** to add it to the queue.
- **Choose several songs** with a long press on an album or playlist page: the bar plays them
  next, queues them, adds them to a playlist or removes them from yours.
- **Search Spotify for one kind**: choose Songs, Albums or Artists before searching, and Spotify
  is asked only for that, with *More From Spotify* for the next ten.
- **A playlist's cover from its albums**: *Change Cover…* (or a tap on the cover) opens the same
  sheet as an artist's picture: *Automatic*, the covers of the albums in it, or your photos.

### Changed

- **Japanese and Chinese lyrics are romanized too**: lines with kanji read as the desktop's
  lyrembed reads them, Chinese as pinyin. Before, only kana were, and lines with kanji stayed
  without a romanization.
- **A song's ⋮ opens a sheet** instead of a long menu: the song on top, *Add to Playlist…*, *Add
  to Queue* and *Play Next* as large buttons, then going to its album or artist, details,
  and where it plays from. *Move Up* and *Move Down* are gone from it (drag the handle).
- **The app icon has depth**: the disc fills the icon, lit from above, with a light rim and a
  faint rainbow, as Android's own icons are drawn now. The media controls show a disc instead of a
  generic note.
- The search chips show before you type, and the field says what you're searching for.
- *New* and *Import* are small buttons beside *Your Playlists* on the Playlists tab.
- An artist's page shows the picture as a large rounded square; lists keep round pictures.
- The phone's playlist pages have the same header as albums and Spotify's playlists.

## [0.2.0] — 2026-11-24

The player, Search and the Playlists tab reworked after a day with 0.1.0 on the phone.

### Added

- **Lyrics and details by swiping the cover**: to the left for the lyrics, to the right for the
  song's details, laid out like the lyrics; a short swipe is enough. Tap the cover to see which
  way is which.
- **Details for Spotify songs**: what's known of the song and the playlists that have it. Details
  also list the phone's playlists.
- **Spotify's albums and artists in Search**, with its songs (still one request per search).
  Albums and artists you have open your own pages.
- **Search filters by source**: *Library* or *Spotify* narrows whatever kind is chosen (for
  example only Spotify's artists).
- **Artists as a grid**, as albums: the same grid or list button in the bar.
- A search and a ⋮ menu on the Playlists tab, as on the Library: search your playlists by
  name; the menu has *New Playlist…*, *Import Playlist…*, *Read Spotify Again*, *Listening
  Statistics* and *Settings*.
- Settings → Playlists → *Sort Songs in Playlists*: how playlists you haven't sorted are
  sorted.
- *Add to Playlist…* shows which playlists have the song already, Spotify's too.
- Tap the time after the player's seek bar to switch between the time left and the song's
  length.

### Changed

- **The player's controls**: repeat and shuffle fill and turn square while on, so they show in
  any cover's colours; repeat is now on the left, shuffle on the right.
- The queue's top always shows at the bottom of the player, with the next song (or *Queue*);
  drag it up or tap it to open the queue. The output switcher moved to the top, beside ⋮.
- The back gesture moves the page, Settings and the tab the way your finger goes, also from the
  right edge, and pages slide a little faster.
- Details list the most useful first: where the song plays from, its length, format, playlists
  and lyrics.
- Artists in lists are as tall as albums.
- A livelier look: tiles give a little when pressed, the cover shrinks while paused and leans
  as it's swiped, artist
  pictures have a scalloped shape on their page, and empty screens a shaped symbol.
- Settings is in the Playlists tab's ⋮ menu instead of behind the account symbol.

### Fixed

- Sheets (Details, the queue, the playlist sheets) close with a flick down on their content,
  not only by their handle.
- Tapping the top of *Close Player* sometimes opened the player again instead of closing it.
- The queue's songs no longer sit on a darker background than the queue.

## [0.1.0] — 2026-11-23

The first version: Jewelcase's idea on the phone, as an APK.

### Added

- **Your music folder as a library**: choose the folder once; songs are read again only when
  they change. Albums are grouped the way Jewelcase groups them (editions, disc folders,
  singles and EPs), with covers from the files or the album folder. Albums (as a grid or a
  list) and Artists, sorted by artist, title, year or date added, with a search that looks
  only in that tab; album pages, and artist pages with their albums, joint albums and their
  songs on other artists' albums.
- **Artist pictures**: a followed Spotify artist's picture, else one from Deezer with *Online*
  on, chosen as on the desktop. Tap the picture to choose another (Spotify's, one of Deezer's,
  or one of your photos) or go back to *Automatic*.
- **Spotify playlists and Liked Songs** on the Playlists tab. Connect your account in
  Settings, which walks you through making a client ID. Playlists are read again only when
  they changed on Spotify; pull down to read them now. Others' playlists, of which Spotify
  shows only the names, sit folded at the end. Spotify's saved albums and followed artists
  come at the end of Albums and Artists, apart from your library.
- **Your own files for Spotify songs**: every playlist shows how many of its songs play from
  your library. Songs are recognised by ISRC, or by title, artist and length (an instrumental
  or live version never stands in for the original); songs that are probably yours are
  offered to confirm (*Play From Library* or *Keep Streaming*). Per song: **Use Library
  File…** and **Always Stream From Spotify**; **Only Songs in My Library** per playlist.
  **Look Up ISRCs Online** asks MusicBrainz for your albums' ISRCs (once per album, nothing
  about you is sent).
- **One queue for your files and Spotify**: playlists, Liked Songs, albums and search results
  play your files where you have them and the rest through the Spotify app, controlled from
  Jewelcase Mobile (also from the notification, the lock screen and headphones). Choosing
  another song in the Spotify app lets go of the queue until you press Play again. When
  Spotify plays on another device, the player says which, with **Play on This Phone**.
- **The player**: a mini player with Next that grows into the full player as you drag it up;
  shuffle and repeat, a waving seek bar, the play button changing shape, colours from the
  cover, Spotify's largest covers, and a toolbar with Lyrics, the queue and **Output**
  (Android's switcher for headphones, speakers and casting). The artist and album open their
  pages; a Spotify song's symbol opens it in the Spotify app. Playback goes on in the
  background with the media notification; the queue comes back paused where it was.
- **The queue**: **Play Next** and **Add to Queue** form *Next Up* after the current song, as
  on the desktop; songs are dragged by their handles (the list scrolls at its edges) and
  swiped away. Shuffle reorders the queue around the current song; **Shuffle Whole Albums**
  plays the albums of a queue in random order, each from start to end.
- **ReplayGain** as in Jewelcase (album gain for an album played in order) and **Crossfade**
  (0–12 seconds, off) between songs from your files; albums in order stay gapless unless you
  choose *Crossfade Within Albums*.
- **Lyrics** in the player: synced lines that follow the song, the current one large; tap a
  line to go there, and dragging the seek bar ticks at each line. From your files (tags,
  `.lrc` and `.txt` files) and, for Spotify songs, from LRCLIB with *Online* on, with the
  romanization on its own line where there is one (*Original on Top*, *Romanization on Top*,
  *Original Only*). A romanization comes from another version on LRCLIB when one fits, or
  from Android for Korean and Japanese kana (**Romanize Automatically**).
- **Search**: your songs, albums and artists as you type, then songs on Spotify, with chips to
  narrow it and your last five searches.
- **Song menus** as on the desktop: **Go to Album**, **Go to Artist**, **Details** of the file
  (format, ReplayGain, ISRCs, the playlists it's in, its lyrics) and **Copy Title**, also in
  the player and the queue. Search and sort within a playlist (title, artist, album, date
  added, length), kept per playlist.
- **Your own playlists** on the phone, mixing your files and Spotify songs: *New Playlist…*,
  *Add to Playlist…* in every song's and album's menu; drag, move or remove songs, rename or
  delete the playlist, give it a cover of your own; copy a Spotify playlist with *Duplicate as
  Local Playlist*; import and export M3U8 and XSPF files (also the desktop Jewelcase's).
- **Change your Spotify playlists** (your own and collaborative ones), as on the desktop: add
  songs (also from your files, found on Spotify), remove them, change the order, rename the
  playlist, change its cover. Changes wait when there's no connection, and Spotify's version
  wins when the playlist changed elsewhere meanwhile. *Remove from Spotify…* deletes or
  unfollows a playlist, keeping it on the phone if you like.
- **Create on Spotify**: a playlist on the phone becomes a Spotify playlist too and stays
  linked; changes go both ways, and songs Spotify doesn't have stay on the phone.
- **Sync with the desktop Jewelcase** through a folder both reach (the phone's Music folder
  over USB works): your song choices, ISRCs, lyrics, listening statistics and playlists are
  brought together with the desktop's, and the desktop's artist aliases make more matches
  sure. It syncs when you leave or open the app, when you unplug the phone, and with *Sync
  With the Desktop* in the Library's menu; Settings lists the other devices, each with a
  switch.
- **Listening Statistics** (the Library's menu), as on the desktop: a week, a month, a year or
  all time; time listened, plays, your top artists, albums, songs and genres, and how they
  moved. Settings → Playback turns the log off or deletes it.
- **App Icon** (Settings → Appearance): the nine discs of the desktop's app icons. Development
  builds are called *Jewelcase Dev* and carry a badge, so they can sit next to a release.
- **TalkBack**: switches read with their names, section titles are headings, queue songs can
  be moved and removed from TalkBack's actions menu, and the seek bar reads the time.
- Settings → About → **Licences**.
