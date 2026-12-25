//! How well a stroke covers a key or a direction.

use crate::keys::AREAS;
use crate::math::{Vec2, max, min, vec2};
use crate::tuning;

/// The mean of some numbers, 1 for none.
#[derive(Clone, Copy, Debug, Default)]
pub struct RunningMean {
    pub count: i32,
    pub sum: f32,
}

impl RunningMean {
    pub fn add(&mut self, value: f32, times: i32) {
        self.count += times;
        self.sum += times as f32 * value;
    }

    pub fn mean(&self) -> f32 {
        if self.count == 0 { 1.0 } else { self.sum / self.count as f32 }
    }
}

/// The same with fractional weights.
#[derive(Clone, Copy, Debug, Default)]
pub struct WeightedMean {
    pub weight: f32,
    pub sum: f32,
}

impl WeightedMean {
    pub fn add(&mut self, value: f32, weight: f32) {
        self.weight += weight;
        self.sum += value * weight;
    }

    pub fn mean(&self) -> f32 {
        if self.weight < 0.001 { 1.0 } else { self.sum / self.weight }
    }
}

/// The best coverage seen of every key.
#[derive(Clone, Debug)]
pub struct KeyCoverage([f32; AREAS]);

impl Default for KeyCoverage {
    fn default() -> KeyCoverage {
        KeyCoverage([-1.0; AREAS])
    }
}

impl KeyCoverage {
    pub fn record(&mut self, area: usize, coverage: f32) {
        self.0[area] = max(self.0[area], coverage);
    }

    /// Below 0 if the key was never touched.
    pub fn of(&self, area: usize) -> f32 {
        self.0[area]
    }
}

const BUCKETS: usize = 32;

/// The directions a stroke moved in, in buckets of 11.25 degrees.
#[derive(Clone, Debug, Default)]
pub struct DirectionCoverage([f32; BUCKETS]);

impl DirectionCoverage {
    /// Marks the directions within `width` degrees, falling off with the angle.
    pub fn record(&mut self, direction: Vec2, width: f32, weight: f32) {
        let angle = direction.degrees();
        for (i, bucket) in self.0.iter_mut().enumerate() {
            let mut diff = (i * 360) as f32 * (1.0 / BUCKETS as f32) - angle;
            diff -= (diff as i32 / 360 * 360) as f32;
            while diff >= 180.0 {
                diff -= 360.0;
            }
            while diff < -180.0 {
                diff += 360.0;
            }
            let closeness = max(1.0 - diff.abs() / width, 0.0);
            *bucket = max(*bucket, closeness.powf(1.2) * weight);
        }
    }

    pub fn merge(&mut self, other: &DirectionCoverage, weight: f32) {
        for (bucket, o) in self.0.iter_mut().zip(other.0) {
            *bucket = max(*bucket, o * weight);
        }
    }

    pub fn of(&self, direction: Vec2) -> f32 {
        let mut angle = direction.degrees();
        if angle < 0.0 {
            angle += 360.0;
        }
        self.0[(angle / (360.0 / BUCKETS as f32) + 0.5) as usize % BUCKETS]
    }
}

/// Of a key for a stroke that passes `a` and `b`.
pub fn key_coverage(a: Vec2, b: Vec2, key: Vec2, unit: f32) -> f32 {
    let distance = |p: Vec2| {
        let d = p - key;
        vec2(d.x / unit, d.y / unit).length()
    };
    tuning::KEY_DISTANCE.at(min(distance(a), distance(b)))
}
