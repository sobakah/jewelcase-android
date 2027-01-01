# Changelog

All notable changes to Jewelcase Mobile are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow
[Semantic Versioning](https://semver.org/).

## [Unreleased]

## [1.5.2] — 2027-01-01

The next scan of your music folder reads every file once more.

### Fixed

- **All artists of a song count** when its file lists them one by one, as some shops write them.
  Only the first was read, so guests were missing from the song, the search and the statistics.
  The same goes for release types, by which soundtracks are recognised.
- **Spotify artists with a comma in their name**, such as "Tyler, The Creator", count as one artist
  in the statistics, also with a guest and for songs played on the computer. Plays so far are sorted
  out once in the update.
- Plain lyrics with headings such as "[Verse 1: Name]" are no longer called synced.
- An empty picture in a file no longer hides the album folder's cover.
- **Songs with brackets inside brackets** in the title, such as "(feat. A, (G)I-DLE & B)", find
  their file, and the statistics name their guests right.
- **Two albums with a word in common** are no longer taken for one: a single "Love You" was hidden
  from the Spotify shelves because of "Love Me" in your library.
- Of several files of a song, Ogg Vorbis, WavPack and APE ones are played rather than an MP3.
- The lyrics in WAV, AIFF and AAC files show in the player.
- **A playlist change Spotify refuses at first** is no longer lost when the connection drops before
  the second try, and removing one copy of a song no longer takes its other copies with it then.
- **About an artist**: the text stays while Wikipedia doesn't answer, instead of being gone for a
  month. It's also found when the files have an artist ID MusicBrainz doesn't know.
- Playlist files (.m3u) of older Windows programs keep their accented letters, so their songs are
  found.
- Removing one copy of a song from a Spotify playlist and then the other no longer puts one back
  when Spotify refused the first change.

## [1.5.1] — 2026-12-27

### Added

- **Recently Played in the queue**: the last 30 songs you played, above the current one. The last
  few show when you open the queue; scroll up for the rest. A tap plays a song again and your queue
  goes on after it.
- **Folders the NAS pull leaves out**: Settings → NAS → *Folders to Pull* shows the folders on the
  NAS, and those without a tick aren't copied. What's already on the phone from them stays.

### Fixed

- **A Spotify song no longer seems to play before Spotify is ready**, only to jump back a few
  seconds later. The players say *Waiting for Spotify…* and a light runs along the progress bar
  until the song really plays.
- **Artists such as "Earth, Wind & Fire" stay one artist in the statistics** when older Spotify data
  is cleared or you disconnect Spotify. They were counted as three afterwards.
- **An album saved while its page is still loading** stays on the shelf. Spotify had it, but the
  button went back to *Save*.

## [1.5.0] — 2026-12-23

### Added

- **Liked Songs in *Add to Playlist…***: they come right after the playlists that already have the
  song, above all others. A song that is in them already can be taken out there.
- ***Show More* under popular songs** on artist pages: up to 20 of each list instead of five. A
  Deezer list the phone has kept already still has five, for a day at most.
- **A popular song no longer empties the queue**: it plays in place of the current song, and your
  queue goes on after it. Settings → Library → *Tapping a Popular Song* can make the popular songs
  the new queue instead, one after another from the one you tapped.
- **Play on headphones or in the car goes on where you stopped**, also when the app isn't running,
  with shuffle and repeat as they were. It needs *Restore the Queue at Start*.

### Fixed

- **The library no longer empties when the music folder can't be read** (its memory card is out,
  or the folder was renamed): the scan says so, and songs and your *Use Library File…* choices
  stay.
- **A NAS pull no longer makes a new copy of the same songs each time** when a name has a
  character Android can't store ("Album: Live"), or two folders differ only in upper and lower
  case. Files with such a name, or a very long one, no longer fail. Copies made before
  ("… (1)") stay; delete them by hand.
- Lyrics and *Details* no longer close the app when the song's file is gone or the folder's
  permission is lost, nor lyrics when LRCLIB's answer can't be read.
- *Review* no longer closes the app when a playlist has the same *Likely* song twice.
- A Spotify song in a playlist on the phone now plays from your file also when none of your
  Spotify playlists has it.
- A Spotify song skipped while the Spotify app is still connecting no longer starts to play.
- The last song of a queue that played to its end counts only once in the listening statistics
  when the app is restarted afterwards.
- **Each tab keeps its pages and its search** when you look at another tab and come back.
- Back closes Settings or the player again after the phone was turned while they were open; it went
  back on the page below them.
- The player no longer opens by itself with the next song after the queue was emptied in it.
- Settings goes on from where the finger let go when you close it with the back gesture; it jumped
  back first.
- When you go on to another page while a playlist is being removed from Spotify, that page stays
  open and the removed playlist's page closes, not the other way round. A quick second tap no
  longer opens a page twice.
- *Sync* is in ⋮ also when the sync goes through the NAS and no folder on the phone was chosen.
- Pause works while a Spotify song is still starting.
- The first change of songs in a new queue follows that queue's crossfade rules: an album started
  while a playlist played no longer fades its first two songs into each other.
- A song fading out stops when a call or another app takes over the sound; it played on until the
  crossfade had ended.
- Leaving the app right after opening it no longer leaves its connection to the player open.
- **Artists with a comma in their name stay whole**: "Tyler, The Creator" no longer becomes two
  artists when you add the song to a playlist from the queue, the statistics or *Your Most Played*,
  or go to the artist.
- The statistics no longer split the names of Spotify artists you follow or have opened
  ("(G)I-DLE").
- After a restart the queue goes on with the song it was at, also when the file of an earlier one
  is gone; it went on with a later song.
- Turning shuffle off after a restart brings the queue's order back, and songs added with *Play
  Next* or *Add to Queue* stay the next ones.
- One file that can't be opened no longer makes the whole library scan fail; it is skipped and read
  with the next scan.
- A scan that's interrupted while it sorts songs into albums no longer leaves new songs out of the
  library until something else changes.
- Searching the library ignores upper and lower case in every alphabet ("ärger" finds "ÄRGER"), and
  finds "%" and "_" as they're written.
- *Keep Spotify's Data* and *Clear Older Data* also clear albums and artists kept only for
  something that has gone, and the Spotify versions found for your songs.
- An answer that isn't MusicBrainz's, such as a Wi-Fi's login page, no longer stops the sync with
  Spotify.
- A song added to a Spotify playlist on the phone gets its recording's code (ISRC) at once, so your
  file is found for it.
- Lyrics files that begin with a byte order mark, as some Windows programs write them, show their
  first line.
- A lyrics file added next to a song shows the next time the song plays; before, the app had to be
  restarted.
- Skipping quickly through Spotify songs no longer asks LRCLIB for the same lyrics again and again.
- LRCLIB's romanizations with times are preferred to untimed ones that cover as many lines.
- Songs a scan can't read are reported with the real cause ("Permission denied"), not only as
  "failed to parse file".
- A wait Spotify asked for holds from the first request after the app starts, also before the first
  sync.
- While Spotify asks to wait with your playlists, saved albums and followed artists are still read,
  and the rest isn't asked for again each time you open the app.
- Pulling down to refresh your playlists no longer waits until the lookups at MusicBrainz are done.
- Giving up *Connect Again*, or a failure in it, no longer disconnects you from Spotify; Settings
  says why it failed.
- A Keystore that's busy for a moment no longer disconnects you from Spotify or forgets the NAS's
  password.
- An answer of the NAS about another folder, from a proxy that rewrites paths for example, is
  refused; the pull took your copies for files gone from the NAS.
- The pull from the NAS ends when the NAS no longer answers or takes the login, instead of trying
  each remaining file; a single file the phone refuses no longer ends it.
- With the music folder on an SD card, the pull looks at the card's free space, not the phone's
  own.
- An unexpected failure of the folder's storage during the pull or the sync is shown in Settings
  and no longer closes the app, and so is an address or password of the NAS the sync can't use.
- The pull's notification no longer comes back after the pull was stopped.
- Removing several chosen songs from a Spotify playlist is one change: all of them go, also when a
  change is being sent at that moment.
- Tapping a song a playlist on the phone has twice starts at the place you tapped.
- A search no longer closes the app when Spotify lists the same song, album or artist twice.
- *More From Spotify* no longer replaces the results of a search you started meanwhile, and the
  keyboard's Search key tries a failed search again.
- Pulling down an artist's page no longer shows a loading sign for good when the artist isn't
  followed on Spotify, or when Spotify can't be reached.
- An album's page says why when Spotify can't be reached and nothing of the album is kept yet; it
  stayed empty.
- With large text or the phone turned, dialogs with choices and the pages that say what to do first
  scroll; buttons and choices could be out of reach.
- Large text is no longer cut off in *Popular*, at the top of the player's queue and on the large
  buttons of a song's menu.
- A link no longer closes the app when the phone has no browser or no Play Store; it says so, and
  Spotify's page in the Play Store opens in the browser instead.
- The NAS's password being typed is no longer part of the state Android saves for the app.
- *Keep a copy* stays off when the phone is turned while the dialog to remove a playlist from
  Spotify is open.
- *Clear* and *Clear Older Data* finish when you leave Settings meanwhile.
- The note in Settings → NAS that the music folder has to be chosen again goes as soon as you've
  chosen another folder.
- A song's changed cover shows after the scan; the old one stayed until the app was restarted.
- **With the phone turned, the player shows the whole cover with the title, and the controls beside
  it**; the cover was cut off and the title missing.
- Opening the app is quicker when artists' other names came from the desktop's sync: the library
  was sorted into albums again at every start.
- A song's ⋮ menu that is taller than the screen stays in place when a flick through it reaches the
  top.
- Choosing a very long, thin photo as an artist's picture no longer closes the app.
- A song added to or removed from a Spotify playlist while the sync reads that playlist no longer
  goes back to how it was until the next sync.

## [1.4.1] — 2026-12-13

### Fixed

- A tap on an artist in the listening statistics could open another artist whose name contains
  theirs, or a namesake, or nothing; when no page is found, it now says so.
- Artists of the same name that version 1.3.0 found for the statistics no longer show up as the
  song's artist, with their picture or under *Follow*.
- A failed update is no longer blamed on Android when the download went wrong.
- A NAS pull ended just before a file was put in place no longer downloads it again.
- Plays of a removed song no longer move to another album's song of the same name (an "Intro" on
  another album, a live version), with its cover.
- Names whose accented capitals differ ("BJÖRK", "Björk") now find each other: pictures in the
  listening statistics, an artist's page and most played songs, and *Follow*.

## [1.4.0] — 2026-12-13

### Added

- **Jewelcase Mobile updates itself**: when there's a new release on GitHub, a banner says so and
  shows what's new. *Install* downloads it, and Android asks once more before it replaces the
  app. Settings → About has *Check for Updates* and *Check Now*.
- **Jewelcase Mobile speaks German**, whenever the phone does. Settings → Appearance →
  *Language* chooses English or German whatever the phone's language is; so does the phone's own
  list of app languages.
- **Artists outside your library open from the listening statistics**: a tap on an artist you
  played from Spotify opens their Spotify page.

### Changed

- **The pull from the NAS asks before it replaces your own files**: those you copied to the phone
  yourself or changed there, when the NAS has another version. Until now it replaced them without
  asking. What you keep is asked about again only when it changes on the NAS. For files pulled
  with an earlier version, the app can't tell whether you changed them, so it asks about each
  once, when it changes on the NAS.
- The descriptions in Settings are shorter and easier to understand.
- What went wrong is said in the app's language, and more plainly: no connection, no answer in
  time, or a service that answers with an error.

### Fixed

- **Files you changed on the phone are no longer deleted** with those gone from the NAS: only
  copies still as the pull wrote them are offered for deletion. Copies pulled with an earlier
  version stay too, as the app can't tell whether you changed them.
- **Pictures missing in the listening statistics** and in *Your Most Played*: Spotify songs played
  on your computer get their covers, and artists outside your library their pictures. Albums show
  their cover also when the song played last has none.
- Plays find their song again after its file was gone for a while: it has its cover, plays from
  the statistics and counts in *Your Most Played*.
- **Songs in the phone's playlists find their file again** after it was gone for a while or was
  moved: they play from it and have its cover. So do songs of a synced playlist whose file comes
  to the phone later.
- A tap on a song in the statistics no longer plays another one when a song above it can't be
  played.
- In the listening statistics, long listening times are no longer cut off in their tile, and the
  last date no longer runs past the chart's edge.
- Settings no longer says that the listening statistics never leave the phone: syncing shares
  them with your other devices. *Romanize Automatically* mentions Cantonese.

## [1.3.0] — 2026-12-11

### Added

- **Nine more app icons**, as on the desktop: Prism, Red Tape, Lime, Colour Code, Pool,
  Lightning Bolt, Zebra Crossing, Diagonals and White, in Settings → Appearance → *App Icon*.
- **Popular songs on artist pages**, as on the desktop: *Your Most Played*, the artist's songs
  you played most, and with *Online* on, their most popular songs on Deezer, which play from
  your files when you have them and from Spotify otherwise. With both, the two lists sit side
  by side in compact rows: *Your Most Played* first, a flick or a tap on *Popular on Deezer*
  for the other. Off by default: turn it on in Settings → Library → *Popular Songs*.

### Changed

- **Lighter while music plays**: the app no longer rebuilds the whole screen ten times a second
  to move the progress, and the turning play button costs less; album covers scroll more
  smoothly.
- **Uses less battery while music plays**: the turning play button and the seek bar's wave
  move at a steady 30 frames a second instead of the screen's full rate, and with the screen
  off the phone's audio hardware plays your files where it can, so the processor can sleep
  (not while *Crossfade* is on).
- Looking for new and changed songs lists the music folder about twice as fast.
- **What Spotify told is kept for a month**, then asked for again when it's needed: Spotify's
  developer terms allow keeping its data only for a while. Settings → Online → *Keep Spotify's
  Data* sets a week, three months or for good.
- **Lyrics from LRCLIB for Spotify songs are off by default**, as Spotify's developer terms
  don't allow lyrics from another service next to its songs. Settings → Lyrics → *Lyrics From
  LRCLIB* turns them back on.

### Fixed

- Liked Songs are read again also while Spotify asks to wait before more playlist requests.
- An unreadable answer from Deezer no longer closes the app on an artist's page.
- Your songs added to a Spotify playlist and Deezer's popular songs find their Spotify version
  more often: the search leaves out a song's version and who is featured, as on the desktop.
- *Popular on Deezer* on a Spotify artist's page no longer shows the songs of another artist of
  the same name when the page is opened for the first time.

## [1.2.0] — 2026-12-10

### Added

- **Choose how a song's Chinese lyrics are read**: *Mandarin* or *Cantonese* over the lyrics
  switches a song between Pīnyīn and Jyutping, and the choice is kept for that song.

### Fixed

- The edition of an Opus file (`RELEASECOMMENT`, such as "L version") is read now.
- Looking for new and changed songs reads each file once instead of twice.
- Playlists no longer reload after every Spotify sync when no song's library copy changed.

## [1.1.0] — 2026-12-07

### Added

- **Cantonese lyrics in Jyutping**: songs whose language tag is `yue`, whose genre is Cantopop
  (also Cantonese, Hong Kong, HK-Pop) or whose lyrics are written in colloquial Cantonese have
  their Chinese romanized as Cantonese instead of Pīnyīn.
- **Take songs out of a playlist from anywhere**: *Add to Playlist…* on a playlist that has the
  song already asks whether to remove it or add it once more.
- **Copy a song's details**: *Copy All* in Details copies them all; a tap on a row copies that
  one.

### Changed

- A Japanese language tag makes kanji-only lyrics read as Japanese. Romanized lyrics already
  kept are made again once.

## [1.0.0] — 2026-12-06

The first release. Jewelcase Mobile is the phone companion of Jewelcase: your Spotify playlists
and Liked Songs played from your own music files where you have them, and through the Spotify
app where you don't, in one queue, with synced lyrics.

### Features

- **Your files and Spotify together:** Spotify songs are matched to your files by ISRC, or by
  title, artist and length, and you're asked when a match is uncertain. Your saved albums and
  followed artists sit at the end of the Library; *Save* and *Follow* change them on Spotify too.
- **Albums and artists** from your music folder, as a grid or a list, on pages coloured from the
  cover; artist pages with a picture, a short text from Wikipedia and links.
- **Search** across your library and Spotify, for songs, albums and artists, or only one kind.
- **The player:** the lyrics and the song's details beside the cover, a queue you can reorder, a
  shuffle that keeps an artist's songs apart, ReplayGain and crossfade; it shows when Spotify
  plays on another device and moves playback back to the phone.
- **Synced lyrics** from your files, `.lrc` files and LRCLIB, with a romanized line under
  Japanese, Chinese and Korean lyrics.
- **Playlists** that mix your files and Spotify songs: import and export M3U8 and XSPF, sort
  them, give them a cover; edit your Spotify playlists here, or create one on Spotify from yours.
- **Quick song actions:** swipe a song to queue it, press and hold to choose several.
- **Listening statistics:** your most played artists, albums, songs and genres by week, month,
  year or all time.
- **Sync with Jewelcase:** playlists, statistics, lyrics and your song choices kept the same on
  the phone and the computer, through a shared folder, your NAS or over USB, with each device
  switched on by you.
- **Your library from your NAS:** the pull copies your music from a NAS to the phone, and later
  only what's new or changed there.
- **Fewer requests:** what Spotify, LRCLIB, MusicBrainz, Wikipedia and Deezer answered is kept on
  the phone, and so are small copies of your covers. Settings → Online → *Kept on This Phone*
  shows the total, each kind with *Clear*, and *Clear Older Data…* for all of them.
- **Nine app icons** to choose from in Settings → Appearance.
- **Your music stays as it is:** Jewelcase Mobile never changes a music file; the pull from a NAS
  only copies whole files.
- **Install** the signed APK on Android 15 or newer.

[Unreleased]: https://github.com/sobakah/jewelcase-android/compare/1.1.0...HEAD
[1.1.0]: https://github.com/sobakah/jewelcase-android/compare/1.0.0...1.1.0
[1.0.0]: https://github.com/sobakah/jewelcase-android/releases/tag/1.0.0
