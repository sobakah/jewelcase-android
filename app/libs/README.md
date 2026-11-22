# Libraries not on Maven

| File | Version | From | SHA-256 | Licence |
|---|---|---|---|---|
| `spotify-app-remote-release-0.8.0.aar` | App Remote 0.8.0 (2023-07-04, the newest in 2026) | github.com/spotify/android-sdk, release `v0.8.0-appremote_v2.1.0-auth` | `b5a6dd880eaf01f63a871cba9ef7af77c341f8a94ffc8fdf2e9021f9a9d4c198` | Apache 2.0 (the repository's LICENSE and NOTICE); using it is also subject to Spotify's Developer Terms |

App Remote needs Gson (in the version catalogue). The `.aar` brings its own `<queries>` for the
Spotify app and its R8 rules.
