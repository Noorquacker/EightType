//! Completes words. What the fingers did so far is taken for the beginning of one, and swiped as roughly as whole words are.

use std::collections::{BTreeMap, VecDeque};
use std::fmt::Write;

use crate::coverage::DirectionCoverage;
use crate::dictionary::{Dictionary, ROOT, TriePath, Word, spell};
use crate::keys::{Geometry, WILDCARD, key_area};
use crate::math::{max, min};
use crate::numbers::{number, precise};
use crate::search::Candidate;
use crate::sort::sort_vec;
use crate::timeline::{Spot, Timeline};
use crate::tuning;
use crate::word_coverage::{LetterWindow, WordCoverage};

struct Beginning {
    /// Of the dictionary
    node: u32,
    /// The letters of this node that belong to it
    letters: usize,
    text: Vec<u8>,
    /// How well the fingers cover it: 0.66 to 1
    quality: f32,
}

/// From so many letters on the words of a search are better beginnings.
const LONG_BEGINNING: f32 = 4.5;
const MOST_BEGINNINGS: usize = 21;

#[derive(Clone, Debug, PartialEq)]
pub struct Completion {
    pub text: String,
    /// About 0.3 to 1 for a word used lately, less for others
    pub score: f32,
}

/// Directions in which the fingers came to a stop, from this and the other finger
fn directions_to(t: &Timeline, p: &Spot, keyboard: &Geometry) -> DirectionCoverage {
    let mut c = DirectionCoverage::default();
    for from in t.spots_of(&t.stops).filter(|from| from.index != p.index) {
        let weight = if from.finger == p.finger {
            let letters = p.finger_soft_index - from.finger_soft_index;
            if !(letters < 2.5 && -0.1 < letters) {
                continue;
            }
            tuning::DIRECTION_SAME_FINGER.at(letters)
        } else {
            let letters = p.soft_index - from.soft_index;
            if !(letters < 2.5 && -1.0 < letters) {
                continue;
            }
            tuning::DIRECTION_OTHER_FINGER.at(letters) * tuning::DIRECTION_RECENCY.at((p.time - from.time) as f32)
        };
        if weight > 0.01 {
            let width = tuning::DIRECTION_WIDTH.at(keyboard.unit_distance(p.smoothed, from.smoothed));
            c.record(p.smoothed - from.smoothed, width, weight);
        }
    }
    c
}

struct BeginningFinder<'a> {
    timeline: &'a Timeline,
    dictionary: &'a Dictionary,
    keyboard: &'a Geometry,
    keys: WordCoverage<'a>,
    stops: Vec<DirectionCoverage>,
    /// By letter, filled on demand
    directions: Vec<DirectionCoverage>,
    found: Vec<Beginning>,
}

/// The beginnings of words that the whole gesture may stand for, best first. For short ones, up to four letters or so
fn beginnings(timeline: &Timeline, dictionary: &Dictionary, keyboard: &Geometry) -> Vec<Beginning> {
    let stops = timeline.spots_of(&timeline.stops).map(|p| directions_to(timeline, p, keyboard)).collect();
    let keys = WordCoverage::new(timeline);
    let mut finder = BeginningFinder { timeline, dictionary, keyboard, keys, stops, directions: Vec::new(), found: Vec::new() };
    finder.visit(ROOT, 0.0, 0.0);
    sort_vec(finder.found, |a, b| a.quality > b.quality)
}

impl BeginningFinder<'_> {
    /// Directions in which the n-th letter may be reached
    fn directions(&mut self, n: usize) -> &DirectionCoverage {
        let t = self.timeline;
        while self.directions.len() <= n {
            let mut c = DirectionCoverage::default();
            let window = LetterWindow::new(t, self.directions.len());
            let first = t.all.first().map_or(0.0, |&p| t.spots[p].soft_index);
            for (p, directions) in t.spots_of(&t.stops).zip(&self.stops) {
                let d = (p.soft_index - first).abs();
                let w = window.weight(d);
                if w > 0.01 {
                    c.merge(directions, w);
                }
                if window.is_past(d) {
                    break;
                }
            }
            self.directions.push(c);
        }
        &self.directions[n]
    }

    fn direction_coverage(&mut self, from: u8, to: u8, n: usize) -> f32 {
        let keyboard = self.keyboard;
        let directions = self.directions(n);
        let mut best = -1.0;
        for a in keyboard.keys.iter().filter(|k| k.letter == from) {
            for b in keyboard.keys.iter().filter(|k| k.letter == to) {
                best = max(best, max(directions.of(b.center - a.center), 0.0));
            }
        }
        if best < 0.0 { 1.0 } else { best }
    }

    fn visit(&mut self, index: u32, mut sum: f32, mut weight: f32) {
        let dictionary = self.dictionary;
        let node = dictionary.node(index);
        let mut before = if index == ROOT { None } else { dictionary.node(node.parent).letters().last().copied() };
        for (i, &letter) in node.letters().iter().enumerate() {
            let n = node.depth as usize + i;
            // Letters the fingers still have
            let left = (self.timeline.last_soft_index + 1.0) - n as f32;
            let share = min(left, 1.0);
            // Nobody swipes an apostrophe, but it may be in the rest of the word.
            if share < 0.01 || letter == WILDCARD {
                return;
            }
            let mut covered = key_area(letter).map_or(-1.0, |area| self.keys.at_letter(n).of(area));
            if let Some(before) = before {
                let direction = self.direction_coverage(before, letter, n);
                if direction < 0.2 {
                    return;
                }
                covered *= direction;
            }
            let needed = [0.67, 0.5].get(n).copied().unwrap_or(0.4);
            if left > 0.99 && covered < needed {
                return;
            }
            weight += share;
            sum += covered;
            if sum / weight < 0.66 {
                return;
            }
            let letters = weight as i32 as f32;
            if left < 1.5 && letters > 0.01 {
                let text = dictionary.spelling(index)[..=n].to_vec();
                self.found.push(Beginning { node: index, letters: i + 1, text, quality: sum / letters });
            }
            if left < 1.02 {
                return;
            }
            before = Some(letter);
        }
        for &child in dictionary.children(node) {
            self.visit(child, sum, weight);
        }
    }
}

#[derive(Clone, Debug)]
struct Use {
    word: String,
    spelling: Vec<u8>,
    time: f64,
}

#[derive(Clone, Debug, Default)]
struct Stem {
    uses: VecDeque<Use>,
    deleted: Option<Use>,
}

/// The words used last, for every beginning of up to three letters
#[derive(Clone, Debug, Default)]
pub struct RecentWords(BTreeMap<Vec<u8>, Stem>);

impl RecentWords {
    pub const PER_STEM: usize = 12;

    pub fn used(&mut self, word: &str, now: f64) {
        let spelling = spell(word);
        if spelling.len() <= 3 {
            return; // nothing to complete
        }
        for n in 1..=3 {
            let uses = &mut self.0.entry(spelling[..n].to_vec()).or_default().uses;
            uses.retain(|u| u.word != word);
            uses.push_back(Use { word: word.to_owned(), spelling: spelling.clone(), time: now });
            if uses.len() > RecentWords::PER_STEM {
                uses.pop_front();
            }
        }
    }

    /// The word is deleted again. If it has just been used, that does not count. It is still offered, until another one is deleted:
    /// maybe only its ending was wrong.
    pub fn deleted(&mut self, word: &str, now: f64) {
        let spelling = spell(word);
        if spelling.len() <= 3 {
            return;
        }
        for n in 1..=3 {
            let Some(stem) = self.0.get_mut(&spelling[..n]) else { continue };
            if let Some(i) = stem.uses.iter().position(|u| u.word == word && now - u.time < 5.0) {
                stem.deleted = stem.uses.remove(i);
            }
        }
    }

    /// Words that begin like this, in the order of their use, and the one deleted last
    pub fn find(&self, beginning: &[u8], quality: f32, now: f64) -> Vec<Completion> {
        let Some(stem) = self.0.get(&beginning[..beginning.len().min(3)]) else { return Vec::new() };
        let all = stem.uses.iter().chain(&stem.deleted).filter(|u| u.spelling.starts_with(beginning));
        let completion = |u: &Use| Completion { text: u.word.clone(), score: tuning::AGE_OF_USE.at((now - u.time).abs() as f32) * quality };
        all.map(completion).collect()
    }

    pub fn save(&self, out: &mut String) {
        // Longer stems remember words that are longer ago.
        let mut all: Vec<(f64, &str)> = self.0.values().flat_map(|s| &s.uses).map(|u| (u.time, &*u.word)).collect();
        all.sort_by(|a, b| a.0.total_cmp(&b.0).then(a.1.cmp(b.1)));
        all.dedup();
        for (time, word) in all {
            let _ = writeln!(out, "{word}\t{}", precise(time));
        }
        out.push('\n');
    }

    pub fn load<'a>(&mut self, lines: impl Iterator<Item = &'a str>) {
        self.0.clear();
        for (word, time) in lines.filter_map(|line| line.split_once('\t')) {
            self.used(word, number(time).unwrap_or(0.0));
        }
    }
}

/// `words` are the results of the search for the same gesture, best first. They are not offered again if they came first.
pub fn complete(
    t: &Timeline,
    dictionary: &Dictionary,
    keyboard: &Geometry,
    recent: &RecentWords,
    words: &[Candidate],
    most: usize,
    now: f64,
) -> Vec<Completion> {
    let mut out = Vec::new();
    let mut collect = |beginning: &[u8], quality: f32, node: u32, letters: usize| {
        out.extend(recent.find(beginning, quality, now));
        // Other words count for less, by how common they are.
        let whole = letters < dictionary.node(node).letters().len();
        add_words_below(dictionary, node, whole, quality, &mut out);
    };
    if t.last_soft_index < LONG_BEGINNING {
        for b in beginnings(t, dictionary, keyboard).iter().take(MOST_BEGINNINGS) {
            collect(&b.text, b.quality, b.node, b.letters);
        }
    } else {
        for c in words.iter().filter(|c| c.split.is_none() && words[0].score * 0.76 < c.score) {
            let spelling = spell(&c.text);
            let mut path = TriePath::new(dictionary);
            if spelling.iter().all(|&l| path.advance(l)) {
                collect(&spelling, 1.0, path.node_index(), path.letters_of_node());
            }
        }
    }
    out.sort_by(|a, b| b.score.total_cmp(&a.score));
    let mut best: Vec<Completion> = Vec::new();
    for c in out {
        if best.len() == most {
            break;
        }
        if words.first().is_none_or(|w| w.text != c.text) && best.iter().all(|b| b.text != c.text) {
            best.push(c);
        }
    }
    best
}

fn add_words_below(dictionary: &Dictionary, index: u32, whole: bool, quality: f32, out: &mut Vec<Completion>) {
    let node = dictionary.node(index);
    if whole {
        for w in dictionary.words_of(node).iter().filter(|w| !w.has(Word::DISABLED)) {
            out.push(Completion { text: w.text.clone(), score: 0.4 * quality * (f32::from(w.score) / 255.0) * quality });
        }
    }
    for &child in dictionary.children(node) {
        add_words_below(dictionary, child, true, quality, out);
    }
}
