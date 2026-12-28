//! Touches in, words out.
//!
//! ```
//! use noortype_engine::{dictionary::{Dictionary, Word}, engine::Engine, keys::qwerty, math::vec2};
//!
//! let dictionary = Dictionary::new(vec![Word::new("to", 200)]);
//! let mut engine = Engine::new(qwerty(540));
//! engine.down(1, vec2(243.0, 81.0), 0.0); // then moved(), and frame() for every frame on the screen
//! engine.up(1, vec2(243.0, 81.0), 0.05);
//! engine.down(1, vec2(459.0, 81.0), 0.15);
//! engine.up(1, vec2(459.0, 81.0), 0.2);
//! assert_eq!(engine.candidates(&dictionary, 1)[0].text, "to");
//! engine.clear(); // before the next word
//! ```

use std::collections::BTreeMap;

use crate::completion::{Completion, RecentWords, complete};
use crate::conventional::{Pieces, several_words};
use crate::dictionary::Dictionary;
use crate::keys::{Geometry, WILDCARD, dictionary_letter};
use crate::math::{Chaser, Vec2, angle_between, degrees, max, min, vec2};
use crate::sampler::StrokeSampler;
use crate::search::{Candidate, Search, SearchOptions, Split};
use crate::sort::sort_vec;
use crate::stroke::{Point, Stroke, flag};
use crate::timeline::{Timeline, TimelineOptions};
use crate::tuning;

/// Two words in one go, without the space bar in between or with a tap that missed it
#[derive(Clone, Debug)]
pub struct WordBreakOptions {
    /// A tap close above the space bar, between two other strokes, may be meant for it.
    pub at_space_taps: bool,
    /// A pause between strokes may be a space.
    pub at_pauses: bool,
    /// Instead of that: a swipe after a swipe is another word, and taps are where the dictionary says. Pauses do not matter.
    pub conventional: bool,
    /// In seconds
    pub pause: f32,
    /// A complete word stays open for so many seconds more, unless another one starts.
    pub stay: f32,
    /// Who taps this many letters at an even pace is slow, not at the end of the word. An undo counts for two.
    pub slow_strokes: usize,
}

#[derive(Clone, Debug)]
pub struct EngineOptions {
    pub timeline: TimelineOptions,
    pub search: SearchOptions,
    /// Words the context makes likely, 0 to 1
    pub expected_words: BTreeMap<String, f32>,
    pub breaks: WordBreakOptions,
}

impl Default for EngineOptions {
    fn default() -> EngineOptions {
        EngineOptions {
            timeline: TimelineOptions::default(),
            search: SearchOptions { visit_limit: 3, effort: Some(1.0) },
            expected_words: BTreeMap::new(),
            breaks: WordBreakOptions {
                at_space_taps: true,
                at_pauses: false,
                conventional: false,
                pause: 0.25,
                stay: 7.0,
                slow_strokes: 4,
            },
        }
    }
}

struct Pause {
    duration: f32,
    /// The stroke after it
    before: usize,
    /// Of being a space; how much two words count compared to one
    likelihood: f32,
}

/// Positions are in the units of the keyboard, times in seconds. `id` tells the fingers apart.
pub struct Engine {
    keyboard: Geometry,
    pub options: EngineOptions,
    touches: BTreeMap<i32, StrokeSampler>,
    /// By the time they end
    strokes: Vec<Stroke>,
    next_word: Vec<Stroke>,
    undone: usize,
    /// For the first so many strokes, as far as they were needed
    best_scores: Vec<Option<f32>>,
    /// What parts of the strokes may be
    pieces: Pieces,
    /// A word split at a short pause makes shorter ones expected for a while.
    impatience: Chaser<f32>,
}

/// Below this score of the best word, other explanations are considered.
const DOUBTFUL: f32 = 7.4;
/// A tap for the space bar that missed it costs the words this much.
const SPACE_TAP_FACTOR: f32 = 0.55;

/// No finger is further away than that, and the way there is filled in. Whatever is no number ends up there, too.
fn within_reach(pos: Vec2) -> Vec2 {
    const FAR: f32 = 10_000.0;
    let limit = |v: f32| if v.is_nan() { FAR } else { v.clamp(-FAR, FAR) };
    vec2(limit(pos.x), limit(pos.y))
}

const fn seconds(s: f32) -> f64 {
    s as f64
}

impl Engine {
    pub fn new(keyboard: Geometry) -> Engine {
        let mut impatience = Chaser::default();
        impatience.reset(1.0);
        Engine {
            keyboard,
            options: EngineOptions::default(),
            touches: BTreeMap::new(),
            strokes: Vec::new(),
            next_word: Vec::new(),
            undone: 0,
            best_scores: Vec::new(),
            pieces: Pieces::new(),
            impatience,
        }
    }

    pub fn keyboard(&self) -> &Geometry {
        &self.keyboard
    }

    /// For another layout or size. Drops what the fingers did.
    pub fn set_keyboard(&mut self, keyboard: Geometry) {
        self.touches.clear();
        self.clear();
        self.keyboard = keyboard;
    }

    // Touches

    pub fn down(&mut self, id: i32, pos: Vec2, time: f64) {
        self.touches.insert(id, StrokeSampler::new(time));
        self.moved(id, pos, time);
    }

    pub fn moved(&mut self, id: i32, pos: Vec2, time: f64) {
        if let Some(t) = self.touches.get_mut(&id) {
            t.advance(&self.keyboard, within_reach(pos), time);
        }
    }

    pub fn up(&mut self, id: i32, pos: Vec2, time: f64) {
        if let Some(t) = self.touches.remove(&id) {
            let stroke = t.lift(&self.keyboard, within_reach(pos), time);
            self.add(stroke);
        }
    }

    pub fn cancel(&mut self, id: i32) {
        self.touches.remove(&id);
    }

    pub fn frame(&mut self, time: f64, elapsed: f64) {
        for t in self.touches.values_mut() {
            t.frame(&self.keyboard, time, elapsed);
        }
        self.impatience.chase_slowly(0.01, (elapsed * 60.0) as f32, 0.004);
    }

    pub fn is_touching(&self) -> bool {
        !self.touches.is_empty()
    }

    /// How many letters the word may have so far: in the strokes that are done, and under the fingers. A guess, to show that
    /// something is happening
    pub fn letters(&self) -> (usize, usize) {
        let done = self.strokes.iter().map(|s| s.points.len()).sum();
        (done, self.touches.values().map(|t| t.points().count()).sum())
    }

    pub fn touch(&self, id: i32) -> Option<&StrokeSampler> {
        self.touches.get(&id)
    }

    /// A long press, to be asked on every frame: the only finger rests where it touched down.
    pub fn is_held(&self, id: i32, seconds: f64) -> bool {
        self.touches.len() == 1 && self.touch(id).is_some_and(|t| t.rested(&self.keyboard, seconds))
    }

    /// The finger is lifted after a long press for exactly this letter, a plain or an accented one in lower case. It goes on with
    /// the word, for which accents count then. False, and nothing typed, for what is no letter.
    pub fn choose(&mut self, id: i32, letter: char, time: f64) -> bool {
        let Some(touch) = self.touches.remove(&id) else { return false };
        let Some(key) = self.keyboard.find_key(touch.down_pos()).map(|k| &self.keyboard.keys[k]) else { return false };
        if dictionary_letter(letter) == WILDCARD || matches!(key.letter, 0 | b' ' | WILDCARD) {
            return false;
        }

        // For the search it is a tap in the middle of the key. How long it took says nothing about double letters.
        const TAP: f64 = 0.08;
        const FRAME: f64 = 1.0 / 60.0;
        let start = time - TAP;
        let mut tap = StrokeSampler::new(start);
        tap.advance(&self.keyboard, key.center, start);
        let mut after = FRAME;
        while after < TAP {
            tap.frame(&self.keyboard, start + after, FRAME);
            after += FRAME;
        }
        let own = key.letter;
        let mut s = tap.lift(&self.keyboard, key.center, time);
        for p in s.points.iter_mut().chain(&mut s.check_points) {
            p.keys.retain(|k| k.letter == own);
            for k in &mut p.keys {
                k.letter = dictionary_letter(letter); // another one than the key's for æ, œ and ß
                k.accent = if letter.is_ascii() { 0 } else { letter as u32 };
            }
        }
        self.add(s);
        true
    }

    /// Taps in the middle of each key. False if there are none for this word.
    pub fn tap_word(&mut self, letters: &[char]) -> bool {
        const LONGEST: usize = 24;
        const HELD: f64 = 0.06;
        const APART: f64 = 0.2;
        let center = |&c: &char| {
            let letter = dictionary_letter(c);
            self.keyboard.keys.iter().find(|k| k.letter == letter && letter.is_ascii_lowercase()).map(|k| k.center)
        };
        let Some(centers) = letters.iter().map(center).collect::<Option<Vec<_>>>() else { return false };
        if centers.is_empty() || centers.len() > LONGEST {
            return false;
        }
        for (i, &at) in centers.iter().enumerate() {
            let time = i as f64 * APART;
            self.down(0, at, time);
            self.up(0, at, time + HELD);
        }
        true
    }

    fn add(&mut self, mut s: Stroke) {
        let unit = self.keyboard.unit;
        let _ = self.touches.values().any(|t| skip_pushed_start(&mut s, t.points(), unit))
            || self.strokes.iter().any(|o| skip_pushed_start(&mut s, o.points.iter(), unit));
        if self.strokes.iter_mut().any(|o| skip_pulled_end(o, &s)) {
            self.best_scores.clear();
            self.pieces.clear();
        }
        self.strokes.push(s);
    }

    // The word

    /// What the fingers did since the last clear(), without the ones that are still down
    pub fn strokes(&self) -> &[Stroke] {
        &self.strokes
    }

    pub fn clear(&mut self) {
        self.next_word.clear();
        self.next_word();
    }

    /// The word is done. What [`Engine::started_new_word`] found stays.
    pub fn next_word(&mut self) {
        self.strokes.clear();
        self.best_scores.clear();
        self.pieces.clear();
        self.undone = 0;
        for s in std::mem::take(&mut self.next_word) {
            self.add(s);
        }
    }

    /// Takes back the last strokes, all those that overlap. False if there are none.
    pub fn undo(&mut self) -> bool {
        if self.strokes.is_empty() {
            return false;
        }
        self.strokes.truncate(self.without_last(self.strokes.len()));
        self.best_scores.truncate(self.strokes.len() + 1);
        self.pieces.retain(|&(_, to), _| to <= self.strokes.len());
        self.undone = if self.strokes.is_empty() { 0 } else { self.undone + 1 };
        true
    }

    /// How often that happened in this word
    pub fn undone(&self) -> usize {
        self.undone
    }

    /// The strokes before the last group of overlapping ones, among the first `count`
    fn without_last(&self, mut count: usize) -> usize {
        let mut start = f64::INFINITY;
        while count > 0 {
            count -= 1;
            start = min(start, self.strokes[count].start_time);
            if self.strokes[..count].iter().all(|s| s.end_time <= start) {
                break;
            }
        }
        count
    }

    fn timeline(&self, strokes: &[Stroke]) -> Timeline {
        Timeline::new(strokes, &self.keyboard, &self.options.timeline)
    }

    fn search(&self, t: &Timeline, dictionary: &Dictionary, options: SearchOptions, most: usize) -> Vec<Candidate> {
        let mut search = Search::new(t, dictionary, &self.keyboard, options, &self.options.expected_words);
        search.run();
        search.results(most)
    }

    /// A part of the strokes as a word of its own
    fn search_part(&self, dictionary: &Dictionary, strokes: &[Stroke], most: usize) -> Vec<Candidate> {
        if strokes.is_empty() {
            return Vec::new();
        }
        self.search(&self.timeline(strokes), dictionary, SearchOptions { visit_limit: 4, effort: None }, most)
    }

    /// The words the strokes may stand for, best first. The text may be two words.
    pub fn candidates(&mut self, dictionary: &Dictionary, most: usize) -> Vec<Candidate> {
        self.candidates_of(dictionary, most, self.strokes.len())
    }

    /// The same for the first `count` strokes, in the order they ended
    pub fn candidates_of(&mut self, dictionary: &Dictionary, most: usize, count: usize) -> Vec<Candidate> {
        let strokes = &self.strokes[..count.min(self.strokes.len())];
        if strokes.is_empty() {
            return Vec::new();
        }
        let t = self.timeline(strokes);
        let mut words = self.search(&t, dictionary, self.options.search, most.max(7));
        let doubtful = words.first().is_none_or(|w| w.score < DOUBTFUL);
        let mut tried = false;
        // Without pauses, a tap that is low is a letter: "should", then "not".
        if self.options.breaks.at_space_taps
            && !self.options.breaks.conventional
            && doubtful
            && !t.only_taps
            && let Some(tap) = self.space_tap(strokes)
        {
            words = self.with_two_words(dictionary, strokes, words, Split { first_until: tap, second_from: tap + 1 }, SPACE_TAP_FACTOR);
            tried = true;
        }
        let mut shorter = None;
        if self.options.breaks.at_pauses
            && !tried
            && !(t.only_taps && steady_taps(strokes))
            && let Some(p) = self.longest_pause(strokes).filter(|p| p.likelihood > 0.36)
        {
            words = self.with_two_words(dictionary, strokes, words, Split { first_until: p.before, second_from: p.before }, p.likelihood);
            if words.first().is_some_and(|w| w.split.is_some()) {
                shorter = Some(p.duration / self.options.breaks.pause * 0.85);
            }
            tried = true;
        }
        if self.options.breaks.conventional {
            let mut pieces = std::mem::take(&mut self.pieces);
            let strokes = &self.strokes[..count.min(self.strokes.len())];
            let search = |part: &[Stroke]| self.search_part(dictionary, part, 3);
            words.extend(several_words(strokes, &self.keyboard, dictionary, &mut pieces, search));
            words = sort_vec(words, |a, b| b.score < a.score);
            self.pieces = pieces;
        }
        if doubtful
            && !tried
            && let Some(s) = possessive(&t)
        {
            let end = self.search_part(dictionary, &strokes[s..], 1);
            if end.first().is_some_and(|w| w.text == "'s") {
                words = self.with_two_words(dictionary, strokes, words, Split { first_until: s, second_from: s }, SPACE_TAP_FACTOR);
            }
        }
        if let Some(shorter) = shorter {
            self.impatience.value = min(self.impatience.value, shorter);
            self.impatience.middle = min(self.impatience.middle, shorter);
        }
        words.truncate(most);
        words
    }

    /// Longer words that begin with what the strokes may stand for, best first. The ones used lately come before others.
    pub fn completions(&mut self, dictionary: &Dictionary, recent: &RecentWords, most: usize, now: f64) -> Vec<Completion> {
        if self.strokes.is_empty() {
            return Vec::new();
        }
        let words = self.candidates(dictionary, 9);
        complete(&self.timeline(&self.strokes), dictionary, &self.keyboard, recent, &words, most, now)
    }

    /// How many of the strokes to take. When the last ones turn a good word into nonsense, it is better to leave them out.
    pub fn sensible_strokes(&mut self, dictionary: &Dictionary) -> usize {
        /// More than a fifth of any score
        const SURELY_FINE: f32 = 4.0;
        self.best_scores.resize(self.strokes.len() + 1, None);
        let mut count = self.strokes.len();
        let mut fewer = self.without_last(count);
        if fewer == 0 {
            return count;
        }
        let mut score = self.best_score(dictionary, count);
        while fewer > 0 && score < SURELY_FINE {
            let before = self.best_score(dictionary, fewer);
            if score > 0.5 && before * 0.2 < score {
                break;
            }
            score = before;
            count = fewer;
            fewer = self.without_last(count);
        }
        count
    }

    fn best_score(&mut self, dictionary: &Dictionary, count: usize) -> f32 {
        if let Some(score) = self.best_scores[count] {
            return score;
        }
        let score = self.candidates_of(dictionary, 1, count).first().map_or(0.0, |w| w.score);
        self.best_scores[count] = Some(score);
        score
    }

    // Two words

    /// Reads the strokes as two words, too.
    fn with_two_words(
        &self,
        dictionary: &Dictionary,
        strokes: &[Stroke],
        mut words: Vec<Candidate>,
        split: Split,
        factor: f32,
    ) -> Vec<Candidate> {
        let first = self.search_part(dictionary, &strokes[..split.first_until], 1);
        let second = self.search_part(dictionary, &strokes[split.second_from..], 3);
        let Some(first) = first.first() else { return words };
        words.extend(second.iter().map(|c| Candidate {
            text: format!("{}{}{}", first.text, if c.text == "'s" { "" } else { " " }, c.text),
            score: (first.score + c.score) * 0.5 * factor,
            split: Some(split),
        }));
        sort_vec(words, |a, b| b.score < a.score)
    }

    /// How many strokes wait for the next word
    pub fn put_aside(&self) -> usize {
        self.next_word.len()
    }

    /// Whether there is more than taps among the strokes, from one of them on
    pub fn swipes_from(&self, first: usize) -> bool {
        self.strokes[first..].iter().any(|s| !s.is_simple_tap(&self.keyboard))
    }

    /// Puts the strokes of the second word aside until the next one, and leaves those of the first.
    pub fn split(&mut self, at: Split) {
        self.next_word = self.strokes.split_off(at.second_from);
        self.strokes.truncate(at.first_until);
        self.best_scores.clear();
        self.pieces.clear();
    }

    /// The stroke that may have been meant for the space bar: a tap right above it, lower than what is around it
    fn space_tap(&self, strokes: &[Stroke]) -> Option<usize> {
        let k = &self.keyboard;
        let from = (f64::from(k.space_bar()?.top) + f64::from(k.row_height) * f64::from(-0.74f32)) as i32 as f32;
        let lower = k.row_height * 0.23;
        let alone = |&i: &usize| {
            let tap = &strokes[i];
            if !tap.is_simple_tap(k) || tap.down_pos.y <= from {
                return false;
            }
            let y = tap.lowest_y();
            let before = strokes[..i].iter().fold(0.0, |y, s| max(y, s.lowest_y()));
            lower + before < y
                && strokes.iter().enumerate().filter(|&(j, _)| j != i).all(|(j, s)| {
                    let far = (s.down_pos.x - tap.down_pos.x) / k.key_width >= 1.4;
                    let above = j < i || if far { s.lowest_y() < y } else { lower + s.lowest_y() < y };
                    above && !(s.overlaps(tap) && (s.encloses(tap) || tap.encloses(s)))
                })
        };
        (1..strokes.len().saturating_sub(1)).find(alone)
    }

    /// Short ways between two taps take time as well, which is not a pause.
    fn usual_pause(&self, from: Vec2, to: Vec2, points: usize) -> f32 {
        let units = self.keyboard.unit_distance(from, to);
        let mut part = tuning::TIME_TO_NEXT_KEY.at(units);
        if units < 0.45 && points == 1 {
            part += 0.05;
        }
        part * self.options.breaks.pause * 4.0
    }

    fn expected_pause(&self) -> f32 {
        self.options.breaks.pause * self.impatience.value
    }

    fn longest_pause(&self, strokes: &[Stroke]) -> Option<Pause> {
        let expected = self.options.breaks.pause;
        let by_start = by_start(strokes);
        let first = &strokes[by_start[0]];
        let (mut end, mut at) = (first.end_time, first.up_pos);
        let mut longest = -1.0f32;
        let mut usual = 0.0;
        let mut second_word = None;
        let mut pauses: Vec<(usize, f32)> = Vec::new();
        for (i, &stroke) in by_start.iter().enumerate().skip(1) {
            let s = &strokes[stroke];
            if s.start_time > end + 0.01 {
                let duration = (s.start_time - end) as f32;
                if expected < duration {
                    pauses.iter_mut().for_each(|p| p.1 = 0.01);
                }
                pauses.push((stroke, duration));
                if longest < duration || expected < duration {
                    let points = by_start[i..].iter().map(|&k| strokes[k].points.len()).sum();
                    longest = duration;
                    second_word = Some(stroke);
                    usual = self.usual_pause(s.down_pos, at, points);
                }
            } else if end >= s.end_time {
                continue;
            }
            end = s.end_time;
            at = s.up_pos;
        }
        let second_word = second_word?;
        // The strokes are in the order they ended. The second word starts at the first one that is together with the one after the
        // pause; if that is another one, the pause counts as one of the others below.
        let before = (0..strokes.len()).find(|&i| i == second_word || together(strokes, &by_start, i, second_word))?;
        let mut likelihood = 0.0;
        if longest > 0.04 {
            // Who pauses like that all the time does not mean anything by it.
            let others = pauses.iter().filter(|&&(stroke, duration)| stroke != before && duration / longest > 0.7).count();
            let relative = (longest - usual) / self.expected_pause();
            likelihood = match others {
                0 => tuning::PAUSE_IS_SPACE.at(relative),
                1 => tuning::PAUSE_IS_SPACE_WITH_RIVAL.at(relative),
                _ => 0.0,
            };
        }
        Some(Pause { duration: longest, before, likelihood })
    }

    fn only_taps(&self) -> bool {
        self.strokes.iter().all(|s| s.is_simple_tap(&self.keyboard))
    }

    fn slow_strokes(&self) -> bool {
        self.strokes.len() + 2 * self.undone >= self.options.breaks.slow_strokes
    }

    /// After this long, a pause ends the word whatever the strokes look like.
    fn longest_wait(&self) -> f32 {
        let pause = self.expected_pause();
        max(min(pause + 0.25, 0.67), pause)
    }

    fn last_end(&self) -> Option<&Stroke> {
        self.strokes.iter().reduce(|a, b| if a.end_time < b.end_time { b } else { a })
    }

    /// Since the last stroke, without the time it takes to get there
    fn pause_before(&self, pos: Vec2, time: f64) -> f32 {
        self.last_end().map_or(0.0, |last| (time - last.end_time) as f32 - self.usual_pause(last.up_pos, pos, 1))
    }

    /// Whether the pauses between the letters are those of somebody who types slowly
    fn is_pecking(&self) -> bool {
        const SLOW: f64 = 0.2;
        if !self.only_taps() || !steady_taps(&self.strokes) {
            return false;
        }
        let lasts = |s: &[Stroke]| {
            let starts = || s.iter().map(|s| s.start_time);
            starts().fold(f64::MIN, f64::max) - starts().fold(f64::MAX, f64::min)
        };
        self.slow_strokes() || (self.strokes.len() == 3 && lasts(&self.strokes) > 2.0 * SLOW)
    }

    /// With pauses: whether a touch at `time` starts another word. If so, take the candidates and clear() before down().
    pub fn starts_new_word(&self, pos: Vec2, time: f64) -> bool {
        if !self.options.breaks.at_pauses || self.strokes.is_empty() || self.is_touching() || self.is_pecking() {
            return false;
        }
        let letter = self.keyboard.find_key(pos).map_or(0, |k| self.keyboard.keys[k].letter);
        if matches!(letter, 0 | b' ') {
            return false;
        }
        let pause = self.pause_before(pos, time);
        self.longest_wait() < pause || (self.expected_pause() <= pause && !self.only_taps())
    }

    /// With pauses, after up(): whether the last stroke belongs to another word after all, as it is a swipe after a pause and not one
    /// more tap. If so, it is not among the strokes until [`Engine::next_word`]: take the candidates before that.
    pub fn started_new_word(&mut self) -> bool {
        if !self.options.breaks.at_pauses || self.strokes.len() < 2 {
            return false;
        }
        let Some(last) = self.strokes.pop_if(|s| !s.is_simple_tap(&self.keyboard)) else { return false };
        let start = self.touches.values().map(StrokeSampler::start_time).fold(last.start_time, min);
        let pause = self
            .last_end()
            .map_or(0.0, |before| (start - before.end_time) as f32 - self.usual_pause(before.up_pos, last.down_pos, last.points.len()));
        if self.expected_pause() <= pause {
            self.best_scores.clear();
            self.next_word.push(last);
            return true;
        }
        self.strokes.push(last);
        false
    }

    /// With pauses: how long after a stroke another one starts a new word, in seconds. None while letters are tapped slowly
    pub fn pause_needed(&self) -> Option<f32> {
        if self.options.breaks.conventional || self.is_pecking() {
            None
        } else if self.only_taps() {
            Some(self.longest_wait())
        } else {
            Some(self.expected_pause())
        }
    }

    /// Whether that much time passed for swipes, whatever the last strokes were
    pub fn paused(&self, pos: Vec2, time: f64) -> bool {
        self.expected_pause() <= self.pause_before(pos, time)
    }

    /// With pauses: whether the word is complete because nothing happened for long enough. To be asked on every frame
    pub fn finished_by_pause(&self, time: f64) -> bool {
        let breaks = &self.options.breaks;
        // What is only tapped may be the beginning of anything.
        let open = if breaks.conventional { self.only_taps() } else { self.is_pecking() || (self.only_taps() && self.slow_strokes()) };
        if !(breaks.at_pauses || breaks.conventional) || self.is_touching() || open {
            return false;
        }
        self.last_end().is_some_and(|last| f64::from(self.longest_wait() + breaks.stay) < time - last.end_time + -0.14)
    }
}

/// Thumbs that meet push each other aside. Such a move at the start of a stroke, away from where the other finger just was, is not a
/// letter.
fn skip_pushed_start<'p>(s: &mut Stroke, other: impl DoubleEndedIterator<Item = &'p Point> + Clone, unit: f32) -> bool {
    let [first, second, ..] = &mut s.points[..] else { return false };
    let Some(last) = other.clone().next_back().filter(|_| first.has(flag::DETACHABLE)) else { return false };
    let push = (first.smoothed - second.smoothed).normalized();
    let mut pushed = other.clone().any(|p| {
        let d = p.smoothed - first.smoothed;
        let since = first.time - p.time;
        d.length() < unit * 3.0 && since < 0.15 && since > 0.02 && f64::from(push.dot(d.normalized())) > 0.64
    });
    if !pushed {
        let since = (first.time - last.settle_time) as f32;
        let away = f64::from((last.smoothed - first.smoothed).normalized().dot(push));
        pushed = away > 0.965 && since >= 0.0 && f64::from(since) < 0.1;
    }
    if pushed {
        first.mark_skippable();
    }
    pushed
}

/// The same at the end of a stroke, towards the place the other finger touches next
fn skip_pulled_end(s: &mut Stroke, next: &Stroke) -> bool {
    let since = next.start_time - s.end_time;
    let ([.., before, last], Some(next)) = (&mut s.points[..], next.points.first()) else { return false };
    if !last.has(flag::DETACHABLE) || last.has(flag::SKIPPABLE) {
        return false;
    }
    let ahead = next.rest - last.smoothed;
    let way = last.smoothed - before.smoothed;
    let pulled = degrees(angle_between(way, ahead)).abs() <= 45.0 && since >= 0.0 && since <= seconds(0.24);
    if pulled {
        last.mark_skippable();
    }
    pulled
}

/// The stroke that starts an 's at the end
fn possessive(t: &Timeline) -> Option<usize> {
    let [_, _, .., apostrophe, s] = t.stops[..] else { return None };
    let (apostrophe, s) = (&t.spots[apostrophe], &t.spots[s]);
    let fits = s.probably(b's', 3.0) && apostrophe.probably(WILDCARD, 3.0) && apostrophe.has(flag::FIRST);
    (fits && apostrophe.stroke > 0).then_some(apostrophe.stroke)
}

fn by_start(strokes: &[Stroke]) -> Vec<usize> {
    let mut out: Vec<usize> = (0..strokes.len()).collect();
    out.sort_by(|&a, &b| strokes[a].start_time.total_cmp(&strokes[b].start_time));
    out
}

/// Whether two strokes overlap, directly or with others in between
fn together(strokes: &[Stroke], by_start: &[usize], a: usize, b: usize) -> bool {
    let (first, second) = if strokes[a].start_time < strokes[b].start_time { (a, b) } else { (b, a) };
    let mut end = -1.0;
    for &i in by_start {
        let s = &strokes[i];
        if i == first {
            end = s.end_time;
        } else if end >= 0.0 && s.start_time < end {
            end = max(end, s.end_time);
        } else if end >= 0.0 {
            return false;
        }
        if i == second {
            return true;
        }
    }
    false
}

/// Letters tapped at an even pace come from somebody who types slowly. A pause that breaks the pace later does not count.
fn steady_taps(strokes: &[Stroke]) -> bool {
    let intervals: Vec<f64> = by_start(strokes).windows(2).map(|w| strokes[w[1]].start_time - strokes[w[0]].start_time).collect();
    let mut even = true;
    for n in 3..=strokes.len() {
        let intervals = &intervals[..n - 1];
        let sum = intervals.iter().fold(0.0f32, |sum, d| (f64::from(sum) + d) as f32);
        let usual = sum / (n - 1) as f32;
        even = intervals.iter().all(|&d| (f64::from(usual) * 1.2) as f32 >= d as f32 && d as f32 >= usual * 0.8);
        if even && (n >= 4 || usual > 0.2) {
            return true;
        }
    }
    even
}
