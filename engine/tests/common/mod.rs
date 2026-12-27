//! Fingers that swipe and tap words on [`qwerty`], and somebody who types with them.
#![allow(dead_code, reason = "not every test needs all of it")]

use noortype_engine::composer::{Composer, Suggestion};
use noortype_engine::dictionary::Dictionary;
use noortype_engine::engine::Engine;
use noortype_engine::keys::{Key, qwerty};
use noortype_engine::math::{Vec2, vec2};

pub const FRAME: f64 = 1.0 / 60.0;

/// Numbers that are the same each time
pub struct Random(u64);

impl Random {
    pub fn new(seed: u64) -> Random {
        Random(seed)
    }

    pub fn next(&mut self) -> u64 {
        self.0 = self.0.wrapping_add(0x9e37_79b9_7f4a_7c15);
        let z = (self.0 ^ self.0 >> 30).wrapping_mul(0xbf58_476d_1ce4_e5b9);
        let z = (z ^ z >> 27).wrapping_mul(0x94d0_49bb_1331_11eb);
        z ^ z >> 31
    }

    pub fn below(&mut self, n: usize) -> usize {
        (self.next() % n as u64) as usize
    }

    /// From 0 to 1
    pub fn part(&mut self) -> f64 {
        (self.next() >> 11) as f64 / (1u64 << 53) as f64
    }

    /// Around 0, as far as `amount` most of the time
    pub fn jitter(&mut self, amount: f32) -> Vec2 {
        let length = amount * (-2.0 * (1.0 - self.part()).ln()).sqrt() as f32;
        let (sin, cos) = (self.part() * std::f64::consts::TAU).sin_cos();
        vec2(length * cos as f32, length * sin as f32)
    }
}

#[derive(Clone, Copy)]
pub struct Style {
    pub two_fingers: bool,
    /// From one letter to the next
    pub letter_time: f64,
    /// Of that, on the letter
    pub dwell: f64,
    pub noise: f32,
    pub tap: bool,
    pub seed: u64,
}

pub const TWO_FINGERS: Style = Style { two_fingers: true, letter_time: 0.11, dwell: 0.02, noise: 3.0, tap: false, seed: 1 };
pub const ONE_FINGER: Style = Style { two_fingers: false, ..TWO_FINGERS };
pub const FAST: Style = Style { letter_time: 0.07, ..TWO_FINGERS };
pub const TAPS: Style = Style { tap: true, ..TWO_FINGERS };

#[derive(Clone, Copy, PartialEq)]
pub enum Action {
    Down,
    Move,
    Up,
}

#[derive(Clone, Copy)]
pub struct Event {
    pub time: f64,
    pub finger: i32,
    pub action: Action,
    pub pos: Vec2,
}

pub fn key_center(letter: char) -> Vec2 {
    let rows = [("qwertyuiop", 27.0, 81.0), ("asdfghjkl'", 48.0, 135.0), ("zxcvbnm", 108.0, 189.0)];
    let on = |&(letters, x, y): &(&str, f32, f32)| letters.find(letter).map(|i| vec2(x + 54.0 * i as f32, y));
    rows.iter().find_map(on).unwrap_or(vec2(270.0, 243.0)) // space bar
}

/// What the left thumb types on a split keyboard
pub const LEFT_HALF: &str = "qwertasdfgzxcvb";

/// Each finger visits its letters at the times they are due, and is down from its first to its last one.
pub fn swipe(word: &str, style: Style) -> Vec<Event> {
    swipe_split(word, style, 0.0)
}

/// The same with a gap in the middle of the keyboard
pub fn swipe_split(word: &str, style: Style, gap: f32) -> Vec<Event> {
    let mut random = Random::new(style.seed);
    let mut stops = [Vec::new(), Vec::new()];
    for (i, letter) in word.chars().enumerate() {
        let right = !LEFT_HALF.contains(letter);
        let center = key_center(letter) + vec2(if right { gap } else { 0.0 }, 0.0);
        stops[usize::from(right && style.two_fingers)].push((i as f64 * style.letter_time, center + random.jitter(style.noise)));
    }
    let mut out = Vec::new();
    for (finger, stops) in (0..).zip(&stops) {
        for stops in stops.chunks(if style.tap { 1 } else { word.len() }) {
            let (begin, (last, last_pos)) = (stops[0].0, stops[stops.len() - 1]);
            let end = last + style.dwell + 0.02;
            let (mut leg, mut time) = (0, begin);
            while time < end {
                while stops.get(leg + 1).is_some_and(|next| time >= next.0) {
                    leg += 1;
                }
                let mut pos = stops[leg].1;
                if let Some(next) = stops.get(leg + 1) {
                    let from = stops[leg].0 + style.dwell;
                    let u = ((time - from) / (next.0 - from)).clamp(0.0, 1.0) as f32;
                    pos = pos.lerp(next.1, u * u * u * (10.0 - 15.0 * u + 6.0 * u * u));
                }
                let action = if time == begin { Action::Down } else { Action::Move };
                out.push(Event { time, finger, action, pos: pos + random.jitter(style.noise / 4.0) });
                time += 1.0 / 120.0;
            }
            out.push(Event { time: end, finger, action: Action::Up, pos: last_pos });
        }
    }
    out.sort_by(|a, b| a.time.total_cmp(&b.time));
    out
}

pub fn later(mut events: Vec<Event>, by: f64) -> Vec<Event> {
    events.iter_mut().for_each(|e| e.time += by);
    events
}

/// `start` is when the frames begin.
pub fn perform(engine: &mut Engine, events: &[Event], start: f64) {
    let mut next_frame = start + FRAME;
    for e in events {
        while next_frame <= e.time {
            engine.frame(next_frame, FRAME);
            next_frame += FRAME;
        }
        match e.action {
            Action::Down => engine.down(e.finger, e.pos, e.time),
            Action::Move => engine.moved(e.finger, e.pos, e.time),
            Action::Up => engine.up(e.finger, e.pos, e.time),
        }
    }
}

pub struct User {
    pub composer: Composer,
    pub now: f64,
}

impl User {
    pub fn new(words: &str) -> User {
        let mut composer = Composer::new(qwerty(540), Dictionary::parse(words));
        composer.options.auto_capitals = false;
        User { composer, now: 1000.0 }
    }

    pub fn type_as(&mut self, word: &str, style: Style) -> Vec<Suggestion> {
        self.now += 0.6;
        let events = later(swipe(word, style), self.now);
        perform(&mut self.composer.engine, &events, self.now);
        self.now = events[events.len() - 1].time;
        self.composer.suggestions(10, self.now)
    }

    pub fn swiped(&mut self, word: &str) -> String {
        self.type_as(word, TWO_FINGERS).first().map(|s| s.text.clone()).unwrap_or_default()
    }

    pub fn tapped(&mut self, word: &str) -> String {
        self.type_as(word, TAPS).first().map(|s| s.text.clone()).unwrap_or_default()
    }

    /// Of one of the suggestions, 0 if it is not there. Nothing stays typed.
    pub fn score(&mut self, typed: &str, of: &str) -> f32 {
        let all = self.type_as(typed, TWO_FINGERS);
        self.composer.engine.clear();
        all.iter().find(|s| s.text == of).map_or(0.0, |s| s.score)
    }

    pub fn commit(&mut self, text: &str) {
        self.composer.commit(text, self.now);
    }

    pub fn write(&mut self, word: &str) {
        self.type_as(word, TWO_FINGERS);
        self.commit(word);
    }

    pub fn before(&mut self, text: &str) {
        self.composer.set_text_before(text, self.now);
    }

    pub fn wait(&mut self, seconds: f64) {
        self.now += seconds;
        self.composer.update(self.now);
    }

    pub fn knows(&self, word: &str) -> bool {
        self.composer.dictionary().find(word).is_some()
    }

    /// The score of a word, from 0 to 255
    pub fn rated(&self, word: &str) -> u8 {
        self.composer.dictionary().find(word).expect(word).score
    }

    pub fn key(&self, letter: char) -> Key {
        // Not the shift key, which counts as the letter next to it.
        let is_it = |k: &&Key| k.letter == letter as u8 && k.right - k.left < 60;
        self.composer.engine.keyboard().keys.iter().find(is_it).expect("a letter").clone()
    }

    pub fn frame(&mut self) {
        self.now += FRAME;
        self.composer.engine.frame(self.now, FRAME);
    }

    pub fn tap(&mut self, key: char) {
        let at = self.key(key).center;
        self.now += 0.15;
        self.composer.engine.down(5, at, self.now);
        (0..4).for_each(|_| self.frame());
        self.composer.engine.up(5, at, self.now);
    }
}
