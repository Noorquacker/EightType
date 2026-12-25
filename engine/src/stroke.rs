//! One finger from touching down to lifting, as the few points that may stand for letters.

use crate::keys::Geometry;
use crate::math::{Vec2, max, min};
use crate::tuning;

/// A key that a point may mean.
#[derive(Clone, Copy, Debug)]
pub struct KeyHit {
    pub key: Vec2,
    pub letter: u8,
    /// An accented letter that was chosen, or 0.
    pub accent: u32,
    pub score: f32,
}

impl KeyHit {
    pub const MAX_SCORE: f32 = 6.0;
}

/// What is known of a point, as bits
pub mod flag {
    /// The finger nearly stopped.
    pub const PAUSE: u16 = 1;
    /// It was slow until here.
    pub const SPEED_UP: u16 = 2;
    /// It was fast until here.
    pub const SLOW_DOWN: u16 = 4;
    /// Any of these three
    pub const PACE_CHANGE: u16 = 8;
    pub const SLOWING: u16 = 0x10;
    pub const TURNED_BACK: u16 = 0x20;
    /// May be an accident at the start or end of the stroke.
    pub const DETACHABLE: u16 = 0x40;
    /// Surely is.
    pub const SKIPPABLE: u16 = 0x80;
    pub const FIRST: u16 = 0x100;
    pub const LAST: u16 = 0x200;
    /// Sampled in passing over a key, not a stop of the finger
    pub const CHECK: u16 = 0x400;
}

#[derive(Clone, Debug)]
pub struct Point {
    /// The point before
    pub came_from: Vec2,
    /// Where the finger was when the point began
    pub rest: Vec2,
    /// Where it is
    pub smoothed: Vec2,
    /// The same, extended in the direction of the movement
    pub slide_pos: Vec2,
    pub direction: Vec2,
    /// The last time the point moved with the finger
    pub focus_time: f64,
    /// When the finger got there
    pub time: f64,
    /// When it was closest
    pub settle_time: f64,
    /// The last time it was about as close
    pub last_settle_time: f64,
    pub leave_time: f64,
    /// Keys along the way
    pub arc_index: f32,
    pub dwell: f32,
    pub flags: u16,
    /// The lowest one on a check point, pixels per second
    pub speed: f32,
    pub duration: f32,
    /// How long the finger rested
    pub focus_duration: f32,
    pub key: Option<usize>,
    /// Degrees
    pub turn_angle: f32,
    /// The best one last
    pub keys: Vec<KeyHit>,
    pub important: bool,
    pub importance: f32,
    /// What it costs to pass the point by
    pub skip_mult: f32,
    /// Letters this point adds to the soft index
    pub letter_weight: f32,
    pub index_weight: f32,
    pub first_stop_weight: f32,
    /// For using this stop and its neighbour
    pub prev_pair_mult: f32,
    pub next_pair_mult: f32,
}

impl Default for Point {
    fn default() -> Point {
        let zero = Vec2::default();
        Point {
            came_from: zero,
            rest: zero,
            smoothed: zero,
            slide_pos: zero,
            direction: zero,
            focus_time: 0.0,
            time: 0.0,
            settle_time: 0.0,
            last_settle_time: 0.0,
            leave_time: 0.0,
            arc_index: 0.0,
            dwell: 0.0,
            flags: 0,
            speed: 99999.0,
            duration: 0.0,
            focus_duration: 0.0,
            key: None,
            turn_angle: 0.0,
            keys: Vec::new(),
            important: false,
            importance: 0.0,
            skip_mult: 1.0,
            letter_weight: 1.0,
            index_weight: 1.0,
            first_stop_weight: 1.0,
            prev_pair_mult: 1.0,
            next_pair_mult: 1.0,
        }
    }
}

impl Point {
    pub fn has(&self, flags: u16) -> bool {
        self.flags & flags != 0
    }

    /// Whether a letter's key scores more than this.
    pub fn probably(&self, letter: u8, score: f32) -> bool {
        self.keys.iter().any(|k| k.letter == letter && score < k.score)
    }

    /// How important the point is, and what it costs to pass it by.
    pub fn sync_importance(&mut self) {
        let mut importance = 0.0;
        if !self.has(flag::CHECK) {
            let f = self.focus_duration / 0.07;
            importance = if f >= 0.0 { min(5.0, f) } else { 0.0 };
            if self.has(flag::FIRST) {
                importance = max(importance, 7.0);
            }
            if self.has(flag::LAST) {
                importance = max(importance, 4.5);
            }
            if self.turn_angle > 30.0 {
                let turn = if self.turn_angle > 90.0 {
                    6.0
                } else if self.turn_angle > 45.0 {
                    4.6
                } else {
                    3.34
                };
                importance = max(importance, turn);
            }
        }
        if self.has(flag::PACE_CHANGE) {
            importance = max(importance, 0.73);
        }
        self.importance = importance;
        self.important = importance > 0.7;

        self.skip_mult = if self.has(flag::SKIPPABLE) {
            1.0
        } else if self.has(flag::FIRST | flag::LAST) {
            0.4
        } else if self.dwell > 0.11 {
            0.1
        } else if self.has(flag::PACE_CHANGE) {
            0.3
        } else {
            tuning::PASSING_A_TURN.at(self.turn_angle)
        };
    }

    pub fn mark_skippable(&mut self) {
        self.flags |= flag::SKIPPABLE;
        self.sync_importance();
    }
}

#[derive(Clone, Debug, Default)]
pub struct Stroke {
    pub points: Vec<Point>,
    pub check_points: Vec<Point>,
    pub start_time: f64,
    pub end_time: f64,
    pub down_pos: Vec2,
    pub up_pos: Vec2,
}

impl Stroke {
    pub fn is_simple_tap(&self, keyboard: &Geometry) -> bool {
        let scale = keyboard.screen_scale;
        let (Some(first), Some(last)) = (self.points.first(), self.points.last()) else { return true };
        if scale * 1.2 < keyboard.unit_distance(self.down_pos, self.up_pos) || self.points.iter().any(|p| p.key != first.key) {
            return false;
        }
        let allowed = tuning::TAP_TOLERANCE.at((self.end_time - self.start_time) as f32);
        first.rest.distance(last.smoothed) < allowed * scale * 40.0
    }

    pub fn overlaps(&self, other: &Stroke) -> bool {
        self.start_time < other.end_time && other.start_time < self.end_time
    }

    pub fn encloses(&self, other: &Stroke) -> bool {
        self.start_time < other.start_time && other.end_time < self.end_time
    }

    /// The largest y, 0 at least
    pub fn lowest_y(&self) -> f32 {
        self.points.iter().fold(0.0, |y, p| max(y, max(p.rest.y, p.smoothed.y)))
    }
}
