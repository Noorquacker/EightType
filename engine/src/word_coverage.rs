//! How well the fingers cover the letters of a word, before any path through it is tried. The search uses it to leave out whole
//! branches of the dictionary.

use crate::coverage::KeyCoverage;
use crate::dictionary::{Dictionary, ROOT};
use crate::hash::NumberMap;
use crate::keys::{WILDCARD, key_area};
use crate::math::{max, min};
use crate::timeline::{TimeMap, Timeline};
use crate::tuning;

#[derive(Clone, Copy)]
struct IndexRange {
    from: f32,
    at: f32,
    to: f32,
}

/// How far letter n may be from its place
fn spread(n: f32, per: f32) -> f32 {
    min((n / per).powf(0.9), (f64::from((n * 0.3).powf(0.65)) + 1.3) as f32)
}

/// Soft indexes at which letter n may be: wider for later letters, and at least what the fingers do in 0.25 s.
fn letter_range(t: &Timeline, letter: usize) -> IndexRange {
    let n = letter as f32;
    let spread = spread(n, 1.5);
    let most = (n * 0.4).powf(0.65);
    let time = t.time_at_index.at(n);
    let from = t.index_at_time.extrapolate(time + -0.25);
    let to = t.index_at_time.extrapolate(time + 0.25);
    IndexRange {
        from: min(min(max(from, n - (most + 1.5)), n - spread), n + -0.1),
        at: n,
        to: max(max(min(to, n + most + 1.5), n + spread), n + 0.1),
    }
}

/// The stops that may be the n-th letter (from 0), by their soft index: 1 in the middle, 0.5 at the ends of the range.
pub struct LetterWindow {
    range: IndexRange,
    weight: TimeMap,
}

impl LetterWindow {
    pub fn new(timeline: &Timeline, letter: usize) -> LetterWindow {
        LetterWindow::of(letter_range(timeline, letter))
    }

    fn of(range: IndexRange) -> LetterWindow {
        let mut weight = TimeMap::default();
        weight.set(range.from + -0.5, 0.0);
        weight.set(range.from, 0.5);
        weight.set(range.at, 1.0);
        weight.set(range.to, 0.5);
        weight.set(range.to + 0.5, 0.0);
        LetterWindow { range, weight }
    }

    pub fn weight(&self, index: f32) -> f32 {
        if self.range.from + -0.5 <= index { self.weight.at(index) } else { 0.0 }
    }

    pub fn is_past(&self, index: f32) -> bool {
        index >= self.range.to + 0.5
    }
}

/// Uncovered letters count for more.
#[derive(Clone, Copy, Default)]
struct CoverageMean {
    sum: f32,
    weight: f32,
}

impl CoverageMean {
    fn add_with(&mut self, coverage: f32, penalty: f32, full: f32) {
        let w = (full - coverage).powf(0.6) * penalty + 1.0;
        self.sum += coverage * w;
        self.weight += w;
    }

    fn add(&mut self, coverage: f32) {
        self.add_with(coverage, 5.0, 1.0);
    }
}

#[derive(Clone, Copy, Default)]
struct NodeCoverage {
    score: f32,
    mean: CoverageMean,
}

const SLOTS: usize = 21;
const LETTERS_PER_ARC: f32 = 1.587_301_6;

/// How many letters around a stop are looked at, by the length of the word
fn look_around(length: usize) -> usize {
    match length {
        0 => 4,
        1 => 0,
        2..=4 => 1,
        5..=7 => 2,
        8..=10 => 3,
        _ => 4,
    }
}

pub struct WordCoverage<'t> {
    timeline: &'t Timeline,
    pub predicted_length: f32,
    /// Along the word, whatever its length
    slots: Vec<KeyCoverage>,
    /// By the last letter
    end: KeyCoverage,
    /// Around each letter, filled on demand
    letters: Vec<KeyCoverage>,
    slide_letters: Vec<KeyCoverage>,
    nodes: NumberMap<u32, NodeCoverage>,
    pub best_node: f32,
}

impl<'t> WordCoverage<'t> {
    pub fn new(timeline: &'t Timeline) -> WordCoverage<'t> {
        let mut last = [-1.0f32; 2];
        for p in timeline.spots_of(&timeline.stops) {
            let l = &mut last[usize::from(p.finger != 1)];
            *l = max(*l, p.finger_soft_index);
        }
        let mut c = WordCoverage {
            timeline,
            predicted_length: last[0] + last[1] + 2.0,
            slots: vec![KeyCoverage::default(); SLOTS],
            end: KeyCoverage::default(),
            letters: Vec::new(),
            slide_letters: Vec::new(),
            nodes: NumberMap::default(),
            best_node: 0.0,
        };
        let length = timeline.last_soft_index;
        for p in timeline.spots_of(&timeline.all) {
            for (i, slot) in c.slots.iter_mut().enumerate() {
                let i = i as f32;
                let narrow = tuning::SLOT_WIDTH.at(i * length / 20.0);
                let at = i / (SLOTS - 1) as f32 * length;
                let w = tuning::SLOT_WEIGHT.at((p.soft_index_near(at) - at).abs() * narrow);
                if w > 0.01 {
                    p.record_keys(slot, w);
                }
            }
        }
        if let Some(end) = timeline.spots_of(&timeline.all).next_back() {
            // A finger that got to the last letter early waits there for the other one.
            for p in timeline.spots_of(&timeline.stops).filter(|p| p.last_soft_index > end.soft_index) {
                p.record_keys(&mut c.end, 1.0);
            }
            for p in timeline.spots_of(&timeline.all).rev() {
                let d = p.soft_distance(end).abs();
                if (p.soft_index - end.soft_index).abs() > 1.5 && d > 1.5 {
                    break;
                }
                let w = tuning::LAST_LETTER.at(d);
                if w > 0.01 {
                    p.record_keys(&mut c.end, w);
                }
            }
        }
        c
    }

    /// Keys covered around the n-th letter (from 0)
    pub fn at_letter(&mut self, n: usize) -> &KeyCoverage {
        while self.letters.len() <= n {
            let mut c = KeyCoverage::default();
            let n = self.letters.len();
            let window = LetterWindow::new(self.timeline, n);
            let first = self.timeline.all.first().map_or(0.0, |&p| self.timeline.spots[p].soft_index);
            for p in self.timeline.spots_of(&self.timeline.all) {
                let d = (p.soft_index - first).abs();
                let w = window.weight((p.soft_index_near(first + n as f32) - first).abs());
                if w > 0.01 {
                    p.record_keys(&mut c, w);
                }
                if window.is_past(d) {
                    break;
                }
            }
            self.letters.push(c);
        }
        &self.letters[n]
    }

    /// With one finger only: letters evenly spread along its way
    fn at_letter_of_slow_slide(&mut self, n: usize) -> &KeyCoverage {
        while self.slide_letters.len() <= n {
            let mut c = KeyCoverage::default();
            let n = self.slide_letters.len() as f32;
            let w = spread(n, 1.3);
            let (from, to) = (min(n - w, n - 0.1), max(n + w, n + 0.1));
            let window = LetterWindow::of(IndexRange { from: from * LETTERS_PER_ARC, at: n * LETTERS_PER_ARC, to: to * LETTERS_PER_ARC });
            for p in self.timeline.spots_of(&self.timeline.all) {
                let w = window.weight(p.arc_index);
                if w > 0.01 {
                    p.record_keys(&mut c, w);
                }
                if window.is_past(p.arc_index) {
                    break;
                }
            }
            self.slide_letters.push(c);
        }
        &self.slide_letters[n]
    }

    /// Of the letter in `area` as the n-th (from 1) of a word with `length` letters
    fn of_letter(&self, n: usize, length: usize, area: usize) -> f32 {
        let last = SLOTS as i32 - 1;
        let slot = |if_single: f32| {
            let at = if length > 1 { (n - 1) as f32 / (length - 1) as f32 } else { if_single };
            ((at * last as f32) as i32).clamp(0, last)
        };
        let (to, mut i) = (slot(0.0), slot(1.0));
        // Words shorter than the fingers' way are suspicious, much longer ones too.
        let mut excess = self.predicted_length - length as f32;
        if excess < -5.0 {
            excess = -5.0 - excess;
        }
        let w = if excess > 0.0 { excess.sqrt() * -0.3 + 1.0 } else { 1.0 };
        let mut best = 0.0;
        loop {
            let slot = i.min(last);
            best = max(best, w * self.slots[slot as usize].of(area));
            if slot >= to {
                return best;
            }
            i = slot + 2;
        }
    }

    /// How well the word explains every stop of the fingers.
    fn of_stops(&self, spelling: &[u8]) -> f32 {
        if spelling.is_empty() {
            return 1.0;
        }
        let t = self.timeline;
        let around = look_around(spelling.len());
        let last = t.stops.last().map_or(0.0, |&p| t.spots[p].soft_index);
        // Of its own, and with the help of the neighbours
        let slot = |p: &crate::timeline::Spot| {
            let place = |index: f32| {
                let at = if t.end >= f64::from(0.01f32) && last != 0.0 { index / last } else { 0.0 };
                (((spelling.len() - 1) as f32 * at) as i32).min(spelling.len() as i32 - 1)
            };
            let from = (place(p.soft_index) - around as i32).max(0) as usize;
            let to = ((place(p.last_soft_index) + around as i32 + 1).max(0) as usize).min(spelling.len());
            let own = spelling[from.min(to)..to].iter().fold(0.0, |best, &c| max(best, p.letter_coverage(c)));
            (own, own)
        };
        let mut slots: Vec<(f32, f32)> = t.spots_of(&t.stops).map(slot).collect();
        let mut mean = CoverageMean::default();
        for (i, p) in t.spots_of(&t.stops).enumerate() {
            // A stop that need not be a letter may lean on its neighbour, and the other way round.
            if let Some(next) = p.in_stroke.next.filter(|_| p.letter_weight < 0.99) {
                let next = t.spots[next].stop_index;
                slots[i].1 = max(slots[i].1, (1.0 - p.letter_weight) * slots[next].0);
                slots[next].1 = max(slots[next].1, (1.0 - p.letter_weight) * slots[i].0);
            }
            mean.add_with(slots[i].1, 9.0, 1.02);
        }
        (mean.sum / mean.weight).powf(0.9)
    }

    /// Whether a word may end after `length` letters.
    fn of_ending(&self, length: usize) -> f32 {
        tuning::TOO_SHORT.at(self.predicted_length - length as f32)
    }

    /// How promising the words below a node are; 0 if its letters are not covered. Parents have to be asked for first.
    pub fn of_node(&mut self, dictionary: &Dictionary, index: u32) -> f32 {
        if let Some(known) = self.nodes.get(&index) {
            return known.score;
        }
        let node = dictionary.node(index);
        let mut c = NodeCoverage { score: 1.0, mean: CoverageMean::default() };
        if index != ROOT
            && let Some(parent) = self.nodes.get(&node.parent)
        {
            c.mean = parent.mean;
        }
        for (i, &letter) in node.letters().iter().enumerate() {
            let Some(area) = key_area(letter) else { continue };
            let n = node.depth as usize + i;
            let mut covered = self.at_letter(n).of(area);
            if self.timeline.single_stroke() {
                covered = max(covered, self.at_letter_of_slow_slide(n).of(area));
            }
            c.mean.add(covered);
        }
        if (c.mean.sum + 2.0) / (c.mean.weight + 2.0) < 0.62 {
            c.score = 0.0;
        } else if node.depth > 0 {
            c.score = self.of_inner_node(dictionary, index, c);
            self.best_node = max(self.best_node, c.score);
        }
        self.nodes.insert(index, c);
        c.score
    }

    fn of_inner_node(&mut self, dictionary: &Dictionary, index: u32, mut c: NodeCoverage) -> f32 {
        let node = dictionary.node(index);
        let spelling = dictionary.spelling(index);
        let length = spelling.len();
        let end = self.of_ending(length);
        c.score = 0.0;
        if node.ends_word() && end > 0.56 {
            let shortest = usize::from(node.shortest) + node.depth as usize;
            let mut word = CoverageMean::default();
            for (i, &letter) in spelling.iter().enumerate() {
                if let Some(area) = key_area(letter) {
                    word.add(self.of_letter(i + 1, shortest, area));
                }
            }
            let covered = word.sum / word.weight;
            let common = (f32::from(node.score) / 255.0).powf(0.270_270_26);
            let covered = if covered < 1.0 { covered } else { 1.0 };
            c.score = min(common * covered.powf(0.5), self.of_stops(&spelling));
        }
        let ending = match node.letters().last() {
            Some(&letter) if letter != WILDCARD => {
                let at_end = key_area(letter).map_or(0.0, |area| max(self.end.of(area), 0.0));
                min(end, at_end.sqrt())
            }
            _ => end,
        };
        self.nodes.insert(index, c);
        let mut best = 0.0;
        for &child in dictionary.children(node) {
            best = max(best, self.of_node(dictionary, child));
        }
        max(min(c.score, ending), best)
    }
}
