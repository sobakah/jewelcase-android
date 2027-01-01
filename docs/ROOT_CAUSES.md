# Root causes still to fix

Work orders for a Claude session in this repository. A review on 2027-01-01 looked for commits that work around a problem instead of fixing its cause. Delete a section in the commit that settles it, and this file with the last one.

**All of this was found by reading the code.** Nothing was reproduced, and no tests were run. For each section, check that the code is still as described, show the problem with a failing test, and agree the plan with the owner before building. Most commits here are by other models and weren't reviewed.

## 2. Jewelcase's fixes that the copied code lacks

`tools/check-upstream.py` lists Jewelcase's changes since the copies were made. Many were never read here. For each: take it, or write down in `rust/UPSTREAM.md` why not, and raise *Checked*.

**Missing here, seen in the code:**

| Jewelcase | What it fixes | Here |
|---|---|---|
| f8ddc0e | brackets inside brackets, as in "(feat. (G)I-DLE)" | `library/titles.rs`, `library/artists.rs`, `matching.rs` |
| 687703e | several ARTIST, COMPOSER and release type values; only the first is read | `library/tags.rs` |

**In place already:** the byte order mark of lyrics files (942724b) is handled in `SongLyrics.kt`.

**Not compared yet:**

- In the copies: 200eb98, d37d833, fe45320, 638f8b1, 9ab3bc6, 35daa89, 814f3fe, bb77847, b8756b8.
- In the ports: those the script lists, above all for `SpotifyEdits.kt`, `Crossfade.kt` and `ArtistAbout.kt`. Several of them came from here in the first place.

## 3. Is `docs/for-jewelcase` settled?

That folder holds fixes Jewelcase needed on 2026-12-23. Since then Jewelcase has commits for at least points 1, 5, 6 and 9 (55cae64, 942724b, 0643705, bb77847). Compare the other points. Its README says to delete the folder when all are settled; `CLAUDE.md` and `rust/UPSTREAM.md` name it.
