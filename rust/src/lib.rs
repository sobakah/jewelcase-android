//! Jewelcase Mobile's core, called from Kotlin through UniFFI (DESIGN.md §3.2).
//!
//! Pure functions only: input in, result out, no database and no threads (a match index is
//! an object, but read only once built). `library/` and `matching.rs` are copied from
//! Jewelcase (UPSTREAM.md); this file is the mobile front.

use std::collections::{BTreeSet, HashMap};
use std::fs::File;
use std::os::fd::{BorrowedFd, RawFd};
use std::path::PathBuf;

use lofty::file::FileType;

pub mod cjk;
mod jyutping;
pub mod library;
pub mod lyrics;
pub mod matching;
pub mod romanization;
pub mod stats;
pub mod transliterate;

use library::tags::{self, TrackTags};
use library::{TrackRecord, artists, grouping};

uniffi::setup_scaffolding!();

/// One file's tags and audio stream: what the library stores, and what grouping needs back.
#[derive(Debug, Clone, Default, PartialEq, uniffi::Record)]
pub struct Tags {
    pub title: Option<String>,
    pub artist: Option<String>,
    /// Several ARTIST values, one by one; empty: `artist` is all there is.
    pub artists: Vec<String>,
    pub album: Option<String>,
    pub album_artist: Option<String>,
    /// `ALBUMARTISTS` (Picard): the single names of a joint credit.
    pub album_artists: Vec<String>,
    pub album_artist_sort: Option<String>,
    pub disc: Option<u32>,
    pub number: Option<u32>,
    pub year: Option<i32>,
    pub genres: Vec<String>,
    pub mb_album_id: Option<String>,
    pub mb_release_group_id: Option<String>,
    pub mb_album_artist_ids: Vec<String>,
    /// `RELEASECOMMENT`: the edition ("L version").
    pub release_comment: Option<String>,
    pub release_type: Option<String>,
    pub compilation: bool,
    /// The first of `isrcs`: shown, and what Spotify is asked for.
    pub isrc: Option<String>,
    /// Every ISRC of the file, without repeats: FLAC/Vorbis `ISRC`, ID3 `TSRC`, MP4 `ISRC`,
    /// or else the iTunes `xid ` atom. A recording often has several (a reissue, another
    /// label), and Spotify's copy may carry any of them.
    pub isrcs: Vec<String>,
    pub barcode: Option<String>,
    /// The gain to apply (ReplayGain reference, −18 LUFS): ReplayGain tags when the file has
    /// any, else R128 tags + 5 dB. R128 is ignored next to ReplayGain (Jewelcase's rule:
    /// cyanrip writes R128 into FLAC files 10 dB off).
    pub gain_track_db: Option<f64>,
    pub gain_album_db: Option<f64>,
    /// ReplayGain peaks (linear, 1.0 = full scale).
    pub peak_track: Option<f64>,
    pub peak_album: Option<f64>,
    pub has_lyrics: bool,
    /// The embedded lyrics carry LRC timestamps.
    pub lyrics_synced: bool,
    pub has_cover: bool,
    pub duration_ms: u64,
    /// "FLAC", "MPEG-4", "MP3", …
    pub format: String,
    pub bitrate: Option<u32>,
    pub sample_rate: Option<u32>,
    pub bit_depth: Option<u8>,
    pub channels: Option<u8>,
}

/// (Not `message`: the Kotlin exception has one already.)
#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum TagError {
    #[error("{file_name}: cannot read the file: {reason}")]
    Io { file_name: String, reason: String },
    #[error("{file_name}: cannot read its tags: {reason}")]
    Unreadable { file_name: String, reason: String },
}

/// Reads the tags of the open file `fd` (from a `ParcelFileDescriptor`; it stays the caller's
/// to close). `file_name` is for messages and, when the contents don't tell, the file type.
#[uniffi::export]
pub fn read_tags(fd: i32, file_name: String) -> Result<Tags, TagError> {
    let mut file = duplicate(fd).map_err(|e| io_error(&file_name, e))?;
    let (tags, cover) =
        tags::read_tags(&mut file, hint(&file_name)).map_err(|e| tag_error(&file_name, e))?;
    Ok(from_track_tags(tags, cover.is_some()))
}

/// The file's embedded front cover (or its first picture), as stored.
#[uniffi::export]
pub fn read_cover(fd: i32, file_name: String) -> Result<Option<Vec<u8>>, TagError> {
    let mut file = duplicate(fd).map_err(|e| io_error(&file_name, e))?;
    tags::read_front_cover(&mut file, hint(&file_name)).map_err(|e| tag_error(&file_name, e))
}

/// A library file for [`build_library`].
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct GroupTrack {
    pub id: i64,
    /// Below the music folder: "Artist/Album/01 Song.flac".
    pub relative_path: String,
    pub tags: Tags,
    pub cover_key: Option<String>,
    /// When the file was first seen (Unix seconds).
    pub added: i64,
}

/// One album (Jewelcase's `AlbumInfo`, CONCEPT.md §3.3, §3.4).
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct Album {
    /// The MusicBrainz release ID, else album + album artist + folder.
    pub key: String,
    /// Albums with the same group key are editions of one album.
    pub group_key: String,
    /// Without edition and iTunes suffixes.
    pub title: String,
    pub sort_title: String,
    pub edition: Option<String>,
    pub artist_credit: String,
    pub artist_sort: String,
    /// One entry per album artist: `ALBUMARTISTS`, else the credit.
    pub album_artists: Vec<String>,
    pub year: Option<i32>,
    /// "album", "ep" or "single".
    pub release_type: String,
    pub soundtrack: bool,
    pub compilation: bool,
    pub mb_album_id: Option<String>,
    /// In play order.
    pub track_ids: Vec<i64>,
    /// The disc of each of `track_ids`.
    pub track_discs: Vec<u32>,
    pub duration_ms: u64,
    pub cover_key: Option<String>,
    pub added: i64,
}

/// An album artist (Jewelcase's `ArtistInfo`, CONCEPT.md §3.3).
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct Artist {
    /// Stable identity: `name:<lowercase name>`, plus `#<mbid>` for homonyms.
    pub key: String,
    /// The most frequent spelling.
    pub name: String,
    pub sort_name: String,
    pub albums: Vec<ArtistAlbum>,
    /// Their songs on other artists' albums ("Appears on").
    pub appears_on: Vec<i64>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct ArtistAlbum {
    pub album_key: String,
    /// "credit" (an album artist) or "collaboration" (part of a joint credit).
    pub role: String,
    /// Position in the album's artist credit.
    pub position: u32,
}

/// Albums and album artists of the library, one grouping.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct LibraryModel {
    pub albums: Vec<Album>,
    pub artists: Vec<Artist>,
}

pub use cjk::HanReading;

/// The language tag's hint about Han characters ("ja", "zh", "yue"), as Jewelcase reads it.
fn han_hint(language: Option<String>) -> Option<&'static str> {
    lyrics::Lyrics {
        lines: Vec::new(),
        synced: false,
        dual: false,
        source: lyrics::Source::Online,
        language,
    }
    .han_hint()
}

/// How the lyrics' Han reads, for [`romanize_cjk`]: Japanese with kana, Cantonese with
/// colloquial Cantonese characters, else as the language tag hints (`cjk::reading`).
#[uniffi::export]
pub fn lyrics_han_reading(lyrics: SongLyrics) -> HanReading {
    let lines: Vec<String> = lyrics.lines.into_iter().map(|line| line.primary).collect();
    cjk::reading(&lines, han_hint(lyrics.language))
}

/// The lyrics as Cantonese (language `yue`) when the song's genres say Cantopop and its
/// language tag says no more than Chinese (Jewelcase's `Lyrics::hinted_by_genres`).
#[uniffi::export]
pub fn lyrics_with_genres(lyrics: SongLyrics, genres: Vec<String>) -> SongLyrics {
    let language = lyrics::Lyrics {
        lines: Vec::new(),
        synced: false,
        dual: false,
        source: lyrics::Source::Online,
        language: lyrics.language.clone(),
    }
    .hinted_by_genres(&genres)
    .language;
    SongLyrics { language, ..lyrics }
}

/// A lyrics line's kana and Han romanized (kakasi; pinyin for Mandarin, Jyutping for
/// Cantonese), the rest as it is; `None`: nothing to romanize (`cjk.rs`).
#[uniffi::export]
pub fn romanize_cjk(line: String, reading: HanReading) -> Option<String> {
    cjk::romanize(&line, reading)
}

/// Albums and their artists, by Jewelcase's rules. `aliases`: lyrembed's alias list as the
/// desktop's sync file carries it (docs/SYNC.md; empty: none).
#[uniffi::export]
pub fn build_library(tracks: Vec<GroupTrack>, aliases: String) -> LibraryModel {
    let records = to_records(tracks);
    let infos = grouping::group_albums(&records);
    let artists = artists::build_artists(
        &infos,
        &records,
        &artists::Aliases::parse_lyrembed(&aliases),
    )
    .into_iter()
    .map(|a| Artist {
        key: a.key,
        name: a.name,
        sort_name: a.sort_name,
        albums: a
            .albums
            .into_iter()
            .map(|(album_key, role, position)| ArtistAlbum {
                album_key,
                role: role.as_str().to_owned(),
                position: u32::try_from(position).unwrap_or(u32::MAX),
            })
            .collect(),
        appears_on: a.appears_on,
    })
    .collect();
    let albums = infos.into_iter().map(to_album).collect();
    LibraryModel { albums, artists }
}

fn to_records(tracks: Vec<GroupTrack>) -> Vec<TrackRecord> {
    tracks
        .into_iter()
        .map(|t| TrackRecord {
            id: t.id,
            path: PathBuf::from(t.relative_path),
            tags: to_track_tags(t.tags),
            cover_key: t.cover_key,
            added: t.added,
        })
        .collect()
}

fn to_album(a: grouping::AlbumInfo) -> Album {
    Album {
        key: a.key,
        group_key: a.group_key,
        title: a.title,
        sort_title: a.sort_title,
        edition: a.edition,
        artist_credit: a.artist_credit,
        artist_sort: a.artist_sort,
        album_artists: a.album_artists,
        year: a.year,
        release_type: a.release_type.as_str().to_owned(),
        soundtrack: a.soundtrack,
        compilation: a.compilation,
        mb_album_id: a.mb_album_id,
        track_ids: a.track_ids,
        track_discs: a.track_discs,
        duration_ms: a.duration_ms,
        cover_key: a.cover_key,
        added: a.added,
    }
}

/// A library song, as far as matching cares (Jewelcase's `LocalTrack`).
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct LocalSong {
    pub track_id: i64,
    pub title: String,
    /// The track artist ("RM (feat. eAeon)").
    pub artist: Option<String>,
    pub album_artist: Option<String>,
    pub album: Option<String>,
    pub duration_ms: u64,
    /// The file's ISRCs, else MusicBrainz's (DESIGN.md §5.4); any of them matches.
    pub isrcs: Vec<String>,
    /// "FLAC", "MPEG-4", …: decides between several copies.
    pub format: String,
}

/// A Spotify song, as far as matching cares (Jewelcase's `RemoteTrack`).
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct RemoteSong {
    pub title: String,
    pub artists: Vec<String>,
    pub album: Option<String>,
    pub duration_ms: u64,
    pub isrc: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum MatchConfidence {
    /// Offered; the user decides.
    Likely,
    /// Plays from the file without asking.
    Sure,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SongMatch {
    pub track_id: i64,
    pub confidence: MatchConfidence,
}

/// The library, indexed for matching many Spotify songs at once (Jewelcase's `MatchIndex`,
/// CONCEPT.md §9.5). `aliases`: lyrembed's list from the desktop's sync file (empty: none; an
/// artist spelt differently then makes a match *Likely* at best).
#[derive(Debug, uniffi::Object)]
pub struct LibraryIndex(matching::MatchIndex);

#[uniffi::export]
impl LibraryIndex {
    #[uniffi::constructor]
    pub fn new(songs: Vec<LocalSong>, aliases: String) -> Self {
        let tracks = songs
            .into_iter()
            .map(|s| matching::LocalTrack {
                track_id: s.track_id,
                title: s.title,
                artist: s.artist,
                album_artist: s.album_artist,
                album: s.album,
                duration_ms: s.duration_ms,
                isrcs: s.isrcs,
                format: s.format,
            })
            .collect();
        Self(matching::MatchIndex::new(
            tracks,
            &artists::Aliases::parse_lyrembed(&aliases),
        ))
    }

    /// For each of `songs` its best library copy, if any, and how sure the match is.
    pub fn find_all(&self, songs: Vec<RemoteSong>) -> Vec<Option<SongMatch>> {
        songs.into_iter().map(|s| self.find(s)).collect()
    }
}

impl LibraryIndex {
    fn find(&self, song: RemoteSong) -> Option<SongMatch> {
        let remote = matching::RemoteTrack {
            title: song.title,
            artists: song.artists,
            album: song.album,
            duration_ms: song.duration_ms,
            isrc: song.isrc,
        };
        self.0
            .find(&remote)
            .map(|(track_id, confidence)| SongMatch {
                track_id,
                confidence: match confidence {
                    matching::Confidence::Likely => MatchConfidence::Likely,
                    matching::Confidence::Sure => MatchConfidence::Sure,
                },
            })
    }
}

/// An album as far as telling the same release goes (Jewelcase's `AlbumFacts`).
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct AlbumFacts {
    pub title: String,
    pub artists: Vec<String>,
    pub year: Option<i32>,
    pub tracks: u32,
    pub barcode: Option<String>,
}

impl AlbumFacts {
    fn facts(&self) -> matching::AlbumFacts<'_> {
        matching::AlbumFacts {
            title: &self.title,
            artists: &self.artists,
            year: self.year,
            tracks: self.tracks,
            barcode: self.barcode.as_deref(),
        }
    }
}

/// For each of `spotify`'s albums, the index of the same release in `library`, if it has it
/// (Jewelcase's `same_album`, CONCEPT.md §9.8: the barcode, else artists and title, else
/// artists, year, song count and a word in common when one title is in another script): the
/// shelves leave those out, and *Go to Album* opens the library's. `aliases` as for [`build_library`].
#[uniffi::export]
pub fn library_albums_for(
    library: Vec<AlbumFacts>,
    spotify: Vec<AlbumFacts>,
    aliases: String,
) -> Vec<Option<u32>> {
    let aliases = artists::Aliases::parse_lyrembed(&aliases);
    let library: Vec<matching::AlbumFacts> = library.iter().map(AlbumFacts::facts).collect();
    // As in Jewelcase's `local_album_for`: only albums by the same artist, or with the same
    // barcode, are compared, not all of them for every Spotify album.
    let keys = |album: &matching::AlbumFacts| {
        let barcode = album.barcode.map(matching::barcode_key);
        let artists = matching::artist_keys(album.artists, &aliases).into_iter();
        let artists = artists.map(|key| (AlbumKey::Artist, key));
        let barcode = barcode.filter(|code| !code.is_empty());
        artists.chain(barcode.map(|code| (AlbumKey::Barcode, code)))
    };
    let mut index: HashMap<(AlbumKey, String), Vec<usize>> = HashMap::new();
    for (position, album) in library.iter().enumerate() {
        for key in keys(album) {
            index.entry(key).or_default().push(position);
        }
    }
    spotify
        .iter()
        .map(|album| {
            let remote = album.facts();
            let candidates: BTreeSet<usize> = keys(&remote)
                .filter_map(|key| index.get(&key))
                .flatten()
                .copied()
                .collect();
            // The surest, and of those the first.
            candidates
                .into_iter()
                .filter_map(|i| Some((matching::same_album(&library[i], &remote, &aliases)?, i)))
                .min_by_key(|&(by, _)| std::cmp::Reverse(by))
                .map(|(_, i)| i as u32)
        })
        .collect()
}

/// What [`library_albums_for`] finds candidates by.
#[derive(PartialEq, Eq, Hash)]
enum AlbumKey {
    Artist,
    Barcode,
}

/// How a title or name sorts (Jewelcase's `sort_key`: without a leading article, case folded):
/// the Spotify shelves sort by it as the library's grids do.
#[uniffi::export]
pub fn sort_key(text: String) -> String {
    library::titles::sort_key(&text)
}

/// A title for searching: without brackets, " - …" suffixes and featured artists
/// ("Wildflower (with youjeen)" → "Wildflower").
#[uniffi::export]
pub fn search_title(title: String) -> String {
    matching::search_title(&title)
}

/// Spotify searches for a song, most exact first (Jewelcase's `search_queries` in
/// `app/src/spotify/sync.rs`): title and artist as fields, then as plain words (forgiving with
/// punctuation and spellings), the album artist's when it's another, then the title alone. The
/// title without its version or featured artists, each artist credit's first name. A query by
/// ISRC, when there is one, goes first: the caller's.
#[uniffi::export]
pub fn spotify_search_queries(
    title: String,
    artist: Option<String>,
    album_artist: Option<String>,
) -> Vec<String> {
    let title = matching::search_title(&title);
    let names: Vec<String> = [artist.as_deref(), album_artist.as_deref()]
        .into_iter()
        .flatten()
        .filter_map(|a| artists::track_artist_names(a).into_iter().next())
        .fold(Vec::new(), |mut list, name| {
            if !list.iter().any(|n: &String| n.eq_ignore_ascii_case(&name)) {
                list.push(name);
            }
            list
        });
    let artist = names.first().cloned().unwrap_or_default();
    let mut queries = vec![
        format!(
            "track:{} artist:{}",
            search_quote(&title),
            search_quote(&artist)
        ),
        format!("{title} {artist}"),
    ];
    // "TOMORROW X TOGETHER" on the album, "Yeonjun" on the track.
    if let Some(other) = names.get(1) {
        queries.push(format!("{title} {other}"));
    }
    queries.push(title);
    queries.dedup();
    queries
}

/// A field value for Spotify's search: quoted when it has spaces (Jewelcase's `quote`).
fn search_quote(value: &str) -> String {
    let value = value.replace('"', "");
    if value.contains(' ') {
        format!("\"{value}\"")
    } else {
        value
    }
}

/// One line of lyrics: its time (synced lyrics), the original, and the romanization if any.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct LyricLine {
    pub time_ms: Option<u64>,
    pub primary: String,
    pub secondary: Option<String>,
}

/// Where lyrics came from (the label beside them: *LRC File*, *Text File*, *In the File*, *LRCLIB*).
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum LyricsSource {
    LrcFile,
    TextFile,
    Embedded,
    Online,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SongLyrics {
    pub lines: Vec<LyricLine>,
    pub synced: bool,
    /// At least one line has a romanization.
    pub dual: bool,
    pub source: LyricsSource,
    /// The file's language tag, lowercase.
    pub language: Option<String>,
}

/// A song's lyrics, or that it is an instrumental, or that there are none.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum LyricsResult {
    Lyrics { lyrics: SongLyrics },
    Instrumental,
    NoLyrics,
}

impl From<lyrics::LyricsState> for LyricsResult {
    fn from(state: lyrics::LyricsState) -> Self {
        match state {
            lyrics::LyricsState::Lyrics(l) => LyricsResult::Lyrics {
                lyrics: SongLyrics {
                    lines: l
                        .lines
                        .into_iter()
                        .map(|line| LyricLine {
                            time_ms: line.time_ms,
                            primary: line.primary,
                            secondary: line.secondary,
                        })
                        .collect(),
                    synced: l.synced,
                    dual: l.dual,
                    source: match l.source {
                        lyrics::Source::LrcFile => LyricsSource::LrcFile,
                        lyrics::Source::TextFile => LyricsSource::TextFile,
                        lyrics::Source::Embedded => LyricsSource::Embedded,
                        lyrics::Source::Online => LyricsSource::Online,
                    },
                    language: l.language,
                },
            },
            lyrics::LyricsState::Instrumental => LyricsResult::Instrumental,
            lyrics::LyricsState::None => LyricsResult::NoLyrics,
        }
    }
}

/// The lyrics of the open file `fd` (it stays the caller's), in Jewelcase's order (CONCEPT.md
/// §5): the `.lrc` sidecar, the tags (synced first), then plain text. The sidecars are read by
/// the caller and passed as text (`romanized_lrc`: the one [`romanized_sidecar_name`] picks).
#[uniffi::export]
pub fn read_lyrics(
    fd: i32,
    file_name: String,
    lrc: Option<String>,
    romanized_lrc: Option<String>,
    txt: Option<String>,
    title: Option<String>,
) -> LyricsResult {
    let sidecars = lyrics::Sidecars {
        lrc,
        romanized: romanized_lrc,
        txt,
    };
    match duplicate(fd) {
        Ok(mut file) => {
            lyrics::load(&mut file, hint(&file_name), &sidecars, title.as_deref()).into()
        }
        Err(_) => LyricsResult::NoLyrics,
    }
}

/// Which of `names` (the files in a song's folder) is the song's romanized `.lrc`:
/// `Song.ja-Latn.lrc`, `Song.romaji.lrc` (Jewelcase's rule).
#[uniffi::export]
pub fn romanized_sidecar_name(song: String, names: Vec<String>) -> Option<String> {
    lyrics::sources::romanized_sidecar_name(&song, names.iter().map(String::as_str))
        .map(str::to_owned)
}

fn online(synced: Option<&str>, plain: Option<&str>, instrumental: bool) -> Option<lyrics::Lyrics> {
    match lyrics::from_online(synced, plain, instrumental) {
        lyrics::LyricsState::Lyrics(l) => Some(l),
        _ => None,
    }
}

/// Only Latin letters (Jewelcase's rule: digits, punctuation and spaces don't count): a line
/// that needs no romanization.
#[uniffi::export]
pub fn is_latin(text: String) -> bool {
    lyrics::lrc::is_latin(&text)
}

/// LRCLIB's lyrics are in a non-Latin script without a romanization: worth looking for one.
#[uniffi::export]
pub fn online_needs_romanization(
    synced: Option<String>,
    plain: Option<String>,
    instrumental: bool,
) -> bool {
    online(synced.as_deref(), plain.as_deref(), instrumental)
        .is_some_and(|l| l.needs_romanization())
}

/// Among other LRCLIB versions of the song, the text that romanizes these lyrics best, if any
/// fits ([`romanization::pick`]).
#[uniffi::export]
pub fn pick_romanization(
    synced: Option<String>,
    plain: Option<String>,
    instrumental: bool,
    duration_s: f64,
    records: Vec<romanization::LrclibRecord>,
) -> Option<String> {
    let lyrics = online(synced.as_deref(), plain.as_deref(), instrumental)?;
    romanization::pick(&lyrics, duration_s, &records)
}

/// Lyrics from LRCLIB, the synced text if it has timestamps, else the plain one, with the
/// romanization [`pick_romanization`] found.
#[uniffi::export]
pub fn online_lyrics_romanized(
    synced: Option<String>,
    plain: Option<String>,
    instrumental: bool,
    romanized: Option<String>,
) -> LyricsResult {
    let state = lyrics::from_online(synced.as_deref(), plain.as_deref(), instrumental);
    match (state, romanized) {
        (lyrics::LyricsState::Lyrics(l), Some(other)) => {
            let paired = romanization::with_romanization(&l, &other).unwrap_or(l);
            lyrics::LyricsState::Lyrics(paired).into()
        }
        (state, _) => state.into(),
    }
}

/// The folder a file's album lives in, below the music folder: its folder, or the parent of a
/// disc folder ("CD1", "Disc 2"). Where the album's `cover.jpg` is looked for.
#[uniffi::export]
pub fn album_folder(relative_path: String) -> String {
    grouping::album_folder(std::path::Path::new(&relative_path))
        .to_string_lossy()
        .into_owned()
}

fn from_track_tags(tags: TrackTags, has_cover: bool) -> Tags {
    let has_replaygain = tags.replaygain_track.is_some() || tags.replaygain_album.is_some();
    let r128 = |gain: Option<f64>| gain.filter(|_| !has_replaygain).map(|g| g + 5.0);
    Tags {
        gain_track_db: tags.replaygain_track.or(r128(tags.r128_track)),
        gain_album_db: tags.replaygain_album.or(r128(tags.r128_album)),
        peak_track: tags.replaygain_track_peak,
        peak_album: tags.replaygain_album_peak,
        has_lyrics: tags.lyrics.is_some(),
        lyrics_synced: tags.lyrics.as_ref().is_some_and(|l| l.synced),
        has_cover,
        title: tags.title,
        artist: tags.artist,
        artists: tags.artists,
        album: tags.album,
        album_artist: tags.album_artist,
        album_artists: tags.album_artists,
        album_artist_sort: tags.album_artist_sort,
        disc: tags.disc,
        number: tags.number,
        year: tags.year,
        genres: tags.genres,
        mb_album_id: tags.mb_album_id,
        mb_release_group_id: tags.mb_release_group_id,
        mb_album_artist_ids: tags.mb_album_artist_ids,
        release_comment: tags.release_comment,
        release_type: tags.release_type,
        compilation: tags.compilation,
        isrc: tags.isrc,
        isrcs: tags.isrcs,
        barcode: tags.barcode,
        duration_ms: tags.duration_ms,
        format: tags.format,
        bitrate: tags.bitrate,
        sample_rate: tags.sample_rate,
        bit_depth: tags.bit_depth,
        channels: tags.channels,
    }
}

/// Back to Jewelcase's type, for grouping (which reads no gains or lyrics).
fn to_track_tags(tags: Tags) -> TrackTags {
    TrackTags {
        title: tags.title,
        artist: tags.artist,
        artists: tags.artists,
        album: tags.album,
        album_artist: tags.album_artist,
        album_artists: tags.album_artists,
        album_artist_sort: tags.album_artist_sort,
        disc: tags.disc,
        number: tags.number,
        year: tags.year,
        genres: tags.genres,
        mb_album_id: tags.mb_album_id,
        mb_release_group_id: tags.mb_release_group_id,
        mb_album_artist_ids: tags.mb_album_artist_ids,
        release_comment: tags.release_comment,
        release_type: tags.release_type,
        compilation: tags.compilation,
        isrc: tags.isrc,
        isrcs: tags.isrcs,
        barcode: tags.barcode,
        duration_ms: tags.duration_ms,
        format: tags.format,
        bitrate: tags.bitrate,
        sample_rate: tags.sample_rate,
        bit_depth: tags.bit_depth,
        channels: tags.channels,
        ..TrackTags::default()
    }
}

fn hint(file_name: &str) -> Option<FileType> {
    std::path::Path::new(file_name)
        .extension()
        .and_then(|e| e.to_str())
        .and_then(FileType::from_ext)
}

fn io_error(file_name: &str, e: std::io::Error) -> TagError {
    TagError::Io {
        file_name: file_name.to_owned(),
        reason: e.to_string(),
    }
}

fn tag_error(file_name: &str, e: tags::TagError) -> TagError {
    match e {
        tags::TagError::Io(e) => io_error(file_name, e),
        e => TagError::Unreadable {
            file_name: file_name.to_owned(),
            reason: e.to_string(),
        },
    }
}

/// A `File` of our own for the caller's descriptor (a `dup`), so dropping it doesn't close
/// theirs. The two share the file offset; every read here seeks first.
fn duplicate(fd: RawFd) -> std::io::Result<File> {
    if fd < 0 {
        return Err(std::io::Error::from_raw_os_error(9)); // EBADF
    }
    // SAFETY: the caller passes an open descriptor and keeps it open during this call; it is
    // only borrowed long enough to duplicate it.
    let borrowed = unsafe { BorrowedFd::borrow_raw(fd) };
    Ok(File::from(borrowed.try_clone_to_owned()?))
}

/// Listening statistics for a period ([`stats::Summary::new`]): `current`'s plays ranked, each
/// compared with `previous` (the period before; empty: no trends); `known`: lowercase artist
/// names that stay whole (the library's).
#[uniffi::export]
pub fn listening_summary(
    current: Vec<stats::PlayEntry>,
    previous: Vec<stats::PlayEntry>,
    known: Vec<String>,
) -> stats::Summary {
    stats::Summary::new(&current, &previous, &known.into_iter().collect())
}

/// Which of `credits` (songs' artist credits) name the artist `name`, as
/// [`listening_summary`] splits them: whole names only ("IU" isn't in "Julius"); `known`:
/// lowercase artist names that stay whole (the library's).
#[uniffi::export]
pub fn credits_naming(name: String, credits: Vec<String>, known: Vec<String>) -> Vec<bool> {
    let known: std::collections::HashSet<String> = known.into_iter().collect();
    let name = name.trim().to_lowercase();
    credits
        .iter()
        .map(|credit| {
            artists::track_artist_names_keeping(credit, |n| known.contains(&n.to_lowercase()))
                .iter()
                .any(|n| n.to_lowercase() == name)
        })
        .collect()
}

#[cfg(test)]
mod tests {
    #[test]
    fn credits_name_an_artist_only_whole() {
        let credits = [
            "Julius",
            "IU (feat. SUGA)",
            "Mumford & Sons",
            "Mumford & IU",
            "iu",
        ]
        .map(String::from)
        .to_vec();
        assert_eq!(
            super::credits_naming("IU".into(), credits.clone(), vec![]),
            [false, true, false, true, true]
        );
        assert_eq!(
            super::credits_naming("Mumford".into(), credits, vec!["mumford & sons".into()]),
            [false, false, false, true, false]
        );
    }

    #[test]
    fn spotify_search_queries_go_from_exact_to_forgiving() {
        let queries = super::spotify_search_queries(
            "Wildflower (with youjeen)".into(),
            Some("RM (feat. eAeon)".into()),
            Some("RM".into()),
        );
        assert_eq!(
            queries,
            ["track:Wildflower artist:RM", "Wildflower RM", "Wildflower"]
        );
        let queries = super::spotify_search_queries(
            "Say \"Hi\" - Live".into(),
            Some("Yeonjun".into()),
            Some("TOMORROW X TOGETHER".into()),
        );
        assert_eq!(
            queries,
            [
                "track:\"Say Hi\" artist:Yeonjun",
                "Say Hi Yeonjun",
                "Say Hi TOMORROW X TOGETHER",
                "Say Hi"
            ]
        );
    }

    use super::*;

    #[test]
    fn replaygain_wins_over_r128_and_r128_alone_counts_plus_5_db() {
        let both = TrackTags {
            replaygain_track: Some(-7.5),
            r128_track: Some(2.5),
            r128_album: Some(1.0),
            ..TrackTags::default()
        };
        let tags = from_track_tags(both, false);
        assert_eq!(tags.gain_track_db, Some(-7.5));
        // No album ReplayGain, but the file has ReplayGain: R128 still doesn't count.
        assert_eq!(tags.gain_album_db, None);

        let r128_only = TrackTags {
            r128_track: Some(-16.79),
            ..TrackTags::default()
        };
        let gain = from_track_tags(r128_only, false).gain_track_db.unwrap();
        assert!((gain - -11.79).abs() < 1e-9, "{gain}");
    }

    #[test]
    fn saved_albums_in_the_library() {
        let album = |title: &str, artist: &str, year, tracks, barcode: Option<&str>| AlbumFacts {
            title: title.into(),
            artists: vec![artist.into()],
            year,
            tracks,
            barcode: barcode.map(Into::into),
        };
        let library = vec![
            album("I've IVE", "IVE", Some(2023), 11, Some("8804775253576")),
            album("Love Yourself 結 'Answer'", "BTS", Some(2018), 25, None),
            album("Answer", "BTS", Some(2018), 25, Some("8809269509938")),
        ];
        let spotify = vec![
            // The same barcode, whatever the title says.
            album(
                "I've IVE (Deluxe)",
                "Someone",
                Some(2023),
                12,
                Some("8804775253576"),
            ),
            // The same title (an edition note in brackets doesn't matter) and about as many songs.
            album("Love Yourself 結 'Answer'", "BTS", Some(2018), 26, None),
            // Not in the library.
            album("MAP OF THE SOUL : 7", "BTS", Some(2020), 20, None),
            // The barcode says more than the title of an album before it.
            album(
                "Love Yourself 結 'Answer'",
                "BTS",
                Some(2018),
                25,
                Some("8809269509938"),
            ),
        ];
        assert_eq!(
            library_albums_for(library, spotify, String::new()),
            [Some(0), Some(1), None, Some(2)]
        );
    }

    /// The candidates leave nothing out, and the first of the surest is the one.
    #[test]
    fn albums_are_found_as_by_comparing_all() {
        let artists = [
            "IVE",
            "RM, IVE",
            "Tomorrow X Together",
            "TXT",
            "樂團",
            "!!!",
        ];
        let titles = ["Indigo", "Indigo (Deluxe)", "樂-STAR", "ROCK-STAR", "Lover"];
        let albums = |step: usize| -> Vec<AlbumFacts> {
            (0..60)
                .map(|i| i * step)
                .map(|i| AlbumFacts {
                    title: titles[i % titles.len()].into(),
                    artists: artists[i % artists.len()]
                        .split(", ")
                        .map(Into::into)
                        .collect(),
                    year: Some(2020 + (i % 3) as i32),
                    tracks: 8 + (i % 4) as u32,
                    barcode: [None, Some("0".into()), Some(format!("00{}", i % 7))][i % 3].clone(),
                })
                .collect()
        };
        let (library, spotify) = (albums(1), albums(7));
        let aliases = "TXT = Tomorrow X Together";
        let parsed = artists::Aliases::parse_lyrembed(aliases);
        let one_by_one: Vec<Option<u32>> = spotify
            .iter()
            .map(|album| {
                let sure = |i: u32| {
                    matching::same_album(&library[i as usize].facts(), &album.facts(), &parsed)
                };
                (0..library.len() as u32)
                    .filter_map(|i| Some((sure(i)?, i)))
                    .min_by_key(|&(by, _)| std::cmp::Reverse(by))
                    .map(|(_, i)| i)
            })
            .collect();
        assert!(one_by_one.iter().flatten().count() > 20);
        assert_eq!(
            library_albums_for(library, spotify, aliases.into()),
            one_by_one
        );
    }

    #[test]
    fn the_index_finds_by_isrc_and_by_title() {
        let song = |id, title: &str, format: &str, isrcs: &[&str]| LocalSong {
            track_id: id,
            title: title.into(),
            artist: Some("IVE".into()),
            album_artist: Some("IVE".into()),
            album: Some("I've IVE".into()),
            duration_ms: 180_000,
            isrcs: isrcs.iter().map(|&i| i.into()).collect(),
            format: format.into(),
        };
        let index = LibraryIndex::new(
            vec![
                song(1, "Kitsch", "MP3", &[]),
                song(2, "Kitsch", "FLAC", &[]),
                song(3, "I AM", "FLAC", &["KRA302300001", "KRA302300009"]),
            ],
            String::new(),
        );
        let remote = |title: &str, isrc: Option<&str>, duration_ms| RemoteSong {
            title: title.into(),
            artists: vec!["IVE".into()],
            album: None,
            duration_ms,
            isrc: isrc.map(Into::into),
        };
        let sure = |track_id| {
            Some(SongMatch {
                track_id,
                confidence: MatchConfidence::Sure,
            })
        };
        assert_eq!(
            index.find_all(vec![
                // The better file of two copies.
                remote("Kitsch", None, 181_000),
                // The ISRC, whatever the title says.
                remote("Something Else", Some("kra302300001"), 1),
                // Any of the song's ISRCs.
                remote("I AM (Remastered)", Some("KRA302300009"), 1),
                remote("Kitsch", None, 188_000),
                remote("Kitsch (Inst.)", None, 180_000),
            ]),
            [
                sure(2),
                sure(3),
                sure(3),
                Some(SongMatch {
                    track_id: 2,
                    confidence: MatchConfidence::Likely
                }),
                None
            ]
        );
    }

    #[test]
    fn artists_with_their_songs_on_other_albums() {
        let track = |id, path: &str, album: &str, album_artist: &str, artist: &str| GroupTrack {
            id,
            relative_path: path.into(),
            tags: Tags {
                title: Some(format!("Song {id}")),
                album: Some(album.into()),
                album_artist: Some(album_artist.into()),
                artist: Some(artist.into()),
                number: Some(u32::try_from(id).unwrap()),
                duration_ms: 200_000,
                ..Tags::default()
            },
            cover_key: None,
            added: 0,
        };
        let library = build_library(
            vec![
                track(1, "BTS/Album/01.flac", "Album", "BTS", "BTS"),
                track(2, "BTS/Album/02.flac", "Album", "BTS", "RM (feat. eAeon)"),
                track(3, "RM/Solo/01.flac", "Solo", "RM", "RM"),
                track(4, "VA/Mix/01.flac", "Mix", "Various Artists", "BTS"),
            ],
            String::new(),
        );
        let names: Vec<&str> = library.artists.iter().map(|a| a.name.as_str()).collect();
        assert_eq!(names, ["BTS", "RM"]);
        let rm = library.artists.iter().find(|a| a.name == "RM").unwrap();
        assert_eq!(rm.appears_on, [2]);
        assert_eq!(rm.albums.len(), 1);
        assert_eq!(rm.albums[0].role, "credit");
    }

    #[test]
    fn aliases_from_the_desktop_join_spellings() {
        let track = |id, path: &str, artist: &str| GroupTrack {
            id,
            relative_path: path.into(),
            tags: Tags {
                title: Some(format!("Song {id}")),
                album: Some(format!("Album {id}")),
                album_artist: Some(artist.into()),
                artist: Some(artist.into()),
                ..Tags::default()
            },
            cover_key: None,
            added: 0,
        };
        let tracks = vec![
            track(1, "A/1/01.flac", "TXT"),
            track(2, "A/2/01.flac", "TOMORROW X TOGETHER"),
        ];
        assert_eq!(
            build_library(tracks.clone(), String::new()).artists.len(),
            2
        );
        let joined = build_library(tracks, "  TOMORROW X TOGETHER = TXT\n".into());
        assert_eq!(joined.artists.len(), 1);
    }

    #[test]
    fn album_folders() {
        assert_eq!(album_folder("A/B/CD2/01 x.flac".into()), "A/B");
        assert_eq!(album_folder("A/B/01 x.flac".into()), "A/B");
        assert_eq!(album_folder("01 x.flac".into()), "");
    }

    #[test]
    fn grouping_keeps_disc_folders_together() {
        let track = |id, path: &str, disc, number| GroupTrack {
            id,
            relative_path: path.into(),
            tags: Tags {
                title: Some(format!("Song {id}")),
                album: Some("Album".into()),
                album_artist: Some("Artist".into()),
                disc: Some(disc),
                number: Some(number),
                duration_ms: 200_000,
                ..Tags::default()
            },
            cover_key: (id == 2).then(|| "f:cover".into()),
            added: 100 + id,
        };
        let library = build_library(
            vec![
                track(2, "Artist/Album/CD2/01 b.flac", 2, 1),
                track(1, "Artist/Album/CD1/01 a.flac", 1, 1),
                track(3, "Other/Single/01 c.flac", 1, 1),
            ],
            String::new(),
        );
        assert_eq!(library.albums.len(), 2);
        let album = library
            .albums
            .iter()
            .find(|a| a.track_ids.len() == 2)
            .unwrap();
        assert_eq!(album.track_ids, vec![1, 2]);
        assert_eq!(album.track_discs, vec![1, 2]);
        assert_eq!(album.artist_credit, "Artist");
        assert_eq!(album.cover_key.as_deref(), Some("f:cover"));
        assert_eq!(album.added, 101);
    }
}
