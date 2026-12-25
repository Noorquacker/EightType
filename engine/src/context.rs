//! What fits the words before: pairs that proved right or wrong, and phrases the user typed earlier. All words are in lower case.

use std::collections::{BTreeMap, HashMap, HashSet, VecDeque};
use std::fmt::Write;

use crate::sort::sort_vec;
use crate::tuning;

#[derive(Clone, Copy, Debug, Default)]
struct Counts {
    meant: i32,
    corrected: i32,
}

/// Counts how often a word was meant and how often it was corrected, by the word or the two words before it: "before word", or
/// "before that|before word"
#[derive(Clone, Debug, Default)]
pub struct CorrectionMemory(BTreeMap<String, Counts>);

fn key(before_that: Option<&str>, before: &str, word: &str) -> String {
    before_that.map_or_else(|| format!("{before} {word}"), |that| format!("{that}|{before} {word}"))
}

impl CorrectionMemory {
    /// From 0.75 for a word that is always corrected here to 1.25 for one that others are corrected to
    pub fn factor(&self, before_that: Option<&str>, before: &str, word: &str) -> f32 {
        let mut sum = 0.0;
        let mut found = 0;
        for key in [Some(key(None, before, word)), before_that.map(|that| key(Some(that), before, word))].into_iter().flatten() {
            let c = self.0.get(&key).copied().unwrap_or_default();
            let total = c.meant + c.corrected;
            if total <= 0 {
                continue;
            }
            let share = c.meant as f32 / total as f32 + -0.5;
            let sure = total as f32 / 3.0;
            let weight = if sure > 1.0 { 0.25 } else { sure * 0.25 }; // three observations are enough
            sum += weight * (share + share) + 1.0;
            found += 1;
        }
        if found > 0 { sum / found as f32 } else { 1.0 }
    }

    /// The word was meant, or it was not.
    pub fn reinforce(&mut self, before_that: Option<&str>, before: &str, word: &str, meant: bool) {
        let c = self.0.entry(key(before_that, before, word)).or_default();
        *(if meant { &mut c.meant } else { &mut c.corrected }) += 1;
        if c.meant + c.corrected > 16 {
            // Old habits fade.
            c.meant = (c.meant as f32 * 0.666) as i32;
            c.corrected = (c.corrected as f32 * 0.666) as i32;
        }
    }

    pub fn save(&self, out: &mut String) {
        for (pair, c) in &self.0 {
            let _ = writeln!(out, "{pair}\t{}\t{}", c.meant, c.corrected);
        }
        out.push('\n');
    }

    pub fn load<'a>(&mut self, lines: impl Iterator<Item = &'a str>) {
        self.0.clear();
        for line in lines {
            let mut fields = line.split('\t');
            if let (Some(pair), Some(meant), Some(corrected)) = (fields.next(), fields.next(), fields.next()) {
                let count = |text: &str| text.trim().parse().unwrap_or(0).clamp(0, 16);
                self.0.insert(pair.to_owned(), Counts { meant: count(meant), corrected: count(corrected) });
            }
        }
    }
}

pub fn ends_sentence(token: &str) -> bool {
    matches!(token, "." | "?" | "!")
}

/// Splits text into words, and . ? ! for ends of sentences.
pub fn tokens(text: &str) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    let mut open = false;
    for c in text.chars() {
        let inside = !c.is_ascii() || c.is_ascii_alphanumeric() || c == '\'' || c == '-';
        if inside {
            match out.last_mut().filter(|_| open) {
                Some(word) => word.push(c),
                None => out.push(c.to_string()),
            }
        } else if matches!(c, '.' | '?' | '!') && out.last().is_some_and(|t| !ends_sentence(t)) {
            // Several in a row are one end.
            out.push(c.to_string());
        }
        open = inside;
    }
    out
}

/// The text the user typed, to find out how phrases went on
#[derive(Clone, Debug, Default)]
pub struct PhraseHistory {
    ids: HashMap<String, usize>,
    words: Vec<String>,
    /// Of each word, the latest last
    positions: Vec<VecDeque<usize>>,
    tokens: VecDeque<usize>,
    /// The position of the first token that is still there
    first: usize,
}

impl PhraseHistory {
    const CAPACITY: usize = 200_000;
    const POSITIONS: usize = 20;

    fn end(&self) -> usize {
        self.first + self.tokens.len()
    }

    fn token(&self, position: usize) -> &str {
        &self.words[self.tokens[position - self.first]]
    }

    pub fn add(&mut self, token: &str) {
        if token.is_empty() {
            return;
        }
        let end = self.end();
        let id = match self.ids.get(token) {
            Some(&id) => id,
            None => {
                self.ids.insert(token.to_owned(), self.words.len());
                self.words.push(token.to_owned());
                self.positions.push(VecDeque::new());
                self.words.len() - 1
            }
        };
        let positions = &mut self.positions[id];
        positions.push_back(end);
        if positions.len() > PhraseHistory::POSITIONS {
            positions.pop_front();
        }
        self.tokens.push_back(id);
        if self.tokens.len() > PhraseHistory::CAPACITY {
            self.tokens.pop_front();
            self.first += 1;
        }
    }

    pub fn save(&self, out: &mut String) {
        for &t in &self.tokens {
            out.push_str(&self.words[t]);
            out.push('\n');
        }
        out.push('\n');
    }

    pub fn load<'a>(&mut self, lines: impl Iterator<Item = &'a str>) {
        *self = PhraseHistory::default();
        lines.for_each(|token| self.add(token));
    }
}

#[derive(Clone, Debug, PartialEq)]
pub struct Phrase {
    pub words: Vec<String>,
    /// The number of words before that were the same, and a bit for recent ones
    pub score: f32,
}

/// What may come after some words
#[derive(Clone, Debug, Default)]
pub struct Expectations {
    all: Vec<Phrase>,
    confidence: BTreeMap<String, f32>,
}

/// Tokens before the cursor that matter
const CONTEXT: usize = 7;

impl Expectations {
    /// `before` holds the tokens in front of the cursor. `whole` tells that they reach back to the start of a paragraph.
    pub fn new(history: &PhraseHistory, before: &[String], whole: bool) -> Expectations {
        let whole = whole && before.len() <= CONTEXT;
        let before = &before[before.len().saturating_sub(CONTEXT)..];
        // How many words the sentence has so far, if that is known
        let since_end = before.iter().rev().position(|t| ends_sentence(t)).or(whole.then_some(before.len()));

        // Every word before the cursor tells its latest positions. Rare ones find phrases that are longer ago.
        let mut places = Vec::new();
        for (back, token) in before.iter().rev().enumerate() {
            let Some(&id) = history.ids.get(token) else { break };
            places.extend(history.positions[id].iter().rev().map(|p| p + back));
        }
        let mut seen = HashSet::new();
        let mut e = Expectations::default();
        for at in places {
            if at >= history.first && at + 1 < history.end() && seen.insert(at) {
                e.consider(history, before, since_end, at);
            }
        }
        e.all = sort_vec(e.all, |a, b| a.score > b.score);
        e
    }

    /// The text after a place in the history that is like this one
    fn consider(&mut self, history: &PhraseHistory, before: &[String], since_end: Option<usize>, at: usize) {
        let back = at - history.first;
        let earlier = |i: usize| (i <= back).then(|| history.token(at - i));
        let same = before.iter().rev().enumerate().take_while(|&(i, t)| earlier(i) == Some(t)).count();
        if same == 0 {
            return;
        }
        // Where the sentence starts, among the words that are the same or a bit further back
        let start = (0..before.len().max(same + 1)).map_while(earlier).position(ends_sentence);

        let mut words: Vec<String> = Vec::new();
        let mut characters = 0;
        for i in at + 1..history.end().min(at + 7) {
            let next = history.token(i);
            if ends_sentence(next) {
                if next != "." {
                    words.push(next.to_owned());
                }
                break;
            }
            if i == at + 1 && same > 1 {
                const CONFIDENCE: [f32; 6] = [0.5, 1.0, 2.0, 3.0, 5.0, 8.0];
                *self.confidence.entry(next.to_owned()).or_insert(0.0) += CONFIDENCE[same.min(7) - 2];
            }
            characters += next.chars().count();
            if characters > 30 {
                break;
            }
            words.push(next.to_owned());
        }
        if words.first().is_none_or(|w| ends_sentence(w)) {
            return;
        }
        let mut score = same as f32 + (at as i64 - history.end() as i64) as f32 / 200_000.0;
        if start.is_some() && start == since_end {
            score += 0.5;
        }
        self.all.push(Phrase { words, score });
    }

    /// From 1 up to 2.7, for a word and the one after it if two are typed at once
    pub fn factor(&self, word: &str, second: Option<&str>) -> f32 {
        let mut sum = 0.0;
        for p in self.all.iter().filter(|p| p.words[0] == word) {
            let square = p.score * p.score;
            sum += square;
            if second.is_some() && p.words.get(1).map(String::as_str) == second {
                sum += square + square;
            }
        }
        tuning::PHRASE_FACTOR.at(sum)
    }

    /// Weights from 0 to 1 for the search. Needs at least two words before that are the same.
    pub fn words(&self) -> BTreeMap<String, f32> {
        self.confidence.iter().map(|(word, &c)| (word.clone(), tuning::PHRASE_CONFIDENCE.at(c))).collect()
    }

    /// To be offered before anything is typed, best first. None is the beginning of another one.
    pub fn phrases(&self) -> Vec<Phrase> {
        let mut longest: Vec<&Phrase> = self.all.iter().collect();
        longest.sort_by(|a, b| b.words.len().cmp(&a.words.len()).then(b.score.total_cmp(&a.score)));
        let mut out: Vec<Phrase> = Vec::new();
        for p in longest {
            match out.iter_mut().find(|o| o.words.starts_with(&p.words)) {
                Some(longer) => longer.score = longer.score.max(p.score),
                None => out.push(p.clone()),
            }
        }
        out.sort_by(|a, b| b.score.total_cmp(&a.score));
        out
    }
}
