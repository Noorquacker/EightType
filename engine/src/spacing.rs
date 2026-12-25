//! Spaces around words and punctuation, so that hardly any have to be typed. A space after a word only is inserted when it turns out
//! to be needed: what follows may be a comma.

use crate::text::is_ending;

const DOUBLE_SPACE: f64 = 0.4;

/// What to do at the cursor
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Edit {
    /// Characters before the cursor, first
    pub remove: i32,
    pub insert: String,
}

impl Edit {
    fn insert(text: impl Into<String>) -> Edit {
        Edit { remove: 0, insert: text.into() }
    }
}

#[derive(Clone, Debug, Default)]
pub struct Spacing {
    pending: bool,
    /// When a space was typed
    last_space: Option<f64>,
}

fn is_space(c: char) -> bool {
    matches!(c, ' ' | '\t'..='\r' | '\u{a0}')
}

fn is_letter(c: char) -> bool {
    c.is_ascii_alphabetic() || (c >= '\u{c0}' && !('\u{2000}'..'\u{2c00}').contains(&c) && c < '\u{e000}')
}

/// After these a word goes on.
fn joins(c: char) -> bool {
    "'-\u{2018}\u{2019}".contains(c)
}

/// Whether the last double quote has no partner yet
fn in_quotes(before: &str) -> bool {
    before.chars().fold(false, |open, c| match c {
        '\u{201c}' => true,
        '\u{201d}' | '\n' => false,
        '"' => !open,
        _ => open,
    })
}

impl Spacing {
    /// `before` is the text before the cursor, or the end of it.
    pub fn word(&mut self, before: &str, word: &str) -> Edit {
        let space = if self.space_before_word(before, word) { " " } else { "" };
        self.reset();
        self.pending = true;
        Edit::insert(format!("{space}{word}"))
    }

    /// Whether that will start with a space, to show the word while it is typed
    pub fn space_before_word(&self, before: &str, word: &str) -> bool {
        self.pending && !is_ending(word) && before.chars().next_back().is_some_and(|last| !is_space(last) && !joins(last))
    }

    /// The space bar. Twice in a row ends the sentence.
    pub fn space(&mut self, before: &str, now: f64) -> Edit {
        if let Some(text) = before.strip_suffix(' ').filter(|_| self.last_space.is_some_and(|last| now - last < DOUBLE_SPACE)) {
            self.reset();
            let ends_word = text.chars().next_back().is_some_and(|c| !is_space(c) && !"!,-.:;?".contains(c));
            return if ends_word { Edit { remove: 1, insert: ". ".to_owned() } } else { Edit::insert(" ") };
        }
        self.pending = false;
        self.last_space = Some(now);
        Edit::insert(" ")
    }

    /// Punctuation, digits, symbols; not letters
    pub fn character(&mut self, before: &str, c: char) -> Edit {
        let last = before.chars().next_back();
        let pending = self.pending && last.is_some_and(|c| !is_space(c));
        let after_own_space = last == Some(' ') && self.last_space.is_some();
        let space = if pending { " " } else { "" };
        self.reset();
        match c {
            '!' | ',' | '.' | '?' => {
                // The space typed after a word is not wanted before these.
                self.pending = true;
                Edit { remove: i32::from(after_own_space), insert: c.to_string() }
            }
            '0'..='9' => {
                self.pending = true;
                // 3.14 and 10:30, but "yes, 5"
                let inside = before.strip_suffix([',', '.', ':']).is_some_and(|b| b.ends_with(|c: char| c.is_ascii_digit()));
                let apart = last.is_some_and(|l| is_letter(l) || (pending && !inside && !l.is_ascii_digit() && !joins(l)));
                Edit::insert(format!("{}{c}", if apart { " " } else { "" }))
            }
            '"' if in_quotes(before) => {
                self.pending = true;
                Edit::insert('\u{201d}')
            }
            '"' => Edit::insert(format!("{space}\u{201c}")),
            '\'' => Edit::insert(if last.is_none_or(is_space) { '\u{2018}' } else { '\u{2019}' }),
            '(' | '[' | '{' | '&' => {
                self.pending = c == '&';
                Edit::insert(format!("{space}{c}"))
            }
            _ => {
                self.pending = ")]};:%".contains(c);
                Edit::insert(c)
            }
        }
    }

    /// The cursor moved, or something was deleted.
    pub fn reset(&mut self) {
        *self = Spacing::default();
    }

    /// Something else that is like a word was inserted, such as an emoji.
    pub fn expect(&mut self) {
        self.pending = true;
    }
}
