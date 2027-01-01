# Jewelcase Mobile – notes for Claude Code

Jewelcase Mobile is an Android music player: Spotify playlists played from your own files where a
copy matches and through the Spotify app otherwise, in one queue, with synced lyrics. It follows
Jewelcase's idea and is **not a port** of it (the owner's decision). Kotlin, Jetpack Compose with
Material 3 Expressive, Media3, Room, and a Rust library (UniFFI) with code copied from Jewelcase.
User docs: [README.md](README.md); how it works and why: [DESIGN.md](DESIGN.md); the sync files'
format: [docs/SYNC.md](docs/SYNC.md).

Jewelcase's repository (`../jewelcase`) is the reference for behaviour the two share: read its
`CONCEPT.md` and code, don't change them from here.

## The program family

<!-- This section is the same in all seven repositories. Change it in all of them or none. -->

Seven programs by the same owner, each in its own repository `sobakah/<name>` with its own CLAUDE.md:
picktag's is private, the others are public. Other sessions work in the other repositories: change one only when the owner asks.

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
  How commits are cut, and how long a body is: [docs/COMMITS.md](docs/COMMITS.md); read it before
  committing.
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
  never exist. Pre-releases below 1.0.0 on GitHub are drafts, which only the owner sees; they are
  not mentioned in the repository.

### Documentation

- `README.md` is for people using the program: what it does, installing, using it, settings,
  working with the other programs, limits. Current state only.
- `CHANGELOG.md` follows Keep a Changelog, newest first: `### Added`, `### Changed`, `### Fixed`,
  bullets in the user's terms (a bold lead-in for the important ones), no internal reasons, no
  commit hashes.
- `CLAUDE.md` is for Claude sessions: the same section order in every repository. Keep a reason
  only where it stops a session from undoing a decision.
- Update README and CHANGELOG in the commit that changes the behaviour.
- Before changing or reworking a document, read [docs/DOCUMENTATION.md](docs/DOCUMENTATION.md):
  what belongs where, length, how to check each claim against the program.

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
app/        the Android app; Kotlin in src/main/kotlin/io/github/sobakah/jewelcase/mobile/:
  ui/         screens by tab (library/, playlists/, search/, spotify/, stats/, settings/), player/,
              components/ (shared pieces: CoverPageParts, Dialogs, sheets, menus), covers/ (Coil),
              theme/; PageNav (all tabs' pages), SongSheet (every song's ⋮, selecting), SongLinks
              (Go to Album / Artist)
  playback/   PlaybackService, MixedPlayer + MixedQueue (the queue and changing over), Crossfade,
              ReplayGain, SpreadShuffle, PlayLog, PlayerConnection (the UI's side)
  spotify/    login, SpotifyApi, SpotifySync, SpotifyEdits (the outbox), LinkedPlaylists,
              SpotifyShelves (saved albums, followed artists), SpotifyRemote + EndDetector
  library/    scan, db/ (Room), pictures, ArtistAbout, PopularSongs, LocalPlaylists, KeptData
  matching/   Matcher, Source (where a song plays from), MusicBrainz
  lyrics/     SongLyrics, Lrclib, AutoRomanization
  nas/        the pull from a NAS; sync/: the sync with Jewelcase; settings/: DataStore, AppIcons,
              AppLanguage; updates/: the app's own new releases;
              Failures.kt: errors in the app's language; Http.kt: asking services without a login
app/src/sharedTest/  what the JVM's and the device's tests both use
app/src/debug/    debug builds: stand-in servers, the name Jewelcase Dev, icons with a badge
app/schemas/      Room's exported schemas
app/libs/         Spotify's App Remote (.aar, not on Maven; README.md there)
rust/       jewelcase-mobile-core: lib.rs (what Kotlin calls), copies of Jewelcase's library/,
            matching.rs, lyrics/ and stats.rs, the phone's own romanization (cjk.rs, jyutping.rs,
            romanization.rs, transliterate.rs); UPSTREAM.md: where the copies come from
docs/       SYNC.md; DOCUMENTATION.md: how to write and rework documentation
            COMMITS.md: how to write commits; for-jewelcase/: fixes from here Jewelcase needs too
tools/      env.sh / env.fish (build environment), check-upstream.py, make-test-media.py,
            make-app-icons.py, sign-release.sh
gradle/     libs.versions.toml: all versions
```

- The build makes the Rust library (cargo-ndk) and its Kotlin bindings into `app/build/generated/`;
  nothing generated is committed.
- Application ID `io.github.sobakah.jewelcase.mobile`; debug builds end in `.debug` (*Jewelcase
  Dev*, own data, installs next to a release).
- Repository: `sobakah/jewelcase-android`, public.

## Commands

Every build shell first sources the environment; without it Gradle's Rust tasks fail:

```sh
. tools/env.sh                   # fish: source tools/env.fish
./gradlew assembleDebug          # debug APK, with the Rust library
./gradlew test                   # JVM unit tests (they load rust/target/debug's library:
                                 # after a clean, cargo build in rust/ first)
./gradlew lint ktlintCheck       # Android lint, Kotlin style (ktlintFormat fixes the style)
(cd rust && cargo test && cargo fmt --check && cargo clippy --all-targets -- -D warnings)

# The emulator without a window, then the instrumented tests:
~/Android/Sdk/emulator/emulator -avd Medium_Phone_API_37.0 -no-window -no-audio \
    -no-snapshot-save -camera-back none -camera-front none &
ANDROID_SERIAL=emulator-5554 ./gradlew connectedDebugAndroidTest
adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk

tools/check-upstream.py          # Jewelcase's changes to the copied code and the Kotlin ports
tools/check-upstream.py --diff   # … with the diffs; --ours FILE: a copy's own differences
tools/make-test-media.py rust/tests/data                 # the generated test files
tools/make-test-media.py --copies 700 <scratchpad>/lib   # a library for timing scans
```

**Before committing:** the Rust line, `./gradlew assembleDebug test lint ktlintCheck`, and
`connectedDebugAndroidTest` when the app's code changed. Check Gradle's exit status, not filtered
output.

**Logs:** tags `JcSpotify` (requests by kind), `JcAppRemote`, `JcPlayback`, `JcLibrary`, `JcSync`,
`JcNasPull`, `JcUpdates`.

## Rules that must not break

- **Jewelcase Mobile never changes music files**, sidecars or covers in the music folder. The one
  writer is the pull from the NAS (the owner's decision): it **only copies whole files from the NAS,
  replaces a file that isn't its own unchanged copy only after the user agreed, and deletes only
  its own copies**, also after the user agreed (DESIGN.md §4.4).
- **The owner's data is the owner's**: the music, the Spotify account, the phone. Never test
  against the real account. Install on the phone, run on it, read its `adb logcat` or play on it
  only when the owner says so; the emulator is the default.
- **Ask first** also before installing SDKs and tools outside dnf (Android SDK, NDK, emulator
  images, rustup targets). Details of the owner's phone belong in `CLAUDE.local.md`.
- **Don't read or print secrets**: Spotify tokens, the NAS's password, the release keystore and its
  passwords. The client ID is entered in Settings and never committed.
- **The Spotify request allowance is the account's** and shared with the desktop: a block on the
  phone blocks the desktop too. No polling; read playlists again only when their snapshot changed,
  and an artist's releases a page at a time (DESIGN.md §5.1, §5.3).
- **Never edit a Room migration** once a build has run it, on the emulator or the phone: add a new
  one.
- **Copied Jewelcase code stays close to Jewelcase** (no shared crate: the owner's decision). Change
  it only for what Android needs, and note the difference in `rust/UPSTREAM.md`. If it's a bug in
  Jewelcase too, suggest the fix there. After reading a change that `check-upstream.py` reports, take
  it or say why not, and raise *Checked*. The shuffle (`SpreadShuffle`, Jewelcase's `spread.rs`)
  changes in both together.

## Conventions

- Commits go directly on `main` (history is linear) and end with
  `Co-Authored-By: Claude <model> <noreply@anthropic.com>`, naming the model that did the work.
  They are authored as `sobakah <88095929+sobakah@users.noreply.github.com>` (the repository's
  git config): the owner's name and personal email must not appear in commits.
- **Change UI elements everywhere they appear**, unasked: the same component, shape and motion for
  the same role on every screen (source badges, row menus, sheets, button groups).
- Material 3 Expressive throughout (DESIGN.md §7.1). Check the Compose Material3 release notes for
  what's stable instead of trusting memory.
- Common symbols (play, pause, next, close, ⋮) have a content description, no tooltip. Shuffle and
  repeat name the current mode. Title case for buttons and menu items.
- **Names for shared ideas are Jewelcase's**: *Only Songs in My Library*, *Use Library File…*,
  *Always Stream From Spotify*, the labels of lyrics sources and layouts.
- Strings in `strings.xml`; no hard-coded text in composables.
- **Translations** (`values-de/strings.xml`, German complete): a commit that adds or changes a
  text also has its German; `TranslationsTest` fails while one is missing or lost a placeholder
  or plural form. German as Jewelcase's `po/de.po`: *du* (the owner's choice), „…“, a no-break space before "…",
  *Titel* (song), *Liedtext*, *Warteschlange*, *Playlist*. Date patterns and units are texts too.
- **Descriptions in Settings are short and plain** (the owner's wish): one sentence, two at most, on
  what the setting does for you. No internals, no list of exceptions; those belong in README.
- **What goes wrong is a `WordedException`** (`Failures.kt`): a text for the user in the app's
  language, an English `message` for the log. Screens show `Throwable.words(context)`, never
  `message`.
- **A new language**: `values-<tag>/strings.xml`, `res/xml/locales_config.xml`, `localeFilters` in
  `app/build.gradle.kts` and `AppLanguage` (a test compares them).
- **Keep what's learnt online, and cache what's slow** (the owner's wish): anything that saves
  requests or makes the app quicker is worth doing unasked; suggest the larger ones. Each kept kind
  gets a row in *Kept on This Phone* (`KeptKind`). Spotify's answers go after *Keep Spotify's Data*
  (a month), as its terms ask.
- **An endless motion uses `steadyFrames`**, and the play position is read only inside lambdas or
  small composables (DESIGN.md §9).

## Testing

- **JVM tests** for logic: the queue with fake players, the Web API against `FakeSpotify`, the
  scanner over a fake folder, the pull against `DavStandIn`. They call the Rust library, built for
  the computer, through JNA.
- **Instrumented tests** on the emulator for Room, migrations and screens. They look for English
  texts: with another language chosen for the app they fail. `connectedDebugAndroidTest` uninstalls
  the app when it ends, so the folder choice and database are gone afterwards.
- **Media is generated** (`tools/make-test-media.py`), never the owner's.
- `AccessibilityTest` fails on unnamed controls, small touch targets and low contrast. New screens
  that can be reached without data belong in it.
- **Screenshots**: `adb -s emulator-5554 exec-out screencap -p > <scratchpad>/x.png`. `input swipe`
  sends too few moves for a fling.

**Spotify without the account**: a debug build talks to a stand-in, a throwaway Python script in the
scratchpad (from the emulator the computer is `10.0.2.2`):

```sh
adb -s emulator-5554 shell pm grant io.github.sobakah.jewelcase.mobile.debug android.permission.ACCESS_LOCAL_NETWORK
adb -s emulator-5554 shell am start -n io.github.sobakah.jewelcase.mobile.debug/io.github.sobakah.jewelcase.mobile.MainActivity --es stand_in http://10.0.2.2:8975
```

- It answers `GET /authorize` with a redirect to the app, `POST /api/token`, `/v1/me`,
  `/v1/me/playlists`, `/v1/playlists/<id>[/items]`, `/v1/me/tracks`, `/v1/search`, the writes to
  playlists, and Deezer's `/search/artist` and `/artist/<id>/albums`. The client ID must have 32 hex
  digits.
- **Check that it's set before tapping Connect**: it lasts until the app's process ends, and without
  it Connect opens Spotify's real login. `JcSpotify` logs "using the stand-in server".
- The permission is gone after each install. Without it requests time out.
- The emulator has no Spotify app, so Spotify songs stop there. App Remote is tested with fakes
  (`MixedQueueTest`, `MixedPlayerTest`), and for real only on the phone with the owner.

**Updates**, end to end: the same stand-in answers `/repos/sobakah/jewelcase-android/releases/latest`
(GitHub's JSON, its asset's `url` at `10.0.2.2` too) and serves a debug APK built with a higher
`appVersion`. Without a stand-in a debug build doesn't look for updates.

**The pull from the NAS**, end to end on the emulator, never against the owner's NAS:

1. On the computer, `rclone serve webdav <scratch>/nas --addr 127.0.0.1:<port> --cert … --key …
   --htpasswd … --dir-cache-time 1s`, with a certificate for `IP:10.0.2.2` from a scratch authority.
   The folder holds `Music` and `jewelcase-sync`.
2. The authority's certificate goes to `/sdcard/Android/data/<package>/files/`.
3. `am start … --es nas_address https://10.0.2.2:<port> --es nas_user … --es nas_password …
   --es nas_certificate ca.crt` sets the server.
4. Choose the music folder in the picker, then use Settings → NAS.

## Releasing

**Offer a code review at every release** (the owner's wish): when a release is coming, offer the
owner a review of what changed since the last release's tag; it runs when the owner says so, and its
fixes go in before the release commit.

The version is `appVersion` in `app/build.gradle.kts`; `versionCode` follows from it.

1. Raise `appVersion`. In `CHANGELOG.md`, `## [Unreleased]` becomes `## [X.Y.Z] — YYYY-MM-DD` with a
   new empty `## [Unreleased]` above it.
2. Run all checks, `connectedDebugAndroidTest` included. Commit `Jewelcase Mobile X.Y.Z: <what it
   brings>`.
3. `tools/sign-release.sh` builds and signs
   `app/build/outputs/apk/release/jewelcase-mobile-X.Y.Z.apk`. The certificate it prints must be the
   release key's (`CLAUDE.local.md`).
4. The release build goes on the phone before it's published (the owner's rule):
   `adb -s <serial> install -r --user 0 <APK>`.
5. `git tag -a X.Y.Z -m "Jewelcase Mobile X.Y.Z"`, `git push origin main X.Y.Z`, then
   `gh release create X.Y.Z --latest --title "Jewelcase Mobile X.Y.Z" --notes-file <the version's
   CHANGELOG section> <the APK>`.

- Installed copies take the release marked *Latest* and its first `.apk`, and show its notes as plain
  text. A release without the APK isn't offered.
- The signing isn't in Gradle, because the password would land in its configuration cache.
- A build signed with another key can't update the app: uninstall first. The sync brings back
  choices, lyrics, plays and playlists.
- `-PreleaseOnEmulator` adds x86_64 to try a release build on the emulator. Sign that copy with the
  debug key and don't hand it out.

## Gotchas

**Database**

- **Names are compared with `lower(a) = lower(b)`, not `COLLATE NOCASE`**: NOCASE ignores case
  only for A to Z ("BJÖRK" ≠ "Björk"); Android's `lower()` covers every letter, as Jewelcase's
  `ulower` does. Android's `COLLATE LOCALIZED` also ignores accents ("Bjork" = "Björk").

**Emulator and phone**

- **The phone may be connected too**: give every adb and Gradle device command a serial
  (`adb -s emulator-5554`, `ANDROID_SERIAL=emulator-5554`), or it may run on the phone.
- The emulator can crash at boot in its virtual camera scene; that's why it's started without
  cameras.
- **The phone has a Private Space** (a second Android user): without `--user 0`, `adb install`
  installs there too, unseen, and that copy later blocks a build signed with another key
  (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`).
- The phone's log holds about a minute. Read it right after a problem, or ask the owner to raise
  *Logger buffer sizes* in the developer options.
- Android 17 blocks the network for apps in the background.

**Building**

- Fedora's `rust` has no Android targets and its default Java may be too new for Gradle:
  `tools/env.sh` sets rustup's toolchain and Java 25. Don't add rustup's cargo to the login PATH.
- `compileSdk` is 37.2, because Compose refuses 37.0. A newer Compose may ask for a newer platform;
  the owner installs it in Android Studio.
- In the version catalogue, a name that is the beginning of another (`ktlint`, `ktlint-gradle`) turns
  into a group and stops being a value: hence `ktlintPlugin`.
- kotlinx-serialization-core is named in the catalogue because room-testing fails with
  `AbstractMethodError` below 1.8.1.
- `ktlintFormat` removes trailing commas and reformats long calls: read a file again before editing
  it by exact text.
- UniFFI: an error variant can't have a field called `message`, and its records have no default
  arguments.
- **App Remote's own R8 rules fall short**: without `app/proguard-rules.pro`, release builds say "The
  Spotify app isn't installed". `checkReleaseR8Seeds` fails `assembleRelease` if that comes back.
- JSON is read with `org.json`, without reflection, so R8 can't break it. Keep it that way.

**Spotify**

- Development Mode's limits: DESIGN.md §5.1 and Jewelcase's CONCEPT.md §9.1.
- **App Remote fails with `UserNotAuthorizedException`** and shows no consent screen when the package
  or its SHA-1 is missing in Spotify's dashboard. Check there before suspecting the code; the
  dashboard has failed to save the entry before.

**The app**

- `MixedQueue`'s list is always the play order: shuffle reorders it (DESIGN.md §6.3).
- WebDAV needs OkHttp: Android's `HttpURLConnection` refuses `PROPFIND` and `MOVE`.
- Android's XML parser isn't the JDK's and lacks `disallow-doctype-decl`. JVM tests don't show such
  differences, so `WebDavParserTest` is instrumented.
- HTTP dates are written with `WebDav.httpDate`: `RFC_1123_DATE_TIME` writes "Thu, 3 Dec", which Go's
  servers (rclone) don't read, and downloads then start over.
- rclone lists folders from a cache of five minutes unless it has `--dir-cache-time 1s`.
- Some M4A files stop decoding partway on the desktop too: check the file before calling it a bug
  here.

## Open items

- App Remote connecting again after a lost connection (`ReconnectRule`) is a guess at why playback
  sometimes stopped. When it happens again, read `JcAppRemote` in the log at once, with the owner's
  go-ahead.
- Not measured: the battery's use over an hour with the screen off, with and without audio offload
  (`JcPlayback` logs "audio offload on"); the gaps when changing between files and Spotify.
- Not tested on a device: a pull that Android stops midway (only on the JVM).
- TalkBack isn't a priority (the owner's decision), and hasn't been tried speaking.
- Ideas: DESIGN.md §11. What to do if App Remote stops working: §12.
