//! Listening statistics (Jewelcase's `core/src/db/stats.rs`, CONCEPT.md §6.3): what played
//! most in a period, with the change against the period before. Copied: the pure part
//! (`Summary::new`, `tally`, `Kind`), the play log itself is Room's here (UPSTREAM.md).

use std::collections::{HashMap, HashSet};

use crate::library::artists::track_artist_names_keeping;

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
    pub album: Option<String>,
    pub album_artist: Option<String>,
    pub genre: Option<String>,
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
        names: &mut HashMap<String, Vec<String>>,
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
            Kind::Artist => {
                let Some(credit) = entry.artist.as_deref().or(entry.album_artist.as_deref()) else {
                    return Vec::new();
                };
                names
                    .entry(credit.to_owned())
                    .or_insert_with(|| {
                        let mut found = track_artist_names_keeping(credit, |n| {
                            known.contains(&n.to_lowercase())
                        });
                        // Once per play, also for "A & B feat. A".
                        let mut seen = HashSet::new();
                        found.retain(|n| seen.insert(n.to_lowercase()));
                        found
                    })
                    .iter()
                    .map(|name| (name.to_lowercase(), name.clone(), None))
                    .collect()
            }
            Kind::Album => entry
                .album
                .iter()
                .filter(|album| !album.trim().is_empty())
                .map(|album| {
                    let artist = entry.album_artist.clone().or_else(|| entry.artist.clone());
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
            album: Some(album.into()),
            album_artist: Some(artist.into()),
            genre: genre.map(Into::into),
        }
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
