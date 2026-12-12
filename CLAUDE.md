# Jewelcase Mobile – notes for Claude Code

Jewelcase Mobile is an Android music player for the owner's Pixel 11 Pro (Android 17): Spotify
playlists and Liked Songs, played from the owner's own files where a local copy matches and
through the Spotify app (App Remote) otherwise, in one queue; synced, dual-line lyrics as in
Jewelcase. It is Jewelcase's idea on a phone, **not a port** of the desktop app (the owner's
decision). Kotlin, Jetpack Compose with Material 3 Expressive, Media3, Room; a Rust library
(UniFFI) with code copied from Jewelcase for tags, matching and lyrics. User docs:
[README.md](README.md); the design and its reasons: [DESIGN.md](DESIGN.md).

**State (2026-12-11): 1.3.0, a GitHub release with the signed APK attached. 1.0.0
(2026-12-06, with Jewelcase 1.0.0) was the first release; the pre-releases before it stay on
GitHub as an archive and aren't mentioned in the repository. 1.1.0 (2026-12-07) brought
Cantonese lyrics in Jyutping and removing a song from a playlist through *Add to Playlist…*;
1.2.0 the Mandarin/Cantonese choice over a song's lyrics (Room version 22) and a scan that
reads each file once; 1.3.0 artist pages' Popular section (Room version 23), Spotify's data
kept a month, the power review (30 fps motions, audio offload) and eighteen app icons.
Phases 0 to 5 done and tried on the phone; after them the owner's four features (statistics,
local playlists, crossfade, the desktop sync over USB) and editing Spotify playlists. No Play
Store: the app stays an APK (the owner, 2026-11-22).** Phase 0: the toolchain and three
spikes (tags through UniFFI, the PKCE login, App Remote; the App Remote spike's code is in git
history, its `EndDetector` stays for phase 3). Phase 1: the library (kept folder, incremental
scan into Room, Jewelcase's album and artist model in Rust), its screens, Settings, and the
player (Media3 service, mini and full player, queue sheet, ReplayGain, queue restore). Phase 2:
Settings → Spotify (encrypted tokens), the sync (snapshots, request counts), Jewelcase's
matching in Rust, MusicBrainz ISRCs, the Playlists tab and playlist page with badges, the
*Likely* sheet and per-song choices. Phase 3: the mixed queue (`MixedQueue`, `MixedPlayer`,
App Remote in `SpotifyRemote`), the hand-overs, the Spotify app's choices, Connect (one
`/me/player` request; scope added, so older logins *Connect Again*), the Search tab. Phase 4:
lyrics (Jewelcase's lyrics crate in `rust/src/lyrics/`, sidecars through SAF, LRCLIB with its
cache and a romanization from its other versions (`rust/src/romanization.rs`, the phone's own),
Android's ICU romanization for Korean and kana as a setting (the owner's choice), the player's
lyrics view, Settings → Lyrics). DESIGN.md §9 has what's built and what's
open.

Jewelcase's repository (`../jewelcase`) is the reference for behaviour: `CONCEPT.md` §5
(lyrics), §9.5–9.7 (Spotify playlists, matching, Soloist hand-over), and the code named in
DESIGN.md §3.2. Read it; don't change it from here. `DESIGN.md` plays the part of Jewelcase's
CONCEPT.md: the plan, with an *As built* note per section once built; spike results go there.

## The program family

<!-- This section is the same in all seven repositories. Change it in all of them or none. -->

Seven programs by the same owner, each in its own private repository `sobakah/<name>` with its own
CLAUDE.md. Other sessions work in the other repositories: change one only when the owner asks.

| Program | What it does | Works with |
|---|---|---|
| picktag | Tags and searches pictures, videos and documents (GTK 4, libadwaita) | reads keepbest's and media-optimizer's file journals; starts keepbest for *Find Duplicates* |
| keepbest | Finds duplicate pictures and videos and keeps the best copy (page in the browser) | hands its tab to media-optimizer; writes a file journal; D-Bus service for picktag |
| media-optimizer | Converts pictures, GIFs and videos to smaller formats (page in the browser) | started from keepbest; writes a file journal |
| cdport | Rips CDs, tags them and adds covers and lyrics (page in the browser) | starts lyrembed; D-Bus service for Jewelcase |
| lyrembed | Finds lyrics, embeds them in music files, romanizes them (page in the browser) | started from cdport; D-Bus service for Jewelcase |
| Jewelcase | A GNOME music player for an album library, with Spotify (GTK 4, libadwaita) | uses cdport and lyrembed; changes music files only when permitted (its pull from a NAS) |
| Jewelcase Mobile | Jewelcase's idea on Android: Spotify playlists played from your own files, synced lyrics (Compose, Material 3) | code copied from Jewelcase; changes music files only when permitted (its pull from a NAS) |

The file journal format is specified in picktag's `docs/JOURNAL_SPEC.md`. The programs with a page
share its look (libadwaita's design language): `static/base.css` and `static/icons.js` are
lyrembed's, copied unchanged into cdport, keepbest and media-optimizer; change them in lyrembed and
copy them back. Setup details of the owner's machine are in `CLAUDE.local.md` (not in git).

On image-based systems (Fedora Silverblue, Bluefin) the programs run on the host where the image
has what they need (pipx from its zipapp, or layered with `rpm-ostree`); cdport runs in a toolbox,
where cyanrip can be built, and Jewelcase comes as a Flatpak bundle on its releases. In a toolbox
or distrobox, what the host starts (app-menu entry, D-Bus service) enters the container, and what
a program opens in other apps (browser, Flatpaks, file manager) leaves it: `container.py`,
lyrembed's, copied unchanged into cdport, keepbest and media-optimizer; picktag's
`core/desktop.py`. The suites of the four make no container unless a test asks (an autouse
fixture), so they run alike in a toolbox. Each desktop program's README has a section *Fedora
Silverblue, Bluefin and other image-based systems* under its installation.

### Working rules

- **Commits**: commit finished work once its tests pass, locally, on the default branch;
  experiments stay uncommitted. **Push, tags and releases only when the owner says so**; a request
  to release includes commit, tag and push. Pushed history is never rewritten; a mistake in a
  release is fixed with a new version.
- **Commit messages**: English; a subject of at most 72 characters saying what changed; a body
  wrapped at 72 saying why and what was verified. Written directly, no draft files.
- **Before pushing**, check the diff for personal data: the owner's name, home paths, file and
  folder names or contents from the owner's libraries, details of the owner's machine. Those
  belong in `CLAUDE.local.md`.
- **Verify, don't assert.** Run the code before saying something works; say what was tested and
  what wasn't. Outside reviews have been wrong before: check each claim.
- **Every bug fix comes with a test that fails without it.**
- **Tests never touch the owner's data** (libraries, music, settings, journals, the trash), the
  network or real hardware; they use temporary folders and generated media.
- **Ask first** before installing system packages, deleting or overwriting the owner's files, or
  changing a default the owner chose.
- Stop processes by PID, never with `pkill -f`. Commands for the owner to paste are written for
  fish; examples in the docs use bash.

### Versions and releases

- Versions have three parts and tags no `v` (`1.2.0`). New features raise the minor version. A
  release of a few changes that fix bugs is a patch, also when a fix changes behaviour. The
  version lives in one place (see Releasing below).
- Every user-visible change goes under `## [Unreleased]` at the top of `CHANGELOG.md` when it is
  committed. Don't propose a release after every change: say what is waiting and suggest one when
  a feature or a few fixes have gathered.
- A release: the version raised, `## [Unreleased]` becomes `## [X.Y.Z] — YYYY-MM-DD`, the full test
  suite passes, one commit `<program> X.Y.Z: <what it brings>`, an annotated tag
  `git tag -a X.Y.Z -m "<program> X.Y.Z"`, push of the branch and the tag, then a GitHub release
  titled `<program> X.Y.Z` whose notes are that version's CHANGELOG section.
- Installed copies look for newer releases by their tags, so a tag above the current version must
  never exist. Pre-releases below 1.0.0 on GitHub are an archive; they are not mentioned in the
  repository.

### Documentation

- `README.md` is for people using the program: what it does, installing, using it, settings,
  working with the other programs, limits. Current state only.
- `CHANGELOG.md` follows Keep a Changelog, newest first: `### Added`, `### Changed`, `### Fixed`,
  bullets in the user's terms (a bold lead-in for the important ones), no internal reasons, no
  commit hashes.
- `CLAUDE.md` is for Claude sessions: the same section order in every repository. Keep a reason
  only where it stops a session from undoing a decision.
- Update README and CHANGELOG in the commit that changes the behaviour.

### Wording

British spelling (colour, behaviour, analyse); names of code, GTK, GNOME and Android stay as they
are. Program names are written as above (lower case, except Jewelcase and Jewelcase Mobile).
Terms used in all seven:

| Use | Not |
|---|---|
| folder | directory (except in code and option names) |
| the page (the program's page in the browser) | web UI, frontend, site |
| settings | options, preferences (except GNOME's *Preferences* window in the GTK apps) |
| dry run (`--dry-run`) | simulation, test run |
| the trash; *move to the trash* | recycle bin, wastebin |
| the owner (in CLAUDE.md) | the user, the maintainer, a name |
| you (in README) | the user |
| Enter, Esc, Ctrl+C | ENTER, Return, ^C |

## Layout

```
app/        the Android app (Kotlin, src/main/kotlin/io/github/sobakah/jewelcase/mobile/):
            ui/ (theme/, components/ (ItemMenu, SourceBadge, TabTopBar: the Library's and Playlists'
            bar, ConnectedChoice: the connected button groups, SheetScroll, PressScale,
            SteadyFrames: the endless motions' frames, DiscSheen: the pages' cover colours and sheen), covers/ (Coil fetcher,
            CoverThumbnails: small copies of embedded covers),
            PageNav (Navigation 3, all tabs), SongActions + SongLinks (every song's ⋮:
            Go to Album / Artist, Details, Copy Title), library/ (home, album, artist), playlists/
            (tab, playlist page, sheets), search/, player/ (mini, full, lyrics, QueueList (in the
            full player's sheet), PlayerPager (details, cover, lyrics), PlayerLayers: the growing
            player's two layers),
            settings/),
            library/ (MusicFolder: the SAF walk; Scanner; Library: folder and scans;
            ArtistPictures + Deezer + OwnArtistPictures: artists' pictures; PopularSongs: Deezer's
            popular songs and finding them on Spotify (ui/library/PopularSection: artist pages'
            Popular section); KeptData: Settings → Kept on This Phone; db/: Room),
            ui/stats/ (listening statistics; the log is playback/PlayLog, the ranking Rust's
            stats.rs),
            ui/playlists/LocalPlaylistViews + library/LocalPlaylists: playlists on the phone,
            sync/ (the desktop sync: SyncFormat, DesktopSync, RoomSync, SyncController),
            nas/ (the pull from the NAS, DESIGN.md §4.4: WebDav (OkHttp), PullPlan, Puller +
            PulledFiles, SafPullTarget, NasPull: the coordinator, PullJobService: the
            user-initiated job, NasPassword; NasSyncFolder: the sync files on the NAS),
            playback/ (PlaybackService, MixedQueue: the queue and hand-over logic, MixedPlayer
            + ExoLocal: Media3's player over it (two ExoPlayers for crossfades, Crossfade's
            rules), PlayerConnection, PlaybackStatus, ReplayGain,
            MediaIds), spotify/ (SpotifyAuth, SpotifyApi, KeystoreTokenStore, SpotifyAccount,
            SpotifySync, SpotifyPlaylists: the coordinator, SpotifyRemote: App Remote,
            EndDetector, SpotifySearch), matching/ (Matcher, Source,
            MusicBrainz + IsrcLookup), lyrics/ (SongLyrics: sidecars and LyricsFinder,
            Lrclib + SpotifyLyrics), settings/ (DataStore; AppIcons: the launcher aliases);
            src/debug/: the stand-in's network config, the name *Jewelcase Dev* and the
            icons with a badge (tools/make-app-icons.py --debug-only); app/schemas/: Room's exported schemas
            (never edit a migration);
            app/libs/ holds the Spotify App Remote .aar (not on Maven; README.md there)
            build.gradle.kts also builds the Rust part: cargoNdk<Variant> (.so files) and
            uniffiBindings (Kotlin), both into app/build/generated/, nothing committed
rust/       jewelcase-mobile-core: src/library/ mirrors Jewelcase's core/src/library/
            (tags.rs, flac.rs, grouping.rs, titles.rs, artists.rs), matching.rs and lyrics/
            (Jewelcase's lyrics crate), copied. lib.rs is the UniFFI front (read_tags,
            read_cover, build_library, album_folder, LibraryIndex, search_title, read_lyrics,
            romanized_sidecar_name, online_lyrics, romanize_cjk); cjk.rs: Japanese (kakasi) and Chinese
            (pinyin) romanization, the phone's own after lyrembed; UPSTREAM.md names the Jewelcase commit
            each copied file came from and the differences. tests/data: generated media
docs/       research notes; SYNC.md: the sync files' format (both apps)
tools/      env.sh and env.fish: the build environment (rustup's toolchain, SDK, Java 25);
            check-upstream.py: drift of the copied code and the Kotlin ports from Jewelcase;
            sign-release.sh: the release APK signed with the release key;
            make-test-media.py: generated test media (ffmpeg, mutagen);
            make-app-icons.py: the app icons from Jewelcase's discs (ImageMagick + librsvg)
gradle/     version catalogue (libs.versions.toml), wrapper
```

- Package and application ID `io.github.sobakah.jewelcase.mobile`; debug builds
  `io.github.sobakah.jewelcase.mobile.debug` (own data, can sit next to a release build; its
  signing key's SHA-1 is registered with Spotify too).
- Target: the Pixel 11 Pro, Android 17; `minSdk` 35, `targetSdk`/`compileSdk` 37.
- Repository: `sobakah/jewelcase-android` on GitHub, private like the family's (created
  2026-11-23, the owner asked).

## Commands

Every build shell first sources the environment (rustup's toolchain is not on the login PATH,
so the other projects keep Fedora's cargo; without it Gradle's Rust tasks fail):

```sh
. tools/env.sh                   # fish: source tools/env.fish
./gradlew assembleDebug          # debug APK (builds the Rust library through cargo-ndk)
./gradlew test                   # JVM unit tests (Rust through JNA, Spotify against a stand-in)
./gradlew lint ktlintCheck       # Android lint, Kotlin style (ktlintFormat fixes the style)
(cd rust && cargo test && cargo fmt --check && cargo clippy --all-targets -- -D warnings)

# The emulator (headless; the AVD is Medium_Phone_API_37.0), then the instrumented tests:
~/Android/Sdk/emulator/emulator -avd Medium_Phone_API_37.0 -no-window -no-audio -no-snapshot-save &
ANDROID_SERIAL=emulator-5554 ./gradlew connectedDebugAndroidTest
adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk

# The app against a stand-in Spotify/MusicBrainz on the host (a throwaway script in the
# scratchpad on port 8975; debug builds only, until the app stops):
adb -s emulator-5554 shell pm grant io.github.sobakah.jewelcase.mobile.debug android.permission.ACCESS_LOCAL_NETWORK
adb -s emulator-5554 shell am start -n io.github.sobakah.jewelcase.mobile.debug/io.github.sobakah.jewelcase.mobile.MainActivity --es stand_in http://10.0.2.2:8975

tools/check-upstream.py          # Jewelcase's changes to the copied code and the Kotlin ports
tools/check-upstream.py --diff   # … with the diffs; --ours FILE: a copy's own differences
tools/make-test-media.py rust/tests/data          # regenerate the test files
tools/make-test-media.py --copies 700 <scratchpad>/lib   # a library for timing scans
```

**Before committing:** the Rust line, `./gradlew assembleDebug test lint ktlintCheck`, and
`connectedDebugAndroidTest` when the app's code changed.

## Rules that must not break

- **Jewelcase Mobile never changes music files**, sidecars or covers in the music folder. It reads
  them through the Storage Access Framework. The one writer is the pull from the NAS (the
  owner, 2026-11-30): it **only copies whole files from the NAS and deletes only its own
  copies** (the record of what it wrote, and only after the user agreed); never another file
  of the music folder (DESIGN.md §4.4).
- **Ask first** also before installing SDKs and tools outside dnf (Android SDK, NDK, emulator
  images, rustup targets, Android Studio). The phone counts as the owner's machine: its
  details belong in `CLAUDE.local.md`.
- **The owner's data is the owner's**: the music, the Spotify account (its playlists change only
  by the user's edits, DESIGN.md §5.5; never from a test against the real account), and the phone. Install on the phone, run on it, read
  its `adb logcat` or play on it only when the owner says so; the emulator is the default.
- **Don't read or print secrets**: Spotify tokens, the client secret if one ever appears (PKCE
  needs none), the release keystore and its passwords. The client ID is entered in Settings and
  never committed.
- **The Spotify request allowance is the account's** and shared with the desktop Jewelcase:
  re-read playlists only on a changed `snapshot_id`, an artist's releases only as the desktop
  reads them (one page of 10 when the page opens, kept a week; the owner's choice, 2026-11-22),
  no polling the Web API for playback. A block on the phone blocks the desktop too.
- **Never edit a Room migration** once a build has run it (emulator and phone included): add a
  new one.
- **Copied Jewelcase code stays close to Jewelcase**: change it here only for the mobile
  setting, note the difference in `rust/UPSTREAM.md`, and suggest the fix to Jewelcase (for the
  owner to decide) when it's a bug there too. `tools/check-upstream.py` shows what changed in
  Jewelcase since each copy and port was checked (read only there); after reading a change,
  take it or say why not, and raise *Checked* in `rust/UPSTREAM.md`.

## Conventions

- Commits go directly on `main` (history is linear) and end with
  `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. They are authored as
  `sobakah <88095929+sobakah@users.noreply.github.com>` (the repository's git config; the global
  config has the owner's personal email, which must not appear in commits).
- **Change UI elements everywhere they appear**, unasked: the same component, shape and motion
  for the same role on every screen (source badges, row menus, sheets, the button groups).
- Material 3 Expressive throughout (DESIGN.md §7): `MaterialExpressiveTheme`, the expressive
  motion scheme, dynamic colour, the cover's scheme in the player. Check the Compose Material3
  release notes for what's stable instead of trusting memory; note uses of
  `@ExperimentalMaterial3ExpressiveApi`.
- Common symbols (play, pause, next, close, ⋮) have a content description, no tooltip. Shuffle
  and repeat name the current mode. Title case for buttons and menu items.
- Strings in `strings.xml`; no hard-coded text in composables.
- **Translations** (`values-de/strings.xml`, German complete): a commit that adds or changes a
  text also has its German; `TranslationsTest` fails while one is missing or lost a placeholder
  or plural form. German as Jewelcase's `po/de.po`: *Sie*, „…“, a no-break space before "…",
  *Titel* (song), *Liedtext*, *Warteschlange*, *Playlist*. Date patterns and units are texts too.
- **What goes wrong is a `WordedException`** (`Failures.kt`): a text for the user in the app's
  language, an English `message` for the log. Screens show `Throwable.words(context)`, never
  `message`.
- **A new language**: `values-<tag>/strings.xml`, `res/xml/locales_config.xml`, `localeFilters` in
  `app/build.gradle.kts` and `AppLanguage` (a test compares them).
- **Keep what's learnt online, and cache what's slow** (the owner, 2026-12-06, as on the
  desktop): anything that saves requests to Spotify's API (its artist allowance is the account's,
  shared with the desktop) or to free services (MusicBrainz, Wikidata, LRCLIB, Deezer), and any
  local cache that makes the app quicker, is worth doing unasked; suggest the larger ones.
  Answers that don't change are kept for good, misses and changing ones for a while; Spotify's
  only up to *Keep Spotify's Data* (default a month, as Jewelcase's `spotify-keep-days`: its
  Developer Terms forbid keeping them indefinitely; the owner, 2026-12-10); each kept
  kind gets a row in Settings → *Kept on This Phone* (`library/KeptData`, `KeptKind`). Raise
  `ROMANIZER_VERSION` when the romanization's output changes.
- Jewelcase's names for shared ideas: *Only Songs in My Library*, *Use Library File…*, *Always
  Stream From Spotify*, the lyrics source labels (*In the File*, *LRC File*, *Text File*,
  *LRCLIB*), the lyrics layouts.

## Testing

- JVM tests for logic (queue and hand-over state machine with a fake `SpotifyPlayer`, Web API
  client, scanner over a fake document tree, migrations). Rust tests copied with the code.
- Instrumented and screenshot tests on the emulator with generated media (made with FFmpeg or
  GStreamer in the scratchpad: FLAC with `ISRC`, M4A with an `xid ` atom and `©lyr`, MP3 with
  `TSRC`/`USLT`, sidecar `.lrc` files with duplicate timestamps for dual-line).
- **Spotify without the account**: the Web API client takes a base URL; tests and debug builds
  point it at a stand-in server (a throwaway Python script in the scratchpad, as Jewelcase does:
  `GET /authorize` redirecting to the app, `POST /api/token`, `GET /v1/me`, `/v1/me/playlists`,
  `/v1/playlists/<id>[/items]`, `/v1/me/tracks`, `/v1/search`, and the playlist writes changing
  its playlists as Spotify does; Deezer's `/search/artist` and `/artist/<id>/albums`). The JVM
  tests' `FakeSpotify` takes the writes too. A client ID must have 32 hex digits to be taken. From
  the emulator the host is `10.0.2.2`. App Remote can't be faked: real tests on the phone
  only with the owner.
- **The pull from the NAS**: JVM tests against `DavStandIn` (a WebDAV server over a temporary
  folder, the JDK's HttpServer; HTTPS with `src/test/resources/nas/`'s test authority). End to
  end on the emulator: `rclone serve webdav <scratch>/nas --addr 127.0.0.1:<port> --cert … --key
  … --htpasswd … --dir-cache-time 1s` on the host with a scratch authority for `IP:10.0.2.2`
  (a `Music` and a `jewelcase-sync` folder, generated FLACs), the authority pushed to
  `/sdcard/Android/data/<package>/files/`, then the debug hook `am start … --es nas_address
  https://10.0.2.2:<port> --es nas_user … --es nas_password … --es nas_certificate ca.crt`
  (no dialog to type into), the music folder chosen in the picker, Settings → NAS. Never the
  owner's NAS or library.
- Accessibility: `AccessibilityTest` (Google's Accessibility Test Framework through Compose)
  fails on unnamed controls, small touch targets and low contrast; new screens reachable
  without data belong in it.
- Screenshots of the emulator: `adb -s emulator-5554 exec-out screencap -p > <scratchpad>/x.png`.

## Releasing

The version lives in `app/build.gradle.kts` (`appVersion`; `versionCode` derived from it:
1.2.3 → 10203). Releases are GitHub releases with the signed APK attached (1.0.0,
2026-12-06, the first; 1.3.0, 2026-12-11, the latest). The steps, after the family's
(Versions and releases above):

**Offer a code review at every release** (the owner, 2026-12-11): when a release is coming
(asked for, or suggested because changes have gathered), offer the owner a review of what
changed since the last release's tag; it runs when the owner says so, and its fixes go in
before the release commit.

1. `appVersion` raised; `## [Unreleased]` in CHANGELOG.md becomes `## [X.Y.Z] — YYYY-MM-DD`
   (a fresh empty `## [Unreleased]` above it).
2. The checks under Commands (*Before committing*), `connectedDebugAndroidTest` included; one
   commit `Jewelcase Mobile X.Y.Z: <what it brings>`.
3. `tools/sign-release.sh`: R8, zipalign, signed with the release key (the password from the
   keyring, never printed); it prints the certificate, which must be the release key's SHA-256
   (`CLAUDE.local.md`), and writes `app/build/outputs/apk/release/jewelcase-mobile-X.Y.Z.apk`.
4. The owner's rule: the release build goes on the phone (`adb -s <serial> install -r --user 0`)
   to try before it's published.
5. `git tag -a X.Y.Z -m "Jewelcase Mobile X.Y.Z"`, `git push origin main X.Y.Z`, then
   `gh release create X.Y.Z --latest --title "Jewelcase Mobile X.Y.Z" --notes-file <that
   version's CHANGELOG section> <the APK>`.

What's known about the release build (DESIGN.md §10, *As built*): R8 for arm64 only;
`-PreleaseOnEmulator` adds x86_64 for a run on the emulator (sign that copy with the debug key,
by hand, and don't hand it out). **Signing** is `tools/sign-release.sh`, not a Gradle
`signingConfig`: its password would land in Gradle's configuration cache. The key, its keyring
entry and fingerprints: `CLAUDE.local.md`. The key's SHA-1 is in Spotify's dashboard
(2026-11-23). The release build's package is `io.github.sobakah.jewelcase.mobile`: its own data,
apart from the debug build's. A build signed with another key can't update it (uninstall
first; the sync brings back choices, ISRCs, lyrics, plays and playlists). Its launcher name is
*Jewelcase*; debug builds are *Jewelcase Dev* with a badge on the icon.

## Gotchas

- **Spotify Development Mode (Feb/Mar 2026)**: Premium needed; `/playlists/{id}/items` only for
  owned or collaborative playlists (others: names only, 403 for items); `/search` at most 10
  results and no `market=from_token`; batch endpoints and top tracks gone; `external_ids.isrc`
  restored in March. Details: DESIGN.md §5.1, and Jewelcase's CONCEPT.md §9.1.
- The Spotify Android SDK (App Remote, auth) comes as `.aar` files from the `spotify/android-sdk`
  GitHub releases, not from Maven; keep it in `app/libs/` with its version noted.
- Fedora's `rust` package has no Android targets: the Rust part builds with rustup's toolchain
  (`rust/rust-toolchain.toml`: stable, both Android targets), set up apart from Fedora's rust
  (`tools/env.sh`; details in `CLAUDE.local.md`). Don't add rustup's cargo to the login PATH.
- Fedora's default Java is 27; Gradle and the Android Gradle Plugin may not run on it.
  `tools/env.sh` sets `JAVA_HOME` to Java 25; check the AGP compatibility table.
- **compileSdk is 37.2** (`compileSdk { version = release(37) { minorApiLevel = 2 } }`):
  Compose 1.13 refuses 37.0. A newer Compose BOM may ask for a newer minor platform: the
  owner installs it in Android Studio (SDK Manager).
- In the version catalogue a name that is a prefix of another (`ktlint`, `ktlint-gradle`)
  turns into a group, and `libs.versions.ktlint` stops being a value: hence `ktlintPlugin`.
- UniFFI: an error variant's field can't be called `message` (the Kotlin exception has one).
  Bindings are generated from a host build (library mode); the Android `.so` files are built
  separately by cargo-ndk, for arm64-v8a and (debug) x86_64.
- The Rust dependencies are optimized in debug builds too (`rust/Cargo.toml`): lofty
  unoptimized more than doubles the scan.
- **Spotify dashboard**: App Remote fails with `UserNotAuthorizedException` ("Explicit user
  authorization is required") and shows no consent screen when the Android package or its
  SHA-1 is missing or wrong; the dashboard didn't save the package entry at first. Check there
  before suspecting the code. The App Remote SDK (0.8.0, `app/libs/`) is from 2023, unmaintained.
- **ktlint (android_studio style) removes trailing commas** and reformats long calls: after
  `ktlintFormat`, re-read a file before editing it by exact text.
- **The emulator can crash at boot** in its virtual camera scene: start it with `-camera-back none
  -camera-front none`.
- **The instrumented tests look for English texts**: with the app's language set to another one on
  the emulator they fail. Uninstalling the app resets it.
- **`connectedDebugAndroidTest` uninstalls the app** when it ends: the emulator's folder
  choice and database are gone afterwards (choose the folder again).
- **The phone has a Private Space** (a second Android user): `adb install` without `--user 0`
  installs into it too, unseen, and a copy left there blocks installing a build signed with
  another key (`INSTALL_FAILED_UPDATE_INCOMPATIBLE` after the owner uninstalled it). Install on
  the phone with `adb -s <serial> install --user 0`.
- **The phone may be connected too**: give every adb and Gradle device command a serial
  (`adb -s emulator-5554`, `ANDROID_SERIAL=emulator-5554`), or it may run on the phone.
- kotlinx-serialization-core is named in the catalogue: the libraries bring 1.7.3, and
  room-testing (the migration test) fails with `AbstractMethodError` below 1.8.1.
- JVM unit tests call the Rust library built for the host through JNA's jar
  (`jna.library.path` is set by the build); the UniFFI records have no default arguments.
- Check Gradle's exit status before committing, not filtered output (a commit once went in
  over a failed instrumented test).
- **Android 17 blocks an app's traffic to private addresses** (10.0.2.2, the emulator's host)
  without `ACCESS_LOCAL_NETWORK`: debug builds declare it (`src/debug/`), grant it with
  `pm grant` after every install. Without it requests time out ("failed to connect … after
  15000ms") while Chrome, which has it, reaches the stand-in fine. Android 17 also blocks the
  network for apps in the background (`APP_BACKGROUND` in `dumpsys netpolicy`).
- **Check the stand-in is set before tapping Connect**: the `stand_in` extra lasts until the
  app's process ends (an install restarts it); without it Connect opens Spotify's real login
  page. `JcSpotify` logs "using the stand-in server". A fresh emulator's Chrome shows its
  first-run screen before the Custom Tab.
- **The play position is its own flow** (`PlayerConnection.position`), not part of `State`:
  read it inside lambdas or small composables (the mini player's line, `SeekBar`, the lyrics'
  `derivedStateOf`). In `State` its 100 ms ticks composed the whole app again (DESIGN.md §9,
  the performance review).
- **Endless motions use `steadyFrames`** (`ui/components/SteadyFrames.kt`): about 30 frames a
  second on `FrameGrid`, the grid the position's ticks wake on too. A motion at every refresh
  draws the whole window 60 to 120 times a second and was most of the battery the app used
  with the screen on (DESIGN.md §9, the power review). Both wake by `SystemClock.uptimeMillis`,
  not the frame's time, or they drift apart into separate frames.
- **Shuffle reorders the queue** (`MixedQueue`): Media3's `SimpleBasePlayer` has no shuffle
  order, its timeline is the list. The list is always the play order; turning shuffle off
  restores the order (not across a restart). `MixedPlayer` and the service are `@UnstableApi`.
- The emulator has no Spotify app: Spotify songs stop there with "The Spotify app isn't
  installed." App Remote's paths are tested with fakes (`MixedQueueTest`, `MixedPlayerTest`).
- **App Remote's `.aar` brings R8 rules that fall short**: they miss two classes (its unused
  Jackson mapper, an annotation), and they keep `ReleaseSpotifyLocator`'s name but not its
  constructor, which App Remote loads by reflection: release builds said "The Spotify app
  isn't installed" (seen on the phone, 2026-11-23). `app/proguard-rules.pro` fixes both;
  `checkReleaseR8Seeds` fails `assembleRelease` when R8 drops the locator again. Gson's types
  are kept by the `.aar`'s rules (`com.spotify.protocol.types`).
- **WebDAV needs OkHttp**: Android's HttpURLConnection refuses `PROPFIND` and `MOVE`. OkHttp is
  named in the catalogue at the version Coil's network module brings.
- **Android's XML parser isn't the JDK's**: it lacks `disallow-doctype-decl` and threw, which
  crashed the app at the first check (JVM tests can't see it: `WebDavParserTest` is
  instrumented). It reads no external entities anyway.
- **rclone serves directory listings from a 5-minute cache** (`serve webdav`'s VFS): files
  changed or deleted on the NAS stay listed as they were. The NAS's compose file passes
  `--dir-cache-time 1s`; a stand-in without it shows stale plans.
- **HTTP dates sent to a server use the fixed form** (`WebDav.httpDate`, "Thu, 03 Dec"):
  `DateTimeFormatter.RFC_1123_DATE_TIME` writes "Thu, 3 Dec", which Go's servers (rclone)
  don't parse, so `If-Range` never matched from the 1st to the 9th. The stand-in compares in
  its own format; don't make it call the client's.
- **The phone's logcat holds about a minute** (256 KiB main buffer): a playback problem the
  owner reports later is gone from it. Ask the owner to raise *Logger buffer sizes* in the
  developer options, or read the log right after it happens.
- R128 gain tags are ignored when ReplayGain tags exist (some of the owner's cyanrip rips have
  R128 tags 10 dB too high). Some M4A files stop decoding partway on the desktop too: check the
  file before calling it a bug here.

## Open items

- **Tried on the phone by the owner (2026-12-11)**, so no longer open: the code review's fixes
  to editing Spotify playlists (ee3c2f7) and to *Save* / *Follow* (f124761), the spread
  shuffle, the opt-in sync both ways after updating the phone and the desktop, the landscape
  player, a Spotify song's details in the player, the light theme, the romanization of the
  owner's Japanese and Chinese songs, and the pull from the NAS against the owner's NAS.
- The pull from the NAS (DESIGN.md §4.4) came with 1.0.0. Open: it runs only when started (no
  automatic pull on home Wi-Fi); a pull Android stops midway is tested on the JVM only. The
  family block's table still says Jewelcase Mobile "never writes music files": it's the same
  in all seven repositories, so it changes there all at once, when the owner says so.
- App Remote connecting again when its connection drops (2026-11-26) is a guess at why
  playback stopped: when a stop happens again, read `JcAppRemote` in logcat at once (with the
  owner's go-ahead). The *Connect Again* toast for older logins hasn't been seen.
- The spread shuffle is in Jewelcase too (7b12023, `core/src/spread.rs`): change both together.
- The Popular section and the power changes (1.3.0) were tried on the phone by the owner
  (2026-12-11, the debug build at f64df29: "everything seems to work fine"). Open: the long
  battery test, an hour played with the screen off before and after audio offload
  (DESIGN.md §9, the power review); whether offload is used shows as "audio offload on" under
  `JcPlayback`.
- **The copied Rust code stays copied for now** (the owner, 2026-11-23): no shared crate
  (DESIGN.md §3.2, §11). A fix to copied code is made in both repositories and noted in
  `rust/UPSTREAM.md`, as CLAUDE.md's rules say.
- TalkBack isn't a priority (the owner, 2026-11-23: no accessibility needs, no public release
  planned); not tried speaking.
- Later (DESIGN.md §11): Android Auto (before the widget, which isn't needed for now; the
  owner, 2026-11-23), new releases of followed artists (low priority), more for local
  playlists.
- Not measured: the gaps at the Spotify hand-overs in milliseconds (they sound clean).
- DESIGN.md §12: all questions answered; risks that stay are App Remote (an unmaintained SDK
  a Spotify update could break) and the request allowance shared with the desktop.
