//! Finds the words a gesture may stand for: a beam search through the dictionary along the timeline.

use std::collections::BTreeMap;

use crate::coverage::{RunningMean, WeightedMean};
use crate::dictionary::{Dictionary, TriePath, Word};
use crate::hash::NumberMap;
use crate::keys::{Geometry, WILDCARD};
use crate::math::{Vec2, clamp, degrees, max, min, signed_pow, vec2};
use crate::sort::{heap_pop, heap_push};
use crate::stroke::{KeyHit, flag};
use crate::timeline::{Id, Spot, Timeline};
use crate::tuning;
use crate::word_coverage::WordCoverage;

#[derive(Clone, Copy, Debug)]
pub struct SearchOptions {
    /// How many paths with the same spelling are followed
    pub visit_limit: i32,
    /// 0 to 1: how much work to put in. None: decide by the length of the word.
    pub effort: Option<f32>,
}

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Candidate {
    pub text: String,
    pub score: f32,
    pub split: Option<Split>,
}

/// Where a gesture is taken for two words
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Split {
    /// How many strokes the first one has: all before the second, but for a tap that was meant for the space bar
    pub first_until: usize,
    /// The stroke the second word starts with
    pub second_from: usize,
}

type PathId = usize;

/// Where a path last used a finger
#[derive(Clone, Copy, Debug, Default)]
struct FingerState {
    finger: u8,
    /// Where the finger is; the rest means nothing without
    point: Option<Id>,
    previous_point: Option<Id>,
    key: Vec2,
    pos: Vec2,
    stroke: usize,
    stop_index: usize,
    letter: u8,
    /// Stops before this one are accounted for.
    next_unvisited: usize,
    time: f64,
    touch_time: f64,
}

/// One way to read the fingers' movements as (the beginning of) a word
#[derive(Clone, Copy, Debug)]
struct Path<'d> {
    /// The path without the last letter
    parent: Option<PathId>,
    /// Of the last letter
    point: Id,
    key: Vec2,
    letter: u8,
    accent: u32,
    stroke: usize,

    trie: TriePath<'d>,
    fingers: [FingerState; 2],
    /// 0 for none yet
    last_finger: u8,
    /// Typed or skipped
    letters: usize,
    skipped_letters: i32,
    /// Put in without being typed
    apostrophes: usize,
    point_revisits: usize,
    stop_revisits: usize,
    used_accent: bool,
    repeats_letter: bool,
    /// The same without the apostrophe is a word, too.
    plain_spelling_exists: bool,
    time: f64,
    latest_time: f64,
    latest_leave: f64,
    latest_start: f64,
    /// Below 0
    penalty_sum: f32,
    score: f32,
    least_score: f32,
    late_start_mult: f32,
    repeat_mult: RunningMean,
    key_score: RunningMean,
    neighbour_mult: RunningMean,
    /// For stops passed without a letter
    missed_mult: f32,
    balanced_missed_mult: f32,
    backtravel_mult: f32,
    backtouch_mult: f32,
    mild_backtravel_mult: f32,
    coverage_mult: f32,
    revisit_mult: f32,
    slide: WeightedMean,
    slide_history: WeightedMean,
    slide_mult: f32,
    slide_history_mult: f32,
    skip_mult: f32,
    /// Stops, as bits
    visited: u64,
    word: Option<&'d Word>,

    /// How many of the same word or length the search had taken up when it was this one's turn
    arrival_of_word: i32,
    arrival_of_length: i32,
}

/// More stops than this are not told apart.
const MOST_STOPS: usize = 64;

impl<'d> Path<'d> {
    fn root(dictionary: &'d Dictionary, start: f64) -> Path<'d> {
        let finger = |finger| FingerState { finger, time: start, touch_time: start, ..FingerState::default() };
        Path {
            parent: None,
            point: 0,
            key: Vec2::default(),
            letter: 0,
            accent: 0,
            stroke: 0,
            trie: TriePath::new(dictionary),
            fingers: [finger(1), finger(2)],
            last_finger: 0,
            letters: 0,
            skipped_letters: 0,
            apostrophes: 0,
            point_revisits: 0,
            stop_revisits: 0,
            used_accent: false,
            repeats_letter: false,
            plain_spelling_exists: false,
            time: start,
            latest_time: start,
            latest_leave: start,
            latest_start: start + -f64::from(0.04f32),
            penalty_sum: 0.0,
            score: 999_999.0,
            least_score: 0.0,
            late_start_mult: 1.0,
            repeat_mult: RunningMean::default(),
            key_score: RunningMean::default(),
            neighbour_mult: RunningMean::default(),
            missed_mult: 1.0,
            balanced_missed_mult: 1.0,
            backtravel_mult: 1.0,
            backtouch_mult: 1.0,
            mild_backtravel_mult: 1.0,
            coverage_mult: 1.0,
            revisit_mult: 1.0,
            slide: WeightedMean::default(),
            slide_history: WeightedMean::default(),
            slide_mult: 1.0,
            slide_history_mult: 1.0,
            skip_mult: 1.0,
            visited: 0,
            word: None,
            arrival_of_word: 0,
            arrival_of_length: 0,
        }
    }

    fn finger(&self, finger: u8) -> &FingerState {
        &self.fingers[usize::from(finger == 2)]
    }

    fn finger_mut(&mut self, finger: u8) -> &mut FingerState {
        &mut self.fingers[usize::from(finger == 2)]
    }

    fn last(&self, otherwise: u8) -> &FingerState {
        self.finger(if self.last_finger > 0 { self.last_finger } else { otherwise })
    }

    fn has_visited(&self, stop: usize) -> bool {
        stop < MOST_STOPS && self.visited >> stop & 1 != 0
    }

    /// Scales the score by the change of one multiplier. None if the path is not worth following any more.
    fn rescore(&mut self, before: f32, after: f32, cutoff: f32) -> Option<()> {
        let old = self.score;
        self.score = after / before * old;
        self.least_score = min(min(self.least_score, old), self.score);
        (self.score >= max(cutoff, 2.0)).then_some(())
    }
}

#[derive(Clone, Copy)]
enum Mode {
    Plain,
    AfterApostrophe,
    Skipping(u8),
}

/// The dictionary's ways to go on with a letter
struct Ways {
    plain: bool,
    after_apostrophe: bool,
    skipping: Vec<u8>,
}

impl Ways {
    fn new(p: &Path, letter: u8) -> Option<Ways> {
        // Skipping a letter is only allowed for the most promising paths.
        let may_skip = p.arrival_of_word < 4 && p.arrival_of_length <= 5 && p.letters > 2;
        let ways = Ways {
            plain: p.trie.can_advance(&[letter]),
            after_apostrophe: p.trie.can_advance_after_apostrophe(letter),
            skipping: if may_skip { p.trie.letters_before(letter) } else { Vec::new() },
        };
        (ways.plain || ways.after_apostrophe || !ways.skipping.is_empty()).then_some(ways)
    }
}

/// Where and when a letter may be typed
#[derive(Clone, Copy)]
struct Touch {
    point: Id,
    key: KeyHit,
    time: f64,
    touch_time: f64,
}

/// A finger's way between two letters against the way between their keys
struct Slide {
    /// To the point and to where the finger was heading. Both are the same unless only the latter may count.
    moved: Vec2,
    moved_ahead: Vec2,
    between_keys: Vec2,
    /// With an earlier letter than the last one
    history: bool,
    weight: f32,
}

#[derive(Clone, Copy)]
struct Scored {
    score: f32,
    path: PathId,
}

fn less_score(a: &Scored, b: &Scored) -> bool {
    a.score < b.score
}

fn more_score(a: &Scored, b: &Scored) -> bool {
    b.score < a.score
}

/// Paths wait in one queue for each of the first lengths, and one for the rest.
#[derive(Default)]
struct Queue {
    limit: i32,
    taken: i32,
    heap: Vec<Scored>,
}

fn queue_of(length: u32) -> usize {
    length.clamp(1, 4) as usize - 1
}

/// Scores seen among the paths of one length
struct LengthStats {
    allowance: i32,
    relative_cutoff: f32,
    best: f32,
    cutoff_score: f32,
    cutoff: f32,
    queued: i32,
    arrived: i32,
    /// Paths that do not count because their word has too many
    excess: i32,
    best_paths: Vec<Scored>,
    paths_of_word: NumberMap<u64, i32>,
}

#[derive(Default)]
struct Visits {
    full: bool,
    count: i32,
}

pub struct Search<'a> {
    timeline: &'a Timeline,
    dictionary: &'a Dictionary,
    keyboard: &'a Geometry,
    options: SearchOptions,
    /// Words the context makes likely, 0 to 1
    expected_words: &'a BTreeMap<String, f32>,
    coverage: WordCoverage<'a>,
    paths: Vec<Path<'a>>,
    queues: [Queue; 4],
    stats: Vec<LengthStats>,
    visits: NumberMap<u64, Visits>,
    arrivals: NumberMap<u64, i32>,
    results: BTreeMap<&'a str, Path<'a>>,
    /// The last step that considered each key of each point
    tried: Vec<u32>,
    step: u32,
}

impl<'a> Search<'a> {
    pub fn new(
        timeline: &'a Timeline,
        dictionary: &'a Dictionary,
        keyboard: &'a Geometry,
        options: SearchOptions,
        expected_words: &'a BTreeMap<String, f32>,
    ) -> Search<'a> {
        let coverage = WordCoverage::new(timeline);
        // Short words are searched more thoroughly at the start, long ones at the end.
        let e = tuning::SHORT_WORD.at(coverage.predicted_length);
        let mix = |short: f32, long: f32| (e * short + (1.0 - e) * long) as i32;
        let limits = [mix(25.0, 7.0), mix(45.0, 24.0), mix(65.0, 35.0), mix(50.0, 100.0)];
        let taken = options.effort.map_or(limits, |x| {
            let rest = (1.0 - x) * 5.0;
            [7, (x * 24.0 + rest) as i32, (x * 35.0 + rest) as i32, (x * 100.0 + (1.0 - x) * 19.0) as i32]
        });
        let mut s = Search {
            timeline,
            dictionary,
            keyboard,
            options,
            expected_words,
            coverage,
            paths: Vec::with_capacity(4096),
            queues: taken.map(|limit| Queue { limit, ..Queue::default() }),
            stats: Vec::new(),
            visits: NumberMap::default(),
            arrivals: NumberMap::default(),
            results: BTreeMap::new(),
            tried: vec![0; timeline.key_count],
            step: 0,
        };
        for (i, limit) in limits.into_iter().take(3).enumerate() {
            s.stats(i + 1).allowance = limit.max(36);
        }
        s.push(Path::root(dictionary, timeline.start));
        s
    }

    fn stats(&mut self, length: usize) -> &mut LengthStats {
        while self.stats.len() <= length {
            let i = self.stats.len();
            self.stats.push(LengthStats {
                allowance: if i > 3 { 50 } else { 36 },
                relative_cutoff: if i == 1 { 0.1 } else { 0.25 },
                best: 0.0,
                cutoff_score: 0.0,
                cutoff: 0.0,
                queued: 0,
                arrived: 0,
                excess: 0,
                best_paths: Vec::new(),
                paths_of_word: NumberMap::default(),
            });
        }
        &mut self.stats[length]
    }

    pub fn run(&mut self) {
        while let Some(path) = self.take_next() {
            self.follow(path);
        }
    }

    fn take_next(&mut self) -> Option<PathId> {
        loop {
            let q = self.queues.iter_mut().find(|q| q.taken < q.limit && !q.heap.is_empty())?;
            let path = heap_pop(&mut q.heap, less_score)?.path;
            let p = &self.paths[path];
            if p.letters < 2 {
                return Some(path);
            }
            let v = self.visits.entry(p.trie.id()).or_default();
            if v.full {
                continue;
            }
            v.count += 1;
            v.full = v.count >= self.options.visit_limit;
            return Some(path);
        }
    }

    fn follow(&mut self, path: PathId) {
        let (length, letters, id) = (self.paths[path].trie.length(), self.paths[path].letters, self.paths[path].trie.id());
        self.queues[queue_of(length)].taken += 1;
        if length > 0 {
            let arrivals = self.arrivals.entry(id).or_insert(0);
            *arrivals += 1;
            self.paths[path].arrival_of_word = *arrivals;
        }
        let stats = self.stats(letters);
        stats.arrived += 1;
        self.paths[path].arrival_of_length = stats.arrived;

        let p = self.paths[path];
        if letters > 0 {
            self.continue_word(&p, path);
            return;
        }
        let timeline = self.timeline;
        for s in &timeline.strokes {
            if s.end_time >= p.latest_start {
                self.start_word(&p, path, s.finger, s.check_points.clone());
                self.start_word(&p, path, s.finger, s.points.clone());
            }
        }
    }

    fn push(&mut self, p: Path<'a>) {
        let path = self.paths.len();
        self.paths.push(p);
        let length = p.trie.length();
        self.record_queued(length as usize, path);
        heap_push(&mut self.queues[queue_of(length)].heap, Scored { score: p.score, path }, less_score);
    }

    /// Keeps the cutoff at 3/4 of the worst score among the best paths, of which every word may only provide a few.
    fn record_queued(&mut self, length: usize, path: PathId) {
        let visit_limit = self.options.visit_limit;
        self.stats(length);
        let (s, paths) = (&mut self.stats[length], &self.paths);
        let p = &paths[path];
        s.best = if s.queued == 0 { p.score } else { max(s.best, p.score) };
        s.queued += 1;
        if s.cutoff_score < p.least_score {
            heap_push(&mut s.best_paths, Scored { score: p.score, path }, more_score);
            let of_word = s.paths_of_word.entry(p.trie.id()).or_insert(0);
            if visit_limit <= *of_word {
                s.excess += 1;
            }
            *of_word += 1;
            while s.excess + s.allowance <= s.best_paths.len() as i32 {
                let worst = &paths[s.best_paths[0].path];
                let count = s.paths_of_word.entry(worst.trie.id()).or_insert(0);
                if s.best_paths.len() as i32 <= s.excess + s.allowance && *count <= visit_limit {
                    s.cutoff_score = worst.least_score;
                    break;
                }
                if visit_limit < *count {
                    s.excess -= 1;
                }
                *count -= 1;
                heap_pop(&mut s.best_paths, more_score);
            }
        }
        s.cutoff = max(s.cutoff_score * 0.75, s.best * s.relative_cutoff);
    }

    /// The path itself and those it goes on from, without the empty one
    fn steps<'s>(&'s self, p: &'s Path<'a>) -> impl Iterator<Item = &'s Path<'a>> {
        std::iter::successors(Some(p), |p| p.parent.map(|parent| &self.paths[parent])).take_while(|p| p.parent.is_some())
    }

    pub fn results(mut self, most: usize) -> Vec<Candidate> {
        let mut results = std::mem::take(&mut self.results);
        let typed = |p: &Path| {
            let mut letters: Vec<u8> = self.steps(p).map(|q| q.letter).collect();
            letters.reverse();
            letters
        };
        let plain: Vec<bool> = results
            .values()
            .map(|p| p.apostrophes > 0 && std::str::from_utf8(&typed(p)).is_ok_and(|text| results.contains_key(text)))
            .collect();
        for (p, plain) in results.values_mut().zip(plain) {
            if plain {
                // "cant" typed as such beats "can't".
                p.plain_spelling_exists = true;
                self.score_final(p);
            }
        }
        let all: Vec<(&str, Path)> = results.into_iter().collect();
        let mut heap = Vec::new();
        for (i, (_, p)) in all.iter().enumerate() {
            heap_push(&mut heap, Scored { score: p.score, path: i }, less_score);
        }
        std::iter::from_fn(|| heap_pop(&mut heap, less_score))
            .take(most)
            .map(|best| Candidate { text: all[best.path].0.to_owned(), score: best.score, split: None })
            .collect()
    }

    /// Tries the first letter of a word on the points of a stroke.
    fn start_word(&mut self, p: &Path<'a>, path: PathId, finger: u8, points: std::ops::Range<Id>) {
        let timeline = self.timeline;
        let first = |stops: &[Id]| stops.first().map(|&s| &timeline.spots[s]);
        let finger_look_ahead = first(&timeline.finger_stops[usize::from(finger != 1)]).map_or(2, |s| s.finger_look_ahead);
        let look_ahead = first(&timeline.stops).map_or(2, |s| s.look_ahead);
        let start = p.finger(finger).time;
        for point in points {
            let q = &timeline.spots[point];
            let after = |time: f64| f64::from((q.time - time) as f32);
            if (q.finger_stop_index > finger_look_ahead && after(start) > 0.14)
                || q.leave_time < start + -0.07
                || (q.stop_index + 1 > look_ahead && after(p.latest_time) > 0.34)
            {
                continue;
            }
            let mut time = q.time;
            if q.focus_duration >= 0.12 && time <= start {
                time = min(start, q.leave_time + -0.01);
            }
            for &key in &q.keys {
                if let Some(ways) = Ways::new(p, key.letter) {
                    self.branch(p, path, &ways, Touch { point, key, time, touch_time: time });
                }
            }
        }
    }

    /// Tries the letters that may follow, as prepared by the timeline.
    fn continue_word(&mut self, p: &Path<'a>, path: PathId) {
        let timeline = self.timeline;
        let Some(from) = p.last(1).point.map(|id| timeline.stop_of(id)) else { return };
        // The other finger goes on from its own last stop, unless this one saw something of it before that.
        let mut theirs = &from.next_other_finger[..];
        if let Some(o) = p.finger(if p.last_finger == 2 { 1 } else { 2 }).point.map(|id| timeline.stop_of(id))
            && from.first_next_other < o.first_next_same
        {
            theirs = &o.next_same_finger;
        }
        let mut mine = &from.next_same_finger[..];

        self.step += 1;
        loop {
            let next = match (mine.split_first(), theirs.split_first()) {
                (None, None) => return,
                (Some((m, _)), Some((t, rest))) if m.score < t.score => {
                    theirs = rest;
                    t
                }
                (Some((m, rest)), _) => {
                    mine = rest;
                    m
                }
                (None, Some((t, rest))) => {
                    theirs = rest;
                    t
                }
            };
            let q = &timeline.spots[next.point];
            let tried = &mut self.tried[q.first_key + next.key];
            if std::mem::replace(tried, self.step) == self.step {
                continue;
            }
            let (point, key) = (next.point, q.keys[next.key]);
            let f = p.finger(q.finger);
            // One place on the way is not good for two different letters.
            if key.letter != f.letter && (f.point == Some(point) || f.previous_point == Some(point)) {
                continue;
            }
            let Some(ways) = Ways::new(p, key.letter) else { continue };

            // A finger that rests waits for its turn.
            let due = if p.point == point { q.time } else { q.rested_until().map_or(q.time, |until| min(p.latest_time, until)) };
            let after_last = 0.01 + f.time;
            let (time, touch_time) = if q.focus_duration < 0.12 {
                let at = if due > q.time { max(q.settle_time, 0.01 + due) } else { q.settle_time };
                (max(at, after_last), at)
            } else {
                let at = 0.01 + max(q.time, due);
                (max(at, after_last), if at > after_last { at } else { min(after_last, q.leave_time + -0.01) })
            };
            self.branch(p, path, &ways, Touch { point, key, time, touch_time });
            // The finger may also have rested here for two letters.
            if q.has(flag::CHECK) || p.point == point || f.point != Some(point) {
                continue;
            }
            let leave = max(f.time, q.leave_time);
            if leave > time + 0.04 && f64::from(q.duration) > 0.08 {
                self.branch(p, path, &ways, Touch { point, key, time: leave, touch_time: max(q.leave_time, 0.01 + q.time) });
            }
        }
    }

    fn branch(&mut self, p: &Path<'a>, path: PathId, ways: &Ways, touch: Touch) {
        if ways.plain {
            self.extend(p, path, touch, Mode::Plain);
        }
        if ways.after_apostrophe {
            self.extend(p, path, touch, Mode::AfterApostrophe);
        }
        for &c in &ways.skipping {
            self.extend(p, path, touch, Mode::Skipping(c));
        }
    }

    /// Adds a letter to a path, and queues the result if it still looks good. None if not.
    fn extend(&mut self, before: &Path<'a>, path: PathId, touch: Touch, mode: Mode) -> Option<()> {
        let cut = self.stats(before.letters + 1).cutoff;
        let timeline = self.timeline;
        let Touch { point: id, key, time, touch_time } = touch;
        let point = &timeline.spots[id];
        let stroke = &timeline.strokes[point.stroke];

        let mut start_penalty = 0.0;
        if before.letters == 0 {
            if !point.important {
                start_penalty = 25.0;
            } else if point.stop_index != 0 {
                let late = (point.time - timeline.first_focus).abs();
                let x = late as f32 / 0.15;
                start_penalty = if point.has(flag::FIRST) && late < f64::from(0.15f32) { x * x * 0.6 } else { 25.0 };
            }
        }
        let score = before.score - start_penalty;
        if score < cut {
            return None;
        }

        let mut p = *before;
        let same = before.finger(point.finger);
        p.arrival_of_word = 0;
        p.arrival_of_length = 0;
        p.least_score = p.score;
        p.parent = Some(path);
        p.point = id;
        p.key = key.key;
        p.letter = key.letter;
        p.accent = key.accent;
        p.stroke = point.stroke;
        p.last_finger = point.finger;

        match mode {
            Mode::Plain => {}
            Mode::AfterApostrophe => {
                p.trie.advance(WILDCARD);
                p.apostrophes += 1;
            }
            Mode::Skipping(letter) => {
                p.trie.advance(letter);
                p.skipped_letters += 1;
                p.letters += 1;
            }
        }
        p.trie.advance(key.letter);
        if let Mode::Skipping(_) = mode {
            p.skip_mult = self.skip_multiplier(p.skipped_letters, self.coverage.predicted_length).powf(1.7);
            p.rescore(before.skip_mult, p.skip_mult, cut)?;
        }
        p.letters += 1;
        let same_stroke = same.point.is_some() && same.stroke == point.stroke;
        let same_letter = same.letter == key.letter;
        p.repeats_letter = same_letter && same_stroke;

        self.sync_coverage(&mut p);
        p.rescore(before.coverage_mult, p.coverage_mult, cut)?;

        p.time = time;
        p.latest_time = max(p.latest_time, time);
        p.latest_leave = max(p.latest_leave, timeline.stop_of(id).leave_time);

        // Going back in time
        if touch_time < same.touch_time {
            p.backtouch_mult *=
                tuning::BACK_TO_EARLIER_TOUCH.at((same.touch_time - touch_time) as f32) * if same_stroke { 0.2 } else { 1.0 };
        }
        if time < p.latest_time {
            let e = timeline.backtravel_exponent;
            p.backtravel_mult *= tuning::BACK_IN_TIME.at((before.time - time - 0.1) as f32).powf(e);
            p.mild_backtravel_mult *= tuning::BACK_IN_TIME_MILD.at((before.latest_time - time) as f32).powf(e);
        }
        p.rescore(before.backtouch_mult * before.backtravel_mult, p.backtravel_mult * p.backtouch_mult, cut)?;
        p.rescore(before.mild_backtravel_mult, p.mild_backtravel_mult, cut)?;
        // Counts twice while the word goes on.
        p.rescore(before.backtravel_mult, p.backtravel_mult, cut)?;

        self.sync_revisits(&mut p, before, id);
        p.rescore(before.revisit_mult, p.revisit_mult, cut)?;

        p.used_accent |= key.accent != 0;
        let now = p.finger_mut(point.finger);
        *now = FingerState {
            finger: point.finger,
            previous_point: now.point,
            point: Some(id),
            key: key.key,
            pos: point.smoothed,
            stroke: point.stroke,
            stop_index: point.stop_index,
            letter: key.letter,
            next_unvisited: now.next_unvisited,
            time,
            touch_time,
        };
        if before.letters == 0 && !stroke.starts_together {
            p.late_start_mult *= 0.67;
        }

        self.mark_visited(&mut p, point);
        self.pass_stops(&mut p, time + f64::from(0.01f32), Some(point.finger));
        self.sync_missed(&mut p);
        p.rescore(before.balanced_missed_mult, p.balanced_missed_mult, cut)?;

        self.score_repeat(&mut p, before, id);
        p.rescore(before.repeat_mult.mean(), p.repeat_mult.mean(), cut)?;

        let mut slide_penalty = 0.0;
        self.score_slides(&mut p, before, point, &key, &mut slide_penalty)?;
        p.slide_mult = p.slide.mean().powf(3.8);
        p.rescore(before.slide_mult, p.slide_mult, cut)?;

        self.score_earlier_slides(&mut p, id, &key, &mut slide_penalty);
        p.slide_history_mult = p.slide_history.mean().powf(3.6);
        p.rescore(before.slide_history_mult, p.slide_history_mult, cut)?;

        let score = score - slide_penalty;
        if score < cut {
            return None;
        }
        p.latest_start = max(p.latest_start, stroke.start_time);
        let off_time = if time < point.time {
            point.time - time
        } else if point.leave_time < time {
            time - point.leave_time
        } else {
            0.0
        };
        let time_penalty = (off_time * 45.0) as f32;
        if score - time_penalty < cut {
            return None;
        }

        p.penalty_sum += (-time_penalty - slide_penalty) - start_penalty;
        if key.score < 0.0 || key.score.is_nan() {
            return None;
        }
        p.key_score.add((key.score / KeyHit::MAX_SCORE).powf(0.4) * 6.0 / 6.0, 1);
        p.rescore(before.key_score.mean(), p.key_score.mean(), cut)?;

        if p.trie.can_go_on() {
            self.score_heuristic(&mut p);
            if p.score < cut {
                return None;
            }
            self.push(p);
        }
        // The word may also end here.
        let words = p.trie.words();
        if !words.is_empty() {
            self.pass_stops(&mut p, timeline.end + 3.0, None);
        }
        for w in words {
            p.word = Some(w);
            self.score_final(&mut p);
            if !p.score.is_nan() {
                let best = self.results.entry(&w.text).or_insert(p);
                if best.score < p.score {
                    *best = p;
                }
            }
        }
        Some(())
    }

    fn skip_multiplier(&self, skipped: i32, length: f32) -> f32 {
        let m = tuning::SKIPPED_LETTERS.at(skipped as f32 / length);
        if skipped > 0 && self.timeline.only_taps { m * 0.35 } else { m }
    }

    fn sync_coverage(&mut self, p: &mut Path) {
        let c = self.coverage.of_node(self.dictionary, p.trie.node_index());
        p.coverage_mult = c.powf(if p.letters < 4 { 2.7 } else { 3.7 });
        if p.letters >= 3 && c / self.coverage.best_node < 0.84 {
            p.coverage_mult = 0.001;
        }
    }

    /// Coming back to a point or stop that one of the last four letters used
    fn sync_revisits(&self, p: &mut Path, before: &Path<'a>, point: Id) {
        const BY_POINT: [f32; 5] = [1.0, 0.98, 0.96, 0.92, 0.89];
        const BY_STOP: [f32; 5] = [1.0, 0.94, 0.9, 0.86, 0.84];
        let stop = self.timeline.spots[point].stop_index;
        for q in self.steps(before).take(4) {
            p.point_revisits += usize::from(q.point == point);
            p.stop_revisits += usize::from(self.timeline.spots[q.point].stop_index == stop);
        }
        p.revisit_mult = BY_POINT[p.point_revisits.min(4)];
        if self.timeline.overlapped_count == 0 {
            p.revisit_mult *= BY_STOP[p.stop_revisits.min(4)];
        }
        if self.timeline.stops.len() < 3 && p.point_revisits > 0 {
            p.revisit_mult *= 0.78;
        }
    }

    fn mark_visited(&self, p: &mut Path, point: &Spot) {
        let i = point.visited_stop;
        if i >= MOST_STOPS || p.finger(point.finger).next_unvisited > i {
            return;
        }
        let s = &self.timeline.spots[self.timeline.stops[i]];
        // Some neighbouring stops are likely one letter; visiting both counts against the path.
        for (neighbour, mult) in [(s.in_stroke.next, s.next_pair_mult), (s.in_stroke.prev, s.prev_pair_mult)] {
            let Some(neighbour) = neighbour else { continue };
            if (mult + -1.0).abs() > 0.003 && point.important && p.has_visited(self.timeline.spots[neighbour].stop_index) {
                p.neighbour_mult.count += 2;
                p.neighbour_mult.sum += mult + mult;
            }
        }
        p.neighbour_mult.count += 1;
        p.neighbour_mult.sum += 1.0;
        p.visited |= 1 << i;
    }

    /// Accounts for the stops the fingers have passed without a letter. No finger: all that are left.
    fn pass_stops(&self, p: &mut Path, until: f64, finger: Option<u8>) {
        let t = self.timeline;
        // How long the other finger's stops may still get a letter
        let patience = tuning::PATIENCE.at(t.chars_per_minute);
        let later = tuning::PATIENCE_LATER.at(t.index_at_time.at((f64::from(until as f32) - t.start) as f32));
        let lookback = patience * later + (1.0 - later) * 0.13;
        for i in p.fingers[0].next_unvisited.min(p.fingers[1].next_unvisited)..t.stops.len() {
            let s = &t.spots[t.stops[i]];
            if finger.is_some() && until < s.leave_time {
                break;
            }
            if p.finger(s.finger).next_unvisited > i {
                continue;
            }
            if finger.is_some_and(|f| f != s.finger) && s.settle_time > until - f64::from(lookback) {
                continue;
            }
            if !p.has_visited(i) {
                let visited = |neighbour: Option<Id>| neighbour.is_some_and(|n| p.has_visited(t.spots[n].stop_index));
                let mut w = 1.0;
                if visited(s.in_stroke.next) {
                    w = if s.has(flag::FIRST) { s.letter_weight * s.first_stop_weight } else { s.letter_weight };
                }
                if visited(s.in_stroke.prev) {
                    w *= s.index_weight;
                }
                p.missed_mult *= (1.0 - w) + w * s.skip_mult;
            }
            p.finger_mut(s.finger).next_unvisited = i + 1;
        }
    }

    fn sync_missed(&self, p: &mut Path) {
        let fast = tuning::MISSED_WHEN_FAST.at(self.timeline.chars_per_minute);
        let lengthy = tuning::MISSED_IN_LONG_WORD.at(self.coverage.predicted_length);
        let into = tuning::MISSED_LATER.at(p.letters as f32);
        p.balanced_missed_mult = p.missed_mult.powf(self.timeline.backtouch_exponent * (fast * ((1.0 - into) + lengthy * into)));
    }

    /// The same letter twice in a row by one finger
    fn score_repeat(&self, p: &mut Path, before: &Path, id: Id) {
        let point = &self.timeline.spots[id];
        let (last, same, now) = (before.last(point.finger), before.finger(point.finger), p.finger(point.finger));
        let mut mult = 1.0;
        let mut times = 1;
        if same.point.is_some() && same.letter == now.letter {
            let held = self.timeline.stop_of(id).double_letter;
            let moved = 1.0 - held;
            if same.stroke != now.stroke {
                let d = same.pos - now.pos;
                let d = vec2(d.x / self.keyboard.key_width, d.y / self.keyboard.row_height);
                mult = d.length() * -0.35 + 1.15;
                times = 2;
            } else {
                let k = if self.timeline.only_taps { 0.36 } else { 1.0 };
                // Where a finger is lifted, nobody rests to show that there are two.
                let lifted = point.has(flag::LAST) && !point.has(flag::FIRST);
                if lifted || last.finger == point.finger {
                    mult = held + moved * (k * if lifted { 1.0 } else { 0.65 });
                    times = (held + (moved + moved)) as i32;
                }
                if held > 0.01 {
                    mult *= 1.9;
                    times = (held + held + 1.0) as i32;
                }
                if last.point.is_some() && point.stop_index == last.stop_index + 1 {
                    mult *= 0.25;
                    times = 2;
                }
            }
        }
        p.repeat_mult.add(mult, times);
    }

    /// The finger's way to the letter, and from the other finger's. None if it never went for this key.
    fn score_slides(&self, p: &mut Path, before: &Path, point: &Spot, key: &KeyHit, penalty: &mut f32) -> Option<()> {
        let (last, same) = (before.last(point.finger), before.finger(point.finger));
        let mut slide_from = |p: &mut Path, from: &FingerState, weight: f32| {
            let slide = self.slide((from.point?, from.key), from.stroke != point.stroke, point, key, weight);
            self.score_slide(p, slide, penalty);
            (*penalty <= 1.0).then_some(())
        };
        let mut followed = false;
        if same.point.is_some() && same.letter != key.letter && same.stroke == point.stroke {
            // The point lies back towards the last key: the finger never went for this one.
            let ahead = key.key - point.smoothed;
            let length = ahead.length();
            if length > 8.0 {
                let mut back = same.key - point.smoothed;
                let mut back_length = back.length();
                if back_length < 10.0 {
                    back = point.came_from - point.smoothed;
                    back_length = 10.0;
                }
                let cosine = ahead.dot(back) / (length * back_length);
                if back_length * 0.85 < length && cosine > 0.7 {
                    return None;
                }
            }
            if point.important && (point.smoothed - same.pos).normalized().dot(point.direction) < 0.01 {
                return None;
            }
            followed = last.finger == same.finger;
            slide_from(p, same, if followed { 2.0 } else { 1.0 })?;
        }
        if last.point.is_some() && !followed && last.letter != key.letter {
            slide_from(p, last, 1.0)?;
        }
        Some(())
    }

    fn slide(&self, (from, from_key): (Id, Vec2), other_touch: bool, to: &Spot, key: &KeyHit, weight: f32) -> Slide {
        let from = &self.timeline.spots[from];
        let moved = to.smoothed - from.smoothed;
        // Where the finger was heading only counts for a stop, coming from another stop or touch.
        let ahead = !to.has(flag::CHECK) && (!from.has(flag::CHECK) || other_touch);
        let moved_ahead = if ahead { to.slide_pos - from.smoothed } else { moved };
        Slide { moved, moved_ahead, between_keys: key.key - from_key, history: false, weight }
    }

    /// The same for letters further back
    fn score_earlier_slides(&self, p: &mut Path<'a>, id: Id, key: &KeyHit, penalty: &mut f32) {
        let point = &self.timeline.spots[id];
        for t in &self.timeline.stop_of(id).slide_targets {
            let stop = self.timeline.spots[t.from].stop_index;
            if !p.has_visited(stop) {
                continue;
            }
            let Some(q) = self.steps(p).find(|q| self.timeline.spots[q.point].visited_stop == stop) else { continue };
            if q.letter == key.letter {
                continue;
            }
            let slide = self.slide((q.point, q.key), q.stroke != point.stroke, point, key, t.weight);
            self.score_slide(p, Slide { history: true, ..slide }, penalty);
        }
    }

    fn score_slide(&self, p: &mut Path, slide: Slide, penalty: &mut f32) {
        let unit = self.keyboard.unit;
        let (first, second, keys) = (slide.moved.length(), slide.moved_ahead.length(), slide.between_keys.length());
        if keys < 4.0 {
            return;
        }
        let mut weight = slide.weight;
        if slide.history {
            weight *= tuning::EARLIER_SLIDE.at(vec2(slide.moved.x / unit, slide.moved.y / unit).length());
        }

        let least = unit * 1.5;
        let (a, b, k) = (max(first, least), max(second, least), max(keys, least));
        let nearest = if (a - k).abs() <= (b - k).abs() { a } else { b };
        let mut ratio = nearest / k;
        if ratio >= 1.0 || ratio.is_nan() {
            ratio = clamp(2.0 - ratio, 0.0, 1.0);
        }
        let mut mult = ratio.powf(0.1);
        if first < 4.0 {
            mult *= 0.4;
        } else {
            let cosine = slide.moved.dot(slide.between_keys) / (first * keys);
            let cosine = max(cosine, slide.moved_ahead.dot(slide.between_keys) / (second * keys));
            if cosine < 0.0 {
                if !slide.history {
                    *penalty += weight * 10.0;
                    return;
                }
                mult *= 0.2;
            } else {
                // Short moves have no clear direction and may be off by more.
                let units = first / unit;
                let angle = degrees(min(cosine, 1.0).acos());
                let excess = max((angle - tuning::SLIDE_ANGLE.at(units)) * 0.75, 0.0);
                let effective = angle * 0.25 + excess;
                let aligned = signed_pow(((f64::from(effective) * std::f64::consts::PI / 180.0) as f32).cos(), 2.3);
                mult *= aligned.powf(tuning::SLIDE_STRICTNESS.at(units));
            }
        }
        let mean = if slide.history { &mut p.slide_history } else { &mut p.slide };
        mean.add(mult, weight);
    }

    /// How promising an unfinished path is
    fn score_heuristic(&self, p: &mut Path) {
        let letters = p.letters as f32;
        p.score = (self.coverage.predicted_length - letters) * 0.4 + (p.penalty_sum + 10.0 + letters * 2.2);
        if p.score > 0.0 {
            p.score *= p.late_start_mult
                * p.key_score.mean()
                * p.repeat_mult.mean()
                * p.backtravel_mult
                * p.backtouch_mult
                * p.mild_backtravel_mult
                * p.balanced_missed_mult
                * p.slide_mult
                * p.coverage_mult
                * p.revisit_mult
                * p.slide_history_mult
                * p.skip_mult
                * apostrophe_multiplier(p.apostrophes);
        }
    }

    fn score_final(&self, p: &mut Path<'a>) {
        let Some(word) = p.word else { return };
        let t = self.timeline;
        p.score = p.penalty_sum + 10.0;
        if p.score > 0.0 {
            let reached = (((p.latest_leave - t.start) + 0.6) / ((t.end - t.start) + 0.6)).abs() as f32;
            // Capitalized words are more likely tapped.
            let capital = t.only_taps && word.has(Word::ALL_CAPITALS) && !word.has(Word::LOWER_CASE_TOO);
            p.score *= p.late_start_mult
                * reached
                * p.key_score.mean()
                * p.repeat_mult.mean()
                * p.backtravel_mult
                * p.backtouch_mult
                * p.mild_backtravel_mult
                * self.missed_stops_multiplier(p)
                * p.neighbour_mult.mean()
                * p.revisit_mult
                * self.passing_multiplier(p)
                * self.accent_multiplier(p, word)
                * p.slide_mult
                * p.slide_history_mult
                * self.repeat_at_end_multiplier(p)
                * if capital { 1.4 } else { 1.0 }
                * apostrophe_multiplier(p.apostrophes);
            if p.skipped_letters > 0 {
                p.skip_mult = self.skip_multiplier(p.skipped_letters, p.letters as f32);
                p.score *= p.skip_mult;
            }
        }
        p.score *= self.word_multiplier(p, word);
    }

    /// The fingers' stops that the word does not explain
    fn missed_stops_multiplier(&self, p: &Path<'a>) -> f32 {
        let t = self.timeline;
        let mut covered = vec![0.0f32; t.stops.len()];
        let mut cover = |stop: usize, by: f32| {
            if let Some(c) = covered.get_mut(stop) {
                *c = max(*c, by);
            }
        };
        for q in self.steps(p) {
            let point = &t.spots[q.point];
            let c = point.stop_coverage;
            let s = &t.spots[t.stops[point.visited_stop]];
            cover(s.stop_index, c);
            if let Some(next) = s.in_stroke.next.filter(|_| (s.letter_weight + -1.0).abs() > 0.01) {
                cover(t.spots[next].stop_index, c * (1.0 - s.letter_weight));
            }
            if let Some(prev) = s.in_stroke.prev.map(|prev| &t.spots[prev]) {
                if (s.index_weight + -1.0).abs() > 0.01 {
                    cover(prev.stop_index, c * (1.0 - s.index_weight));
                }
                if prev.has(flag::FIRST) {
                    cover(prev.stop_index, c * (1.0 - prev.first_stop_weight));
                }
            }
        }
        let mut mean = RunningMean::default();
        for (s, c) in t.spots_of(&t.stops).zip(covered) {
            if !s.has(flag::SKIPPABLE) && (s.skip_mult + -1.0).abs() > 0.001 {
                mean.add(c + s.skip_mult * (1.0 - c), 1);
            }
        }
        mean.mean().powf(4.2)
    }

    /// Letters typed in passing, at full speed
    fn passing_multiplier(&self, p: &Path<'a>) -> f32 {
        let of = |q: &Path| {
            let s = &self.timeline.spots[q.point];
            if s.has(flag::CHECK) && !s.overlapped { tuning::LETTER_IN_PASSING.at(s.speed) } else { 1.0 }
        };
        let all: Vec<f32> = self.steps(p).map(of).collect();
        let mut mean = RunningMean::default();
        for m in all.into_iter().rev() {
            mean.add(m, 1);
        }
        mean.mean().powf(0.4)
    }

    /// Long-pressed accents have to be in the word.
    fn accent_multiplier(&self, p: &Path<'a>, word: &Word) -> f32 {
        if !p.used_accent {
            return 1.0;
        }
        if word.text.is_ascii() {
            return 0.4;
        }
        let letters: Vec<u32> = word.text.chars().map(u32::from).collect();
        let mut accents: Vec<u32> = self.steps(p).map(|q| q.accent).collect();
        accents.reverse();
        let mut found = 0.0;
        let mut missing = 0;
        for (i, accent) in accents.iter().enumerate().filter(|&(_, &a)| a != 0) {
            if letters.get(i) == Some(accent) {
                found += 1.0;
            } else if letters.get(i + 1) == Some(accent) && accents.len() != letters.len() {
                found += 0.5;
            } else {
                missing += 1;
            }
        }
        (found * 0.5 + 1.0) * tuning::MISSING_ACCENTS.at(missing as f32)
    }

    /// A doubled vowel at the end without resting on it; consonants are doubled there as often as not.
    fn repeat_at_end_multiplier(&self, p: &Path) -> f32 {
        let last = p.last(1);
        let Some(point) = last.point.filter(|_| p.repeats_letter && b"aeiou".contains(&last.letter)) else { return 1.0 };
        let held = self.timeline.stop_of(point).double_letter;
        held + 0.8 * (1.0 - held)
    }

    fn word_multiplier(&self, p: &Path, word: &Word) -> f32 {
        let common = if word.has(Word::DISABLED) { 0.0 } else { f32::from(word.score) / 255.0 };
        if common < 0.04 {
            return 0.01;
        }
        let score = if p.apostrophes == 0 { common } else { common * 0.75 * if p.plain_spelling_exists { 0.5 } else { 1.0 } };
        let weight = self.timeline.word_score_weight;
        let mult = (1.0 - weight) + score * weight;
        self.expected_words.get(&word.text).map_or(mult, |e| e * 1.1 + (1.0 - e) * mult)
    }
}

fn apostrophe_multiplier(apostrophes: usize) -> f32 {
    [1.0, 0.96, 0.8].get(apostrophes).copied().unwrap_or(0.6)
}
