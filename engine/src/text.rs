//! Letter case, and what else turns a word of the dictionary into text.

use crate::dictionary::Word;

/// Letters whose capital is so many before them, or right before them if every other one is a capital (0).
const CASE_RANGES: [(u32, u32, i32); 28] = [
    (0x61, 0x7a, 32),
    (0xe0, 0xf6, 32),
    (0xf8, 0xfe, 32),
    (0xff, 0xff, -121),
    (0x101, 0x12f, 0),
    (0x133, 0x137, 0),
    (0x13a, 0x148, 0),
    (0x14b, 0x177, 0),
    (0x17a, 0x17e, 0),
    (0x1ce, 0x1dc, 0),
    (0x1dd, 0x1dd, 79),
    (0x1df, 0x1ef, 0),
    (0x201, 0x21f, 0),
    (0x223, 0x233, 0),
    (0x3ac, 0x3ac, 38),
    (0x3ad, 0x3af, 37),
    (0x3b1, 0x3c1, 32),
    (0x3c3, 0x3cb, 32),
    (0x3cc, 0x3cc, 64),
    (0x3cd, 0x3ce, 63),
    (0x430, 0x44f, 32),
    (0x450, 0x45f, 80),
    (0x461, 0x481, 0),
    (0x48b, 0x4bf, 0),
    (0x4c2, 0x4ce, 0),
    (0x4d1, 0x52f, 0),
    (0x1e01, 0x1e95, 0),
    (0x1ea1, 0x1eff, 0),
];

/// Latin (but not the letters of only African languages), Greek and Cyrillic.
pub fn to_upper(c: char) -> char {
    match c {
        '\u{131}' => return 'I',
        '\u{3c2}' => return '\u{3a3}',
        _ => {}
    }
    let code = c as u32;
    let upper = CASE_RANGES.iter().find(|r| (r.0..=r.1).contains(&code)).map(|&(first, _, distance)| match distance {
        0 if (code - first) % 2 == 0 => code - 1,
        0 => code,
        _ => code.wrapping_add_signed(-distance),
    });
    upper.and_then(char::from_u32).unwrap_or(c)
}

pub fn to_lower(c: char) -> char {
    if c == '\u{130}' {
        return 'i';
    }
    let code = c as u32;
    for &(first, last, distance) in &CASE_RANGES {
        if distance != 0 {
            let lower = code.wrapping_add_signed(distance);
            if (first..=last).contains(&lower) {
                return char::from_u32(lower).unwrap_or(c);
            }
        } else if first <= code + 1 && code < last && (code + 1 - first) % 2 == 0 {
            return char::from_u32(code + 1).unwrap_or(c);
        }
    }
    c
}

pub fn upper(text: &str) -> String {
    text.chars().map(to_upper).collect()
}

pub fn lower(text: &str) -> String {
    text.chars().map(to_lower).collect()
}

/// With ’ for '.
pub fn curly(text: &str) -> String {
    text.replace('\'', "\u{2019}")
}

pub fn straight(text: &str) -> String {
    let char = |c| match c {
        '\u{2018}' | '\u{2019}' => '\'',
        '\u{201c}' | '\u{201d}' => '"',
        _ => c,
    };
    text.chars().map(char).collect()
}

/// For comparisons: in lower case and with straight quotes.
pub fn standard(text: &str) -> String {
    lower(&straight(text))
}

fn with_first_capital(text: &str) -> String {
    let mut chars = text.chars();
    chars.next().map(to_upper).into_iter().chain(chars).collect()
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Shift {
    None,
    /// The next letter is a capital.
    Next,
    Lock,
}

/// The word as it is written: "London", "NATO", or whatever its flags say.
pub fn written(word: &Word, shift: Shift) -> String {
    let (all, first, lower_too) = (word.has(Word::ALL_CAPITALS), word.has(Word::FIRST_CAPITAL), word.has(Word::LOWER_CASE_TOO));
    if shift == Shift::Lock || (all && !first && !lower_too) {
        upper(&word.text)
    } else if (first && !lower_too) || shift == Shift::Next {
        with_first_capital(&word.text)
    } else {
        word.text.clone()
    }
}

/// The reverse, for new words: moves capitals from the text to the flags if they follow a pattern.
pub fn as_word(text: &str) -> Word {
    let mut word = Word { text: lower(text), ..Word::default() };
    if word.text == text {
        return word;
    }
    if upper(text) == text && text.chars().nth(1).is_some() {
        word.flags = Word::ALL_CAPITALS;
    } else if with_first_capital(&word.text) == text {
        word.flags = Word::FIRST_CAPITAL;
    } else {
        word.text = text.to_owned(); // iPhone
    }
    word
}

/// Whether a sentence starts after this text, so that the next word gets a capital. Quotes and brackets may be in between.
pub fn starts_sentence(text_before: &str) -> bool {
    text_before
        .trim_end_matches(|c| " \t\u{a0}\"'()[]\u{2018}\u{2019}\u{201c}\u{201d}".contains(c))
        .chars()
        .next_back()
        .is_none_or(|c| "\n\r.!?".contains(c))
}

/// What is only written right after another word, such as 'll and unlike 'cause.
pub fn is_ending(word: &str) -> bool {
    matches!(straight(word).as_str(), "'s" | "'d" | "'m" | "'t" | "'ll" | "'re" | "'ve")
}
