# Research behind DESIGN.md (2026-11-22)

What was looked up while planning, and where. Re-check anything here before relying on it;
the sources are secondary unless marked official.

## Spotify (official)

- Blog, 2026-02-06: *Update on Developer Access and Platform Security*:
  https://developer.spotify.com/blog/2026-02-06-update-on-developer-access-and-platform-security
- February 2026 changes: https://developer.spotify.com/documentation/web-api/references/changes/february-2026
- February 2026 migration guide: https://developer.spotify.com/documentation/web-api/tutorials/february-2026-migration-guide
- March 2026 changes (`external_ids` restored): https://developer.spotify.com/documentation/web-api/references/changes/march-2026
- Not read: the May and July 2026 changelogs, linked from the same sidebar. Read them first.

Summary as read:
- Playlists: `/playlists/{id}/tracks` → `/playlists/{id}/items` (GET, POST, DELETE, PUT); the
  response's `track` → `item`; items only for playlists the user owns or collaborates on.
  `GET /users/{id}/playlists` removed; `/me/playlists` stays.
- Library: `GET /me/tracks` and `GET /me/albums` stay; saving moved to `PUT/DELETE /me/library`
  and `GET /me/library/contains` with URIs.
- Search: limit at most 10, default 5.
- Removed: batch `GET /tracks`, `/artists`, `/albums`; `/artists/{id}/top-tracks`;
  `/browse/new-releases` and categories; `/markets`. Fields removed: `popularity`,
  `available_markets`, `linked_from`, `followers`, album `label`; on `/me`: `country`, `email`,
  `product`, …
- Caps: the owner needs Premium; new apps 1 client ID per developer (25 since July 2026) and 5
  users; existing apps are grandfathered for extra IDs and users; the endpoint changes for
  existing apps were postponed (no new date found).
- Nothing found about App Remote or the Android SDK in 2026. The `spotify/android-sdk` GitHub
  releases showed no 2026 release; SDK 0.8.0 dropped the foreground-service requirement for
  Spotify 8.8.36 and later. A Flutter wrapper (Spotikit 2.0.0, 2026-02-22) dropped its Web API
  parts and kept App Remote, a hint that App Remote still works.
  - https://github.com/spotify/android-sdk/releases

## Android

- Android 17 released 2026-06-16, API 37 (official blog:
  https://android-developers.googleblog.com/2026/06/Android-17.html). Targeting 37: local
  network access blocked by default; no opting out of orientation/resizability rules on large
  screens; Media3 updated for 17.
- Pixel 11 Pro: 6.3" LTPO OLED 1280 × 2856, 1–120 Hz, Tensor G6, Android 17, launched
  2026-08-12 (spec sites: nanoreview.net, devicebeast.com, androidheadlines.com).

## Material 3 Expressive

- Official starting point: https://m3.material.io/blog/building-with-m3-expressive (not read
  in full).
- Secondary: Compose Material3 1.5.0 alphas (mid-2026) are said to have promoted
  `FloatingToolbar`, `ButtonGroup`, the wavy progress indicators, `SplitButton` and more to
  stable; Google I/O 2026 extended the expressive guidance to lists, menus and search.
  `MaterialExpressiveTheme` takes colour, motion, shape and typography schemes. Verify against
  the official Compose Material3 release notes before using any of it.
