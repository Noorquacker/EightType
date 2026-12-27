//! Learns words, and how common they are, from what the user types, keeps and corrects.
//!
//! All times are in seconds and have to come from a clock that goes on between sessions, as unused words are dropped by age.

use std::collections::{BTreeMap, BTreeSet};
use std::fmt::Write;

use crate::dictionary::{Dictionary, Word};
use crate::math::clamp;
use crate::numbers::{number, precise};
use crate::text::as_word;

const DAY: f64 = 86400.0;
/// For a word nobody uses any more
const ERASE_AFTER: f64 = 20.0;
/// Time to think again after a correction
const BALANCE_AFTER: f64 = 7.0;
const BALANCE: f32 = 0.025;
const PICK: f32 = 0.12;
/// Half as common as the most common words
const NEW_SCORE: u8 = 127;
const POINTS_TO_LEARN: u32 = 9;
const MOST_PENDING: usize = 260;

fn share(score: u8) -> f32 {
    f32::from(score) / 255.0
}

/// The score of a word after it proved more or less common than thought. Words with (almost) none are switched off.
fn shifted(score: u8, by: f32) -> u8 {
    if by < 0.001 && share(score) < 0.02 { score } else { (clamp(share(score) + by, 0.25, 1.0) * 255.0) as u8 }
}

/// Letters, with an apostrophe or hyphen between them
fn can_learn(word: &str) -> bool {
    let joints = word.chars().filter(|c| c.is_ascii() && !c.is_ascii_alphabetic());
    !word.is_empty() && joints.clone().count() <= 1 && joints.clone().all(|c| c == '\'' || c == '-')
}

/// A new word on probation
#[derive(Clone, Debug, Default)]
struct Pending {
    /// Whether each was sure
    uses: Vec<bool>,
    last_use: f64,
    /// If there are no uses left
    erase_at: f64,
}

impl Pending {
    fn points(&self) -> u32 {
        self.uses.iter().map(|&sure| if sure { 3 } else { 1 }).sum()
    }

    fn expiry(&self) -> f64 {
        let days = match self.points() {
            0 => 0.0,
            1..=3 => 7.0,
            4 => 14.0,
            5 => 21.0,
            6 => 30.0,
            _ => 40.0,
        };
        self.last_use + days * DAY
    }
}

#[derive(Clone, Copy, Debug, Default)]
struct Balance {
    direction: i32,
    since: f64,
}

/// A word that is not as it was in the word list: rated, learned, or on probation
#[derive(Clone, Debug)]
pub struct ChangedWord {
    pub word: Word,
    /// On the way to being learned, 0 if it is known for good
    pub points: u32,
    /// The user said something about it.
    pub locked: bool,
}

/// Words may have any case here. New ones are learned with their capitals.
#[derive(Clone, Debug, Default)]
pub struct WordLearner {
    pending: BTreeMap<String, Pending>,
    balances: BTreeMap<String, Balance>,
    picked: BTreeMap<String, f64>,
    /// To be saved
    changed: BTreeMap<String, u8>,
    locked: BTreeSet<String>,
}

/// How the dictionary has it
fn key(dictionary: &Dictionary, text: &str) -> String {
    dictionary.find(text).map_or_else(|| as_word(text).text, |w| w.text.clone())
}

impl WordLearner {
    pub const VOTE: f32 = 0.1;

    /// Whether the word is new and on probation
    pub fn is_pending(&self, dictionary: &Dictionary, word: &str) -> bool {
        self.pending.contains_key(&key(dictionary, word))
    }

    pub fn points(&self, dictionary: &Dictionary, word: &str) -> u32 {
        self.pending.get(&key(dictionary, word)).map_or(0, Pending::points)
    }

    /// The user typed the word and went on. An unknown one is on probation: it can be swiped from now on, and stays if it is used
    /// more often. `sure`: it was chosen or tapped on purpose, which counts three times as much.
    pub fn used(&mut self, dictionary: &mut Dictionary, word: &str, sure: bool, now: f64) {
        let text = key(dictionary, word);
        let pending = self.pending.contains_key(&text);
        if !can_learn(&text) || (!pending && dictionary.find(&text).is_some()) {
            return;
        }
        if !pending {
            dictionary.add(Word { score: NEW_SCORE, ..as_word(word) });
        }
        let p = self.pending.entry(text.clone()).or_default();
        p.uses.push(sure);
        p.last_use = now;
        if p.points() >= POINTS_TO_LEARN {
            self.pending.remove(&text);
            self.changed.insert(text, NEW_SCORE);
        }
        // Makes room. The word with the least time left goes.
        while self.pending.len() > MOST_PENDING {
            let Some(oldest) = self.pending.iter().min_by(|a, b| a.1.expiry().total_cmp(&b.1.expiry())).map(|(w, _)| w.clone()) else {
                return;
            };
            self.erase(dictionary, &oldest);
        }
    }

    /// The word was deleted again. Takes back what is still waiting, too.
    pub fn deleted(&mut self, dictionary: &Dictionary, word: &str, now: f64) {
        let text = key(dictionary, word);
        self.picked.remove(&text);
        if let Some(p) = self.pending.get_mut(&text) {
            p.uses.pop();
            if p.uses.is_empty() {
                p.erase_at = now + ERASE_AFTER;
            }
        }
    }

    /// The user replaced a word by another suggestion, or deleted it and typed another one instead.
    pub fn corrected(&mut self, dictionary: &Dictionary, from: &str, to: &str, now: f64) {
        let (from, to) = (key(dictionary, from), key(dictionary, to));
        if from != to {
            self.weigh(from, -1, now);
            self.weigh(to, 1, now);
        }
    }

    /// Going back and forth between two words comes to nothing.
    fn weigh(&mut self, word: String, direction: i32, now: f64) {
        let b = self.balances.entry(word.clone()).or_default();
        b.direction += direction;
        b.since = now;
        if b.direction == 0 {
            self.balances.remove(&word);
        }
    }

    /// The user picked the word although others were rated higher. If it stays, it was rated too low.
    pub fn picked(&mut self, dictionary: &Dictionary, word: &str, now: f64) {
        let Some(w) = dictionary.find(word) else { return };
        if share(w.score) < 0.5 && !self.pending.contains_key(&w.text) {
            self.picked.entry(w.text.clone()).or_insert(now);
        }
    }

    fn rate(&mut self, dictionary: &mut Dictionary, word: &str, score: u8) {
        dictionary.set_score(word, score);
        self.changed.insert(word.to_owned(), score);
    }

    fn shift(&mut self, dictionary: &mut Dictionary, word: &str, by: f32) {
        if let Some(p) = self.pending.get_mut(word) {
            if by < 0.0 {
                p.uses.pop();
            }
            return;
        }
        let Some(score) = dictionary.find(word).map(|w| w.score) else { return };
        if !self.locked.contains(word) {
            self.rate(dictionary, word, shifted(score, by));
        }
    }

    /// From now on only the user changes the score.
    fn lock(&mut self, word: &str) {
        self.balances.remove(word);
        self.picked.remove(word);
        self.locked.insert(word.to_owned());
    }

    /// Makes sure that the word is known for good, and changes its score.
    fn say(&mut self, dictionary: &mut Dictionary, word: &str, score: impl Fn(u8) -> u8) {
        let text = key(dictionary, word);
        if self.pending.contains_key(&text) || dictionary.find(&text).is_none() {
            self.learn(dictionary, word);
        }
        let old = dictionary.find(&text).map_or(NEW_SCORE, |w| w.score);
        self.rate(dictionary, &text, score(old));
        self.lock(&text);
    }

    pub fn vote(&mut self, dictionary: &mut Dictionary, word: &str, by: f32) {
        self.say(dictionary, word, |old| shifted(old, by));
    }

    /// It becomes one of the common words.
    pub fn favor(&mut self, dictionary: &mut Dictionary, word: &str) {
        const COMMON: u8 = 191;
        self.say(dictionary, word, |old| old.max(COMMON));
    }

    /// It is never suggested again. A new word stays in the dictionary for that, or it would be learned the next time.
    pub fn exile(&mut self, dictionary: &mut Dictionary, word: &str) {
        let text = key(dictionary, word);
        self.pending.remove(&text);
        if dictionary.find(&text).is_none() {
            dictionary.add(as_word(word));
        }
        self.rate(dictionary, &text, 0);
        self.lock(&text);
    }

    /// Learns the word for good, to be written like this: "word", "Word" or "WORD". One that is known already is as common as before,
    /// and typing goes on to change that.
    pub fn learn(&mut self, dictionary: &mut Dictionary, written: &str) {
        let old = key(dictionary, written);
        let new = self.pending.remove(&old).is_some();
        let known = dictionary.find(&old).map(|w| w.score).filter(|&score| score > 0 && !new);
        let word = Word { score: known.unwrap_or(NEW_SCORE), ..as_word(written) };
        let locked = self.locked.remove(&old);
        if old != word.text {
            // It was "iPhone", which is another text.
            self.changed.remove(&old);
            self.balances.remove(&old);
            self.picked.remove(&old);
        }
        self.changed.insert(word.text.clone(), word.score);
        if locked || known.is_none() {
            self.lock(&word.text);
        }
        dictionary.add(word);
    }

    fn erase(&mut self, dictionary: &mut Dictionary, word: &str) {
        dictionary.remove(word);
        self.pending.remove(word);
    }

    /// In alphabetical order
    pub fn changed(&self, dictionary: &Dictionary) -> Vec<ChangedWord> {
        let mut found = BTreeMap::new();
        for text in self.changed.keys() {
            if let Some(w) = dictionary.find(text) {
                found.insert(text, ChangedWord { word: w.clone(), points: 0, locked: self.locked.contains(text) });
            }
        }
        for (text, p) in self.pending.iter().filter(|(_, p)| !p.uses.is_empty()) {
            if let Some(w) = dictionary.find(text) {
                found.insert(text, ChangedWord { word: w.clone(), points: p.points(), locked: false });
            }
        }
        found.into_values().collect()
    }

    /// Carries out what has waited for long enough to be meant. To be called now and then
    pub fn update(&mut self, dictionary: &mut Dictionary, now: f64) {
        let mut due = Vec::new();
        self.balances.retain(|word, b| {
            let wait = b.since + BALANCE_AFTER >= now;
            if !wait {
                due.push((word.clone(), if b.direction > 0 { BALANCE } else { -BALANCE }));
            }
            wait
        });
        self.picked.retain(|word, &mut since| {
            let wait = since + BALANCE_AFTER >= now;
            if !wait {
                due.push((word.clone(), PICK));
            }
            wait
        });
        for (word, by) in due {
            self.shift(dictionary, &word, by);
        }
        let unused: Vec<String> =
            self.pending.iter().filter(|(_, p)| p.uses.is_empty() && p.erase_at < now).map(|(w, _)| w.clone()).collect();
        for word in unused {
            self.erase(dictionary, &word);
        }
    }

    /// Words learned and changed scores, and words on probation
    pub fn save(&self, dictionary: &Dictionary, out: &mut String) {
        let flags = |word: &str| dictionary.find(word).map_or(0, |w| w.flags);
        for (word, score) in &self.changed {
            let locked = if self.locked.contains(word) { "\tlocked" } else { "" };
            let _ = writeln!(out, "{word}\t{score}\t{}{locked}", flags(word));
        }
        out.push('\n');
        for (word, p) in self.pending.iter().filter(|(_, p)| !p.uses.is_empty()) {
            let uses: String = p.uses.iter().map(|&sure| if sure { '3' } else { '1' }).collect();
            let _ = writeln!(out, "{word}\t{}\t{}\t{uses}", precise(p.last_use), flags(word));
        }
        out.push('\n');
    }

    pub fn load_changed<'a>(&mut self, dictionary: &mut Dictionary, lines: impl Iterator<Item = &'a str>) {
        for line in lines {
            let mut fields = line.split('\t');
            let (Some(word), Some(score), Some(flags)) = (fields.next(), fields.next().and_then(number), fields.next().and_then(number))
            else {
                continue;
            };
            if word.is_empty() {
                continue;
            }
            let score = score.clamp(0.0, 255.0) as u8;
            self.changed.insert(word.to_owned(), score);
            // How it is written may have changed as well.
            dictionary.add(Word { text: word.to_owned(), score, flags: flags as u32 });
            if fields.next().is_some() {
                self.locked.insert(word.to_owned());
            }
        }
    }

    pub fn load_pending<'a>(&mut self, dictionary: &mut Dictionary, lines: impl Iterator<Item = &'a str>) {
        for line in lines {
            let mut fields = line.split('\t');
            let (Some(word), Some(last_use), Some(flags), Some(uses)) =
                (fields.next(), fields.next().and_then(number), fields.next().and_then(number), fields.next())
            else {
                continue;
            };
            if word.is_empty() || uses.trim().is_empty() {
                continue;
            }
            if !dictionary.set_score(word, NEW_SCORE) {
                dictionary.add(Word { text: word.to_owned(), score: NEW_SCORE, flags: flags as u32 });
            }
            let uses = uses.trim().chars().map(|c| c == '3').collect();
            self.pending.insert(word.to_owned(), Pending { uses, last_use, erase_at: 0.0 });
        }
    }
}

/// Words that come out when another one is meant, again and again, although the two are not alike. For words in
/// [`crate::text::standard`].
#[derive(Clone, Debug, Default)]
pub struct Misreadings {
    /// The latest last
    replacements: BTreeMap<String, Vec<String>>,
    waiting: Vec<Misreading>,
}

#[derive(Clone, Debug)]
struct Misreading {
    /// None if the word was meant.
    from: Option<String>,
    to: String,
    until: f64,
}

impl Misreadings {
    const REMEMBERED: usize = 10;

    /// The user deleted `from` and typed `to`, which had not been among the suggestions.
    pub fn corrected(&mut self, from: String, to: String, now: f64) {
        let (a, b) = (from.chars().count() as f32, to.chars().count() as f32);
        let ratio = a / b;
        // Much shorter or longer ones are other words, not misread ones.
        if a > 1.1 && b > 1.1 && ratio > 0.66 && ratio < 1.4 && from != to {
            self.waiting.push(Misreading { from: Some(from), to, until: now + BALANCE_AFTER });
        }
    }

    /// The word was meant, so it does not stand for others any more.
    pub fn used(&mut self, word: String, now: f64) {
        self.waiting.push(Misreading { from: None, to: word, until: now + 1.0 });
    }

    pub fn deleted(&mut self, word: &str) {
        self.waiting.retain(|w| w.to != word);
    }

    pub fn update(&mut self, now: f64) {
        let (due, waiting) = std::mem::take(&mut self.waiting).into_iter().partition(|w| now >= w.until);
        self.waiting = waiting;
        let due: Vec<Misreading> = due;
        for w in due {
            self.replacements.remove(&w.to);
            if let Some(from) = w.from {
                let all = self.replacements.entry(from).or_default();
                all.push(w.to);
                if all.len() > Misreadings::REMEMBERED {
                    all.remove(0);
                }
            }
        }
    }

    /// What to offer if this word comes out: what it was replaced with most often, twice at least.
    pub fn meant_by(&self, word: &str) -> Vec<String> {
        let mut counts: BTreeMap<&str, usize> = BTreeMap::new();
        for r in self.replacements.get(word).into_iter().flatten() {
            *counts.entry(r).or_insert(0) += 1;
        }
        let most = counts.values().copied().max().unwrap_or(0);
        counts.into_iter().filter(|&(_, count)| count == most && count >= 2).map(|(r, _)| r.to_owned()).collect()
    }

    pub fn save(&self, out: &mut String) {
        for (word, all) in &self.replacements {
            let _ = writeln!(out, "{word}\t{}", all.join("\t"));
        }
        out.push('\n');
    }

    pub fn load<'a>(&mut self, lines: impl Iterator<Item = &'a str>) {
        self.replacements.clear();
        for line in lines {
            let mut fields = line.split('\t').map(str::to_owned);
            let Some(word) = fields.next() else { continue };
            let all: Vec<String> = fields.take(Misreadings::REMEMBERED).collect();
            if !all.is_empty() {
                self.replacements.insert(word, all);
            }
        }
    }
}
