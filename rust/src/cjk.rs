//! Romanizing Japanese and Chinese lyrics on the phone (the owner's choice of 2026-11-25:
//! Android's transliteration read kanji as Chinese, so lines with kanji stayed without one).
//! Jewelcase Mobile's own, modelled on lyrembed's `text.py` (the desktop's romanizer): a line
//! is split into script runs; kana, and kanji with the kana around them, go to kakasi (a port
//! of pykakasi, lyrembed's engine, with its dictionary); Han in a song without kana goes to
//! pinyin (by pypinyin's author), with tone marks, or to Jyutping (`jyutping.rs`, rime-cantonese's
//! dictionary as lyrembed's ToJyutping) when the song is Cantonese ([reading]); Latin, Hangul
//! (Android romanizes it well) and everything else stay as they are. What lyrembed does and
//! this doesn't: telling Chinese from Japanese Han by the national character sets, and its
//! Korean romanizer.

use pinyin::ToPinyin;

/// A character's script class (lyrembed's `_char_class`).
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
enum Kind {
    /// Punctuation, digits, spaces, Latin: never changed.
    Keep,
    Hangul,
    Kana,
    Han,
    Other,
}

fn in_ranges(c: char, ranges: &[(u32, u32)]) -> bool {
    let code = c as u32;
    ranges
        .iter()
        .any(|&(low, high)| (low..=high).contains(&code))
}

const HANGUL: &[(u32, u32)] = &[
    (0x1100, 0x11FF),
    (0x3130, 0x318F),
    (0xA960, 0xA97F),
    (0xAC00, 0xD7A3),
];
const KANA: &[(u32, u32)] = &[
    (0x3040, 0x309F),
    (0x30A0, 0x30FF),
    (0x31F0, 0x31FF),
    (0xFF66, 0xFF9D),
];
const HAN: &[(u32, u32)] = &[(0x3400, 0x4DBF), (0x4E00, 0x9FFF), (0xF900, 0xFAFF)];
const MIDDLE_DOTS: &[char] = &['・', '･'];
const PROLONGED: &[char] = &['ー', 'ｰ'];

fn kind(c: char) -> Kind {
    if in_ranges(c, HANGUL) {
        Kind::Hangul
    } else if MIDDLE_DOTS.contains(&c) {
        // It separates names in Chinese and Korean lyrics too (lyrembed).
        Kind::Keep
    } else if in_ranges(c, KANA) || "ゝゞヽヾ".contains(c) {
        Kind::Kana
    } else if in_ranges(c, HAN) || c == '々' {
        Kind::Han
    } else if !c.is_alphabetic() || c.is_ascii() || is_latin(c) {
        Kind::Keep
    } else {
        Kind::Other
    }
}

fn is_latin(c: char) -> bool {
    matches!(c as u32, 0x00C0..=0x024F | 0x1E00..=0x1EFF)
}

/// Each character's class, the prolonged sound mark ー counting as kana only beside kana
/// (Chinese lyrics use it as a dash: lyrembed's `_char_classes`).
fn kinds(chars: &[char]) -> Vec<Kind> {
    let mut kinds: Vec<Kind> = chars.iter().map(|&c| kind(c)).collect();
    let marks: Vec<usize> = (0..chars.len())
        .filter(|&i| PROLONGED.contains(&chars[i]))
        .collect();
    for &i in &marks {
        kinds[i] = Kind::Keep;
    }
    for &i in &marks {
        let before = (0..i)
            .rev()
            .find(|&j| !PROLONGED.contains(&chars[j]))
            .map(|j| kinds[j]);
        let after = (i + 1..chars.len())
            .find(|&j| !PROLONGED.contains(&chars[j]))
            .map(|j| kinds[j]);
        if before == Some(Kind::Kana) || after == Some(Kind::Kana) {
            kinds[i] = Kind::Kana;
        }
    }
    kinds
}

/// How a song's Han characters are read.
#[derive(Clone, Copy, PartialEq, Eq, Debug, uniffi::Enum)]
pub enum HanReading {
    /// kakasi (kana in the lyrics, or a Japanese language tag).
    Japanese,
    /// Pīnyīn.
    Mandarin,
    /// Jyutping.
    Cantonese,
}

/// Characters only colloquial Cantonese writes (lyrembed's `_CANTONESE_CHARS`); Mandarin
/// never does. Most Cantopop is written in standard Chinese, so their absence says nothing.
const CANTONESE_CHARS: &str = "嘅咗喺啲冇嘢佢哋嚟睇嗰噉咁啱攞㗎搵揾諗谂瞓嘥唞喎冧嬲喐";
/// Two, so one quoted word in a Mandarin song doesn't make it Cantonese.
const CANTONESE_MIN: usize = 2;

/// Whether lyrics are written in colloquial Cantonese (lyrembed's `is_cantonese`).
pub fn cantonese(lines: &[String]) -> bool {
    lines
        .iter()
        .flat_map(|line| line.chars())
        .filter(|&c| CANTONESE_CHARS.contains(c))
        .take(CANTONESE_MIN)
        .count()
        >= CANTONESE_MIN
}

/// How the lyrics' Han reads, as lyrembed decides: kana make it Japanese, colloquial Cantonese
/// characters Cantonese; else the hint from the song's language tag or genres ("ja", "zh",
/// "yue": `Lyrics::han_hint`), and Mandarin without one.
pub fn reading(lines: &[String], hint: Option<&str>) -> HanReading {
    if japanese(lines) {
        HanReading::Japanese
    } else if cantonese(lines) {
        HanReading::Cantonese
    } else {
        match hint {
            Some("ja") => HanReading::Japanese,
            Some("yue") => HanReading::Cantonese,
            _ => HanReading::Mandarin,
        }
    }
}

/// Whether lyrics are Japanese where their Han could be either: any kana in them (lyrembed's
/// `contains_kana`, the first of its hints). Without kana, Han is read as Chinese.
pub fn japanese(lines: &[String]) -> bool {
    lines.iter().any(|line| {
        let chars: Vec<char> = line.chars().collect();
        kinds(&chars).contains(&Kind::Kana)
    })
}

/// Whether a line has anything [romanize] changes (kana or Han).
pub fn needs(line: &str) -> bool {
    line.chars()
        .any(|c| matches!(kind(c), Kind::Kana | Kind::Han))
}

/// The line romanized where it's kana or Han (its Han read as [reading] says), the rest as it
/// is; `None` when there was nothing to romanize.
pub fn romanize(line: &str, reading: HanReading) -> Option<String> {
    if !needs(line) {
        return None;
    }
    let chars: Vec<char> = line.chars().collect();
    let kinds = kinds(&chars);
    // Runs of one target: kanji reach kakasi together with their kana (見つけた, not 見 + つけた).
    let mut runs: Vec<(Option<Lang>, String)> = Vec::new();
    for (&c, &k) in chars.iter().zip(&kinds) {
        let target = match k {
            Kind::Kana => Some(Lang::Japanese),
            Kind::Han => Some(match reading {
                HanReading::Japanese => Lang::Japanese,
                HanReading::Mandarin => Lang::Chinese,
                HanReading::Cantonese => Lang::Cantonese,
            }),
            _ => None,
        };
        match runs.last_mut() {
            Some((t, text)) if *t == target => text.push(c),
            _ => runs.push((target, c.to_string())),
        }
    }
    let pieces: Vec<(String, bool)> = runs
        .into_iter()
        .map(|(target, text)| match target {
            Some(Lang::Japanese) => (japanese_run(&text), true),
            Some(Lang::Chinese) => (chinese_run(&text), true),
            Some(Lang::Cantonese) => (cantonese_run(&text), true),
            None => (latin_punctuation(&text), false),
        })
        .collect();
    let joined = join_pieces(&pieces);
    (joined != line).then_some(joined)
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
enum Lang {
    Japanese,
    Chinese,
    Cantonese,
}

/// Kana and kanji through kakasi, a stretch of kanji with the kana after it at a time. kakasi
/// spaces the kana a kanji's reading took from the rest ("mitsu ketayo"); lyrembed's
/// `_join_kakasi` glues such okurigana back ("mitsuketayo"), while a particle after a kanji
/// that took no kana keeps its space ("kimi no"). Kanji kakasi can't read go to pinyin, as in
/// lyrembed.
fn japanese_run(run: &str) -> String {
    let mut pieces: Vec<(String, bool)> = Vec::new();
    for (kanji, kana) in stretches(run) {
        pieces.push((stretch(&kanji, &kana), true));
    }
    join_pieces(&pieces)
}

/// The run as (kanji, kana after it) stretches; a run starting with kana has no kanji first.
fn stretches(run: &str) -> Vec<(String, String)> {
    let mut out: Vec<(String, String)> = Vec::new();
    for c in run.chars() {
        let han = kind(c) == Kind::Han;
        match out.last_mut() {
            Some((_, kana)) if !han => kana.push(c),
            Some((kanji, kana)) if han && kana.is_empty() => kanji.push(c),
            _ if han => out.push((c.to_string(), String::new())),
            _ => out.push((String::new(), c.to_string())),
        }
    }
    out
}

fn stretch(kanji: &str, kana: &str) -> String {
    let whole = words(&kakasi::convert(format!("{kanji}{kana}")).romaji);
    let mut text = whole.join(" ");
    if !kanji.is_empty() && !kana.is_empty() {
        // The kana's words as kakasi reads them alone; when the whole ends with them, the
        // kanji took none. Else the kanji's reading took the start of the first (okurigana):
        // that word is glued to it.
        let alone = words(&kakasi::convert(kana).romaji);
        let n = alone.len();
        if n > 0 && whole.len() > n && !whole.ends_with(&alone) {
            let first = whole.len() - n;
            if whole[first + 1..] == alone[1..] && alone[0].ends_with(whole[first].as_str()) {
                let mut glued = whole[..first - 1].to_vec();
                glued.push(format!("{}{}", whole[first - 1], whole[first]));
                glued.extend_from_slice(&whole[first + 1..]);
                text = glued.join(" ");
            }
        }
    }
    unreadable_to_pinyin(&text)
}

fn words(text: &str) -> Vec<String> {
    text.split_whitespace().map(str::to_owned).collect()
}

/// Han that kakasi left as it was (simplified Chinese forms, a few rare kanji): pinyin.
fn unreadable_to_pinyin(text: &str) -> String {
    let mut pieces: Vec<(String, bool)> = Vec::new();
    let mut plain = String::new();
    let mut han = String::new();
    for c in text.chars() {
        if kind(c) == Kind::Han {
            if !plain.is_empty() {
                pieces.push((std::mem::take(&mut plain), false));
            }
            han.push(c);
        } else {
            if !han.is_empty() {
                pieces.push((chinese_run(&std::mem::take(&mut han)), true));
            }
            plain.push(c);
        }
    }
    if !han.is_empty() {
        pieces.push((chinese_run(&han), true));
    }
    if !plain.is_empty() {
        pieces.push((plain, false));
    }
    join_pieces(&pieces)
}

/// Han as pinyin with tone marks, a syllable each (pypinyin's `Style.TONE`, as lyrembed).
fn chinese_run(run: &str) -> String {
    run.to_pinyin()
        .zip(run.chars())
        .map(|(p, c)| {
            p.map(|p| p.with_tone().to_owned())
                .unwrap_or_else(|| c.to_string())
        })
        .collect::<Vec<_>>()
        .join(" ")
}

/// Han as Jyutping, a syllable each: the run is split into words (`jyutping.rs`), which decide
/// a character's reading (行 reads hang4, but hong4 in 銀行). A character the dictionary doesn't
/// have goes to pinyin, as kanji kakasi can't read do.
fn cantonese_run(run: &str) -> String {
    crate::jyutping::segment(run)
        .into_iter()
        .map(|(word, reading)| reading.map_or_else(|| chinese_run(&word), str::to_owned))
        .collect::<Vec<_>>()
        .join(" ")
}

/// Full-width punctuation as a Latin line has it ("、" as ", "); lyrembed keeps it as it is,
/// which reads oddly between romanized words.
fn latin_punctuation(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    for c in text.chars() {
        match c {
            '、' | '，' => out.push_str(", "),
            '。' => out.push_str(". "),
            '！' => out.push_str("! "),
            '？' => out.push_str("? "),
            '：' => out.push_str(": "),
            '；' => out.push_str("; "),
            '　' => out.push(' '),
            '「' | '」' | '『' | '』' => out.push('"'),
            '（' => out.push_str(" ("),
            '）' => out.push_str(") "),
            '～' | '〜' => out.push('~'),
            _ => out.push(c),
        }
    }
    out
}

/// lyrembed's `_join_pieces`: a space where a romanized piece meets a word, the original
/// spacing elsewhere, no doubled spaces.
fn join_pieces(pieces: &[(String, bool)]) -> String {
    let mut out = String::new();
    let mut previous_converted = false;
    for (fragment, converted) in pieces {
        if fragment.is_empty() {
            continue;
        }
        if let (Some(last), Some(first)) = (out.chars().last(), fragment.chars().next())
            && (*converted || previous_converted)
            && last.is_alphanumeric()
            && first.is_alphanumeric()
        {
            out.push(' ');
        }
        out.push_str(fragment);
        previous_converted = *converted;
    }
    let mut collapsed = String::with_capacity(out.len());
    for c in out.chars() {
        if (c == ' ' || c == '\t') && collapsed.ends_with([' ', '\t']) {
            continue;
        }
        collapsed.push(c);
    }
    collapsed.trim_end().to_owned()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn ja(line: &str) -> String {
        romanize(line, HanReading::Japanese).unwrap()
    }

    #[test]
    fn okurigana_stay_with_their_kanji() {
        assert_eq!(ja("見つけたよ"), "mitsuketayo");
        assert_eq!(ja("夜に駆ける"), "yoru ni kakeru");
        assert_eq!(ja("東京タワーが見える"), "toukyou tawaa ga mieru");
        // A particle after a kanji that took no kana keeps its space.
        assert_eq!(ja("学校へ行く"), "gakkou he iku");
    }

    #[test]
    fn latin_punctuation_and_hangul_stay() {
        assert_eq!(ja("Hello 世界!"), "Hello sekai!");
        assert_eq!(ja("ありがとう、さようなら"), "arigatou, sayounara");
        // Hangul is left for Android's romanization.
        assert_eq!(ja("사랑 愛"), "사랑 ai");
        assert_eq!(romanize("Just English", HanReading::Japanese), None);
        assert_eq!(romanize("사랑해", HanReading::Japanese), None);
    }

    #[test]
    fn han_without_kana_is_chinese() {
        let lines = vec!["我爱你".to_owned(), "中国".to_owned()];
        assert!(!japanese(&lines));
        assert_eq!(reading(&lines, None), HanReading::Mandarin);
        assert_eq!(
            romanize("我爱你", reading(&lines, None)).unwrap(),
            "wǒ ài nǐ"
        );
        assert!(japanese(&["夜に駆ける".to_owned(), "東京".to_owned()]));
        // In Japanese, Han kakasi can't read (simplified forms) becomes pinyin.
        assert_eq!(ja("爱"), "ài");
    }

    fn lines(text: &[&str]) -> Vec<String> {
        text.iter().map(|&line| line.to_owned()).collect()
    }

    #[test]
    fn cantonese_reads_in_jyutping() {
        let canto = |line: &str| romanize(line, HanReading::Cantonese).unwrap();
        assert_eq!(canto("我愛你"), "ngo5 oi3 nei5");
        // Words decide a character's reading.
        assert_eq!(canto("銀行門前"), "ngan4 hong4 mun4 cin4");
        assert_eq!(canto("音樂響起"), "jam1 ngok6 hoeng2 hei2");
        assert_eq!(canto("佢話唔鍾意你"), "keoi5 waa6 m4 zung1 ji3 nei5");
        // Latin and punctuation as with the others.
        assert_eq!(
            canto("Baby 我愛你，好嗎？"),
            "Baby ngo5 oi3 nei5, hou2 maa1?"
        );
    }

    #[test]
    fn the_reading_follows_kana_colloquial_characters_and_the_hint() {
        let standard = lines(&["我們一起", "走過的路"]);
        assert_eq!(reading(&standard, None), HanReading::Mandarin);
        assert_eq!(reading(&standard, Some("zh")), HanReading::Mandarin);
        assert_eq!(reading(&standard, Some("yue")), HanReading::Cantonese);
        assert_eq!(reading(&standard, Some("ja")), HanReading::Japanese);
        // Two colloquial characters outweigh "zh"; one doesn't.
        let colloquial = lines(&["我哋一齊", "佢唔知"]);
        assert_eq!(reading(&colloquial, Some("zh")), HanReading::Cantonese);
        assert_eq!(reading(&lines(&["我哋一齊"]), None), HanReading::Mandarin);
        // Kana first.
        assert_eq!(
            reading(&lines(&["東京の夜", "佢哋"]), Some("yue")),
            HanReading::Japanese
        );
    }

    #[test]
    fn the_prolonged_mark_is_kana_only_beside_kana() {
        assert!(!japanese(&["中国ー台湾".to_owned()]));
        assert!(japanese(&["タワー".to_owned()]));
    }
}
