# Root causes still to fix

Work orders for a Claude session in this repository. A review on 2027-01-01 looked for commits that work around a problem instead of fixing its cause. Delete a section in the commit that settles it, and this file with the last one.

**All of this was found by reading the code.** Nothing was reproduced, and no tests were run. For each section, check that the code is still as described, show the problem with a failing test, and agree the plan with the owner before building. Most commits here are by other models and weren't reviewed.

Section 2 can be done at once. Section 1 goes together with Jewelcase.

## 1. The artists of a play are stored as one text and guessed apart again

- **Cause:** `PlayLog.entry` gets a streamed song's artists as a list (`Extras.ARTISTS`) and stores them joined with ", " in `PlayLogEntity.artist`. The statistics split the text again and ask `StatsDao.artistNames` which names stay whole ("Earth, Wind & Fire").
- **Worked around in:**
  - 15d1675 and e6288ac keep the names of Spotify's artists when its data is cleared or the account is disconnected, only for that guess.
  - 831b894 and bc767a2 repair what the names left behind broke: pictures that were never looked for, and namesakes that hid an artist.
- **Proposed fix:** `PlayLogEntity` gets the list of artists, as `RecentlyPlayedEntity` has it, with a Room migration. The statistics use the list and split only where there is none.
- **Library songs:** `tags.rs` reads only the first ARTIST value (section 2). Keep the separate values here too instead of joining them.
- **The sync file:** `plays` in `docs/SYNC.md` has only `artist` and `albumArtist`; `playlists` already has `artists` as a list. Add the same optional field to `plays`. Jewelcase's side is section 1 of its `docs/ROOT_CAUSES.md`. Agree the field before either app writes it, and check that the released versions of both ignore a field they don't know.
- **Decide with the owner:** whether old plays go on being guessed, or are split once in the update with the names known then. Only the second lets Spotify's names be cleared like its other data. Do the same in both apps.
- **Done when:** a streamed "Earth, Wind & Fire" and a streamed "Tyler, The Creator" with a guest are counted right while `spotify_artist` is empty, and so is a play from the computer.

## 2. Jewelcase's fixes that the copied code lacks

`tools/check-upstream.py` lists Jewelcase's changes since the copies were made. Many were never read here. For each: take it, or write down in `rust/UPSTREAM.md` why not, and raise *Checked*.

**Missing here, seen in the code:**

| Jewelcase | What it fixes | Here |
|---|---|---|
| f8ddc0e | brackets inside brackets, as in "(feat. (G)I-DLE)" | `library/titles.rs`, `library/artists.rs`, `matching.rs` |
| 687703e | several ARTIST, COMPOSER and release type values; only the first is read | `library/tags.rs` |

687703e joins the artists with ", ". Settle section 1 first for that part, so the list isn't lost here as well. Taking it also means reading all files once more.

**In place already:** the byte order mark of lyrics files (942724b) is handled in `SongLyrics.kt`.

**Not compared yet:**

- In the copies: 200eb98, d37d833, fe45320, 638f8b1, 9ab3bc6, 35daa89, 814f3fe, bb77847, b8756b8.
- In the ports: those the script lists, above all for `SpotifyEdits.kt`, `Crossfade.kt` and `ArtistAbout.kt`. Several of them came from here in the first place.

## 3. Is `docs/for-jewelcase` settled?

That folder holds fixes Jewelcase needed on 2026-12-23. Since then Jewelcase has commits for at least points 1, 5, 6 and 9 (55cae64, 942724b, 0643705, bb77847). Compare the other points. Its README says to delete the folder when all are settled; `CLAUDE.md` and `rust/UPSTREAM.md` name it.
