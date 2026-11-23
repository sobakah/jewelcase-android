//! A rough transliteration of Hangul (Revised Romanization, without its sound changes) and
//! kana (Hepburn) into Latin letters, to tell whether another version's Latin line is a
//! romanization of a line or something else (a translation). Jewelcase Mobile's own; not for
//! showing. Han characters (kanji, hanzi) have no reading here and are left out.

const INITIALS: [&str; 19] = [
    "g", "kk", "n", "d", "tt", "r", "m", "b", "pp", "s", "ss", "", "j", "jj", "ch", "k", "t", "p",
    "h",
];
const MEDIALS: [&str; 21] = [
    "a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa", "wae", "oe", "yo", "u", "wo", "we",
    "wi", "yu", "eu", "ui", "i",
];
const FINALS: [&str; 28] = [
    "", "k", "k", "k", "n", "n", "n", "t", "l", "k", "m", "l", "l", "l", "p", "l", "m", "p", "p",
    "t", "t", "ng", "t", "t", "k", "t", "p", "t",
];

/// Hiragana from あ (U+3042) to ん (U+3093), in order; small kana and the voiced ones included.
const KANA: [&str; 83] = [
    "a", "a", "i", "i", "u", "u", "e", "e", "o", "o", // ぁ-お
    "ka", "ga", "ki", "gi", "ku", "gu", "ke", "ge", "ko", "go", // か-ご
    "sa", "za", "shi", "ji", "su", "zu", "se", "ze", "so", "zo", // さ-ぞ
    "ta", "da", "chi", "ji", "", "tsu", "zu", "te", "de", "to", "do", // た-ど (っ empty)
    "na", "ni", "nu", "ne", "no", // な-の
    "ha", "ba", "pa", "hi", "bi", "pi", "fu", "bu", "pu", "he", "be", "pe", "ho", "bo",
    "po", // は-ぽ
    "ma", "mi", "mu", "me", "mo", // ま-も
    "ya", "ya", "yu", "yu", "yo", "yo", // ゃ-よ
    "ra", "ri", "ru", "re", "ro", // ら-ろ
    "wa", "wa", "i", "e", "o", "n", // ゎ-ん
];

/// The Latin letters a romanization of `text` would have (lowercase; Latin letters in `text`
/// kept, punctuation and Han characters left out).
pub fn rough_romanization(text: &str) -> String {
    let mut out = String::new();
    let mut double_next = false;
    for c in text.chars() {
        let code = c as u32;
        let piece: String = match code {
            0xAC00..=0xD7A3 => {
                let index = code - 0xAC00;
                let (initial, rest) = (index / (21 * 28), index % (21 * 28));
                format!(
                    "{}{}{}",
                    INITIALS[initial as usize],
                    MEDIALS[(rest / 28) as usize],
                    FINALS[(rest % 28) as usize]
                )
            }
            // Katakana to hiragana, then the table.
            0x30A1..=0x30F3 | 0x3041..=0x3093 => {
                let hiragana = if code >= 0x30A1 { code - 0x60 } else { code };
                match hiragana {
                    // っ: the next consonant doubles.
                    0x3063 => {
                        double_next = true;
                        continue;
                    }
                    // ゃゅょ after an i-kana: きゃ → kya, しゃ → sha.
                    0x3083 | 0x3085 | 0x3087 if out.ends_with('i') => {
                        out.pop();
                        let vowel = &KANA[(hiragana - 0x3041) as usize][1..];
                        if out.ends_with("sh") || out.ends_with("ch") || out.ends_with('j') {
                            vowel.to_owned()
                        } else {
                            format!("y{vowel}")
                        }
                    }
                    _ => KANA[(hiragana - 0x3041) as usize].to_owned(),
                }
            }
            _ if c.is_ascii_alphabetic() => c.to_ascii_lowercase().to_string(),
            _ if c.is_alphabetic() && !c.is_ascii() && is_latin_letter(c) => {
                c.to_lowercase().collect()
            }
            _ => continue,
        };
        if double_next {
            if let Some(first) = piece.chars().next().filter(|f| !"aeiou".contains(*f)) {
                out.push(first);
            }
            double_next = false;
        }
        out.push_str(&piece);
    }
    out
}

fn is_latin_letter(c: char) -> bool {
    matches!(c as u32, 0x00C0..=0x024F | 0x1E00..=0x1EFF)
}

/// Whether `c` is a character this module can read (Hangul or kana).
pub fn readable(c: char) -> bool {
    matches!(c as u32, 0xAC00..=0xD7A3 | 0x3041..=0x3093 | 0x30A1..=0x30F3)
}

/// Lowercase Latin letters of `text`, accents dropped to their base letter where simple.
pub fn letters(text: &str) -> String {
    text.chars()
        .filter_map(|c| match c {
            'a'..='z' => Some(c),
            'A'..='Z' => Some(c.to_ascii_lowercase()),
            'ā' | 'â' | 'á' | 'à' | 'Ā' => Some('a'),
            'ē' | 'ê' | 'é' | 'è' | 'Ē' => Some('e'),
            'ī' | 'î' | 'í' | 'ì' | 'Ī' => Some('i'),
            'ō' | 'ô' | 'ó' | 'ò' | 'ŏ' | 'Ō' => Some('o'),
            'ū' | 'û' | 'ú' | 'ù' | 'ŭ' | 'Ū' => Some('u'),
            _ => None,
        })
        .collect()
}

/// Letter pairs, counted, for comparing.
pub fn bigrams(letters: &str) -> std::collections::HashMap<(char, char), usize> {
    let chars: Vec<char> = letters.chars().collect();
    let mut counts = std::collections::HashMap::new();
    for pair in chars.windows(2) {
        *counts.entry((pair[0], pair[1])).or_insert(0) += 1;
    }
    counts
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hangul_and_kana_roughly() {
        assert_eq!(rough_romanization("사랑해"), "saranghae");
        assert_eq!(rough_romanization("다시 만나요!"), "dasimannayo");
        assert_eq!(rough_romanization("별 빛"), "byeolbit");
        assert_eq!(rough_romanization("Baby 너를"), "babyneoreul");
        assert_eq!(rough_romanization("きっと"), "kitto");
        assert_eq!(rough_romanization("しゃしん"), "shashin");
        assert_eq!(rough_romanization("きょう"), "kyou");
        assert_eq!(rough_romanization("カメラ"), "kamera");
        // Kanji have no reading here.
        assert_eq!(rough_romanization("空の色"), "no");
    }
}
