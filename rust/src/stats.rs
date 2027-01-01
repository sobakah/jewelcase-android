//! Listening statistics (Jewelcase's `core/src/db/stats.rs`, CONCEPT.md §6.3): what played
//! most in a period, with the change against the period before. Copied: the pure part
//! (`Summary::new`, `tally`, `Kind`), the play log itself is Room's here (UPSTREAM.md).

use std::collections::{HashMap, HashSet};

use crate::library::artists::{spotify_artist_names, track_artist_names_keeping};

/// One play from the log.
#[derive(Debug, Clone, PartialEq, Eq, Default, uniffi::Record)]
pub struct PlayEntry {
    /// Unix seconds.
    pub played: i64,
    pub ms_played: u64,
    /// The play log's row (the phone's; Jewelcase: a library song, or -stream_track.id).
    pub track_id: i64,
    pub title: String,
    pub artist: Option<String>,
    /// The artists one by one, where that's known (Spotify's songs, files with several ARTIST
    /// values). Empty: `artist` is all there is.
    pub artists: Vec<String>,
    pub album: Option<String>,
    pub album_artist: Option<String>,
    pub genre: Option<String>,
    /// A Spotify song (Jewelcase: a negative `track_id`).
    pub streamed: bool,
}

/// How an entry moved against the period before.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum Trend {
    /// Not among the previous period's plays.
    New,
    /// Places up (positive) or down (negative); 0: the same place.
    Moved { places: i32 },
}

/// A song, artist, album or genre with its plays in the period.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Ranked {
    pub name: String,
    /// The artist (songs and albums).
    pub artist: Option<String>,
    pub plays: u32,
    pub ms_played: u64,
    /// The song played last (for covers and playing it).
    pub track_id: i64,
    /// None when there's nothing to compare with (no earlier plays).
    pub trend: Option<Trend>,
}

/// What played in a period.
#[derive(Debug, Clone, Default, PartialEq, Eq, uniffi::Record)]
pub struct Summary {
    pub plays: u32,
    pub ms_played: u64,
    pub songs: Vec<Ranked>,
    pub artists: Vec<Ranked>,
    pub albums: Vec<Ranked>,
    pub genres: Vec<Ranked>,
}

/// A Spotify song's artists from their joined names, for plays without a list; `known`:
/// lowercase names that stay whole.
pub fn split_streamed(credit: &str, known: &HashSet<String>) -> Vec<String> {
    spotify_artist_names(credit, |name| known.contains(&name.to_lowercase()))
}

impl Summary {
    /// What played most in `current`, each list compared with `previous`
    /// (the period before; empty: no trends). `known`: lowercase artist
    /// names that stay whole (the library's artists; Jewelcase: `Database::known_artist_names`).
    pub fn new(current: &[PlayEntry], previous: &[PlayEntry], known: &HashSet<String>) -> Self {
        let compare = !previous.is_empty();
        let with_trend = |kind: Kind| {
            let mut now = tally(current, kind, known);
            if compare {
                let before: HashMap<String, usize> = tally(previous, kind, known)
                    .into_iter()
                    .enumerate()
                    .map(|(place, r)| (kind.key_of(&r), place))
                    .collect();
                for (place, entry) in now.iter_mut().enumerate() {
                    entry.trend = Some(match before.get(&kind.key_of(entry)) {
                        Some(&was) => Trend::Moved {
                            places: was as i32 - place as i32,
                        },
                        None => Trend::New,
                    });
                }
            }
            now
        };
        Summary {
            plays: current.len() as u32,
            ms_played: current.iter().map(|e| e.ms_played).sum(),
            songs: with_trend(Kind::Song),
            artists: with_trend(Kind::Artist),
            albums: with_trend(Kind::Album),
            genres: with_trend(Kind::Genre),
        }
    }
}

/// The artists in lists (true) and credits met so far.
type Names = HashMap<(bool, String), Vec<String>>;

/// The artists of a play, each once (also for "A & B feat. A"): as listed,
/// else the names in its credit. `names` caches them.
fn credited<'a>(entry: &PlayEntry, names: &'a mut Names, known: &HashSet<String>) -> &'a [String] {
    let Some(credit) = entry.artist.as_deref().or(entry.album_artist.as_deref()) else {
        return &[];
    };
    // A list of one name reads like the credit of a play without a list,
    // which may be split.
    let key = if entry.artists.is_empty() {
        (false, credit.to_owned())
    } else {
        (true, entry.artists.join("\u{1f}"))
    };
    names.entry(key).or_insert_with(|| {
        let mut found = if entry.artists.is_empty() {
            track_artist_names_keeping(credit, |n| known.contains(&n.to_lowercase()))
        } else {
            entry.artists.clone()
        };
        let mut seen = HashSet::new();
        found.retain(|n| seen.insert(n.to_lowercase()));
        found
    })
}

#[derive(Debug, Clone, Copy)]
enum Kind {
    Song,
    Artist,
    Album,
    Genre,
}

impl Kind {
    /// The groups a play counts for, as (key, name, artist). `names`
    /// caches the names in artist credits (they repeat a lot).
    fn groups(
        self,
        entry: &PlayEntry,
        names: &mut Names,
        known: &HashSet<String>,
    ) -> Vec<(String, String, Option<String>)> {
        match self {
            // The same title and artist is the same song, also when it
            // played from the library once and from Spotify another time.
            Kind::Song => vec![(
                format!(
                    "{}\u{1f}{}",
                    entry.title.to_lowercase(),
                    entry.artist.as_deref().unwrap_or_default().to_lowercase()
                ),
                entry.title.clone(),
                entry.artist.clone(),
            )],
            // Every credited artist ("A feat. B" counts for both).
            Kind::Artist => credited(entry, names, known)
                .iter()
                .map(|name| (name.to_lowercase(), name.clone(), None))
                .collect(),
            Kind::Album => entry
                .album
                .iter()
                .filter(|album| !album.trim().is_empty())
                .map(|album| {
                    let mut artist = entry.album_artist.clone().or_else(|| entry.artist.clone());
                    // A streamed song's album artist may be all its
                    // artists: the songs with guests are of the same album.
                    if entry.streamed
                        && artist == entry.artist
                        && let Some(first) = credited(entry, names, known).first()
                    {
                        artist = Some(first.clone());
                    }
                    (
                        format!(
                            "{}\u{1f}{}",
                            album.to_lowercase(),
                            artist.as_deref().unwrap_or_default().to_lowercase()
                        ),
                        album.clone(),
                        artist,
                    )
                })
                .collect(),
            Kind::Genre => entry
                .genre
                .iter()
                .filter(|genre| !genre.trim().is_empty())
                .map(|genre| (genre.trim().to_lowercase(), genre.trim().to_owned(), None))
                .collect(),
        }
    }

    fn key_of(self, ranked: &Ranked) -> String {
        match self {
            Kind::Song | Kind::Album => format!(
                "{}\u{1f}{}",
                ranked.name.to_lowercase(),
                ranked.artist.as_deref().unwrap_or_default().to_lowercase()
            ),
            Kind::Artist | Kind::Genre => ranked.name.to_lowercase(),
        }
    }
}

/// Plays per group, most first (then listening time, then name).
fn tally(entries: &[PlayEntry], kind: Kind, known: &HashSet<String>) -> Vec<Ranked> {
    let mut groups: HashMap<String, Ranked> = HashMap::new();
    let mut names = HashMap::new();
    for entry in entries {
        for (key, name, artist) in kind.groups(entry, &mut names, known) {
            let ranked = groups.entry(key).or_insert_with(|| Ranked {
                name: name.clone(),
                artist: artist.clone(),
                plays: 0,
                ms_played: 0,
                track_id: entry.track_id,
                trend: None,
            });
            ranked.plays += 1;
            ranked.ms_played += entry.ms_played;
            // Entries come oldest first: the latest names and song win.
            ranked.name = name;
            ranked.artist = artist;
            ranked.track_id = entry.track_id;
        }
    }
    let mut ranked: Vec<Ranked> = groups.into_values().collect();
    ranked.sort_by(|a, b| {
        b.plays
            .cmp(&a.plays)
            .then(b.ms_played.cmp(&a.ms_played))
            .then_with(|| a.name.to_lowercase().cmp(&b.name.to_lowercase()))
    });
    ranked
}

#[cfg(test)]
mod tests {
    use super::*;

    fn play(title: &str, artist: &str, album: &str, genre: Option<&str>) -> PlayEntry {
        PlayEntry {
            played: 0,
            ms_played: 1000,
            track_id: 1,
            title: title.into(),
            artist: Some(artist.into()),
            artists: Vec::new(),
            album: Some(album.into()),
            album_artist: Some(artist.into()),
            genre: genre.map(Into::into),
            streamed: false,
        }
    }

    #[test]
    fn a_streamed_album_with_guests_is_one_album() {
        let streamed = |artist: &str, album: &str| PlayEntry {
            streamed: true,
            ..play("Song", artist, album, None)
        };
        let known = HashSet::from(["earth, wind & fire".to_owned()]);
        let plays = [
            streamed("RM", "Indigo"),
            streamed("RM, eAeon", "Indigo"),
            // Logged with its first artist.
            PlayEntry {
                album_artist: Some("RM".into()),
                ..streamed("RM, Youjeen", "Indigo")
            },
            streamed("Earth, Wind & Fire", "Gratitude"),
        ];
        let albums: Vec<(String, Option<String>, u32)> = Summary::new(&plays, &[], &known)
            .albums
            .into_iter()
            .map(|a| (a.name, a.artist, a.plays))
            .collect();
        assert_eq!(
            albums,
            [
                ("Indigo".into(), Some("RM".into()), 3),
                ("Gratitude".into(), Some("Earth, Wind & Fire".into()), 1),
            ]
        );
    }

    /// A list of one name reads like a credit that is split: neither takes the other's names.
    #[test]
    fn a_credit_and_a_list_with_the_same_text() {
        let credit = play("File", "Hall & Oates", "Album", None);
        let listed = PlayEntry {
            artists: vec!["Hall & Oates".into()],
            ..credit.clone()
        };
        let artists = Summary::new(&[credit, listed], &[], &HashSet::new()).artists;
        let mut names: Vec<&str> = artists.iter().map(|a| a.name.as_str()).collect();
        names.sort_unstable();
        assert_eq!(names, ["Hall", "Hall & Oates", "Oates"]);
    }

    /// Commas in names that nothing else here knows: the plays bring their artists one by one.
    #[test]
    fn listed_artists_count_whole() {
        let listed = |artists: &[&str]| PlayEntry {
            artists: artists.iter().map(|a| (*a).to_owned()).collect(),
            ..play("Song", &artists.join(", "), "Album", None)
        };
        let plays = [
            listed(&["Earth, Wind & Fire"]),
            listed(&["Tyler, The Creator", "Kali Uchis"]),
            listed(&["Kali Uchis", "Tyler, The Creator"]),
        ];
        let mut artists: Vec<(String, u32)> = (Summary::new(&plays, &[], &HashSet::new()).artists)
            .into_iter()
            .map(|a| (a.name, a.plays))
            .collect();
        artists.sort();
        let expected = [
            ("Earth, Wind & Fire", 1),
            ("Kali Uchis", 2),
            ("Tyler, The Creator", 2),
        ];
        assert_eq!(artists, expected.map(|(n, p)| (n.to_owned(), p)));
    }

    #[test]
    fn most_played_first_with_the_change_since_before() {
        let current = [
            play("Sorry", "Beyoncé", "Lemonade", Some("Pop")),
            play("Sorry", "Beyoncé", "Lemonade", Some("Pop")),
            play("Wild Flower", "RM (feat. Youjeen)", "Indigo", Some("K-Pop")),
            play("Hold Up", "Beyoncé", "Lemonade", None),
            play("Still Life", "RM, Anderson .Paak", "Indigo", Some("K-Pop")),
        ];
        let previous = [
            play("Wild Flower", "RM (feat. Youjeen)", "Indigo", None),
            play("Wild Flower", "RM (feat. Youjeen)", "Indigo", None),
            play("Sorry", "Beyoncé", "Lemonade", None),
        ];
        let summary = Summary::new(&current, &previous, &HashSet::new());
        assert_eq!(summary.plays, 5);
        assert_eq!(summary.ms_played, 5000);
        let songs: Vec<(&str, u32)> = summary
            .songs
            .iter()
            .map(|s| (s.name.as_str(), s.plays))
            .collect();
        assert_eq!(songs[0], ("Sorry", 2));
        assert_eq!(summary.songs[0].trend, Some(Trend::Moved { places: 1 }));
        let hold_up = summary.songs.iter().find(|s| s.name == "Hold Up").unwrap();
        assert_eq!(hold_up.trend, Some(Trend::New));
        // Each credited artist counts.
        let artists: Vec<(&str, u32)> = summary
            .artists
            .iter()
            .map(|a| (a.name.as_str(), a.plays))
            .collect();
        assert_eq!(artists[0], ("Beyoncé", 3));
        assert_eq!(artists[1], ("RM", 2));
        assert!(artists.contains(&("Youjeen", 1)));
        assert!(artists.contains(&("Anderson .Paak", 1)));
        assert_eq!(summary.albums[0].name, "Lemonade");
        assert_eq!(summary.albums[0].plays, 3);
        assert_eq!(summary.genres[0].name, "K-Pop");
        assert_eq!(summary.genres.len(), 2);
        // Nothing before: no trends.
        assert!(
            Summary::new(&current, &[], &HashSet::new())
                .songs
                .iter()
                .all(|s| s.trend.is_none())
        );
    }

    #[test]
    fn known_bands_stay_whole_and_each_artist_counts_once() {
        let known: HashSet<String> = ["mumford & sons", "earth, wind & fire"]
            .map(str::to_owned)
            .into();
        let current = [
            play("The Cave", "Mumford & Sons", "Sigh No More", None),
            play(
                "September",
                "Earth, Wind & Fire feat. Someone",
                "Best Of",
                None,
            ),
            play("Song", "A & B feat. A", "Album", None),
        ];
        let summary = Summary::new(&current, &[], &known);
        let mut artists: Vec<(&str, u32)> = summary
            .artists
            .iter()
            .map(|a| (a.name.as_str(), a.plays))
            .collect();
        artists.sort();
        assert_eq!(
            artists,
            [
                ("A", 1),
                ("B", 1),
                ("Earth, Wind & Fire", 1),
                ("Mumford & Sons", 1),
                ("Someone", 1)
            ]
        );
    }
}
