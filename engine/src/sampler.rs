//! Turns the raw positions of a finger into the few points that may stand for letters.

use std::collections::{BTreeMap, VecDeque};
use std::ops::{Deref, DerefMut};

use crate::keys::{Geometry, Key};
use crate::math::{Chaser, Vec2, clamp01, degrees, max, min, signed_pow, vec2};
use crate::sort::sort;
use crate::stroke::{KeyHit, Point, Stroke, flag};
use crate::tuning;

/// The time that was written as a float at first
const fn seconds(s: f32) -> f64 {
    s as f64
}

fn turn(before: Vec2, at: Vec2, after: Vec2) -> f32 {
    degrees((at - before).normalized().dot((after - at).normalized()).acos())
}

/// A finger that stayed for long may move further before that counts as a new point.
fn insensitivity(duration: f32) -> f32 {
    let f = duration / -0.28 + 1.7;
    if f >= 0.45 { min(1.7, f) } else { 0.45 }
}

/// Where the finger is, and how far it is from being up to speed.
#[derive(Clone, Copy, Debug, Default, PartialEq)]
struct Vec3 {
    x: f32,
    y: f32,
    z: f32,
}

impl std::ops::Add for Vec3 {
    type Output = Vec3;
    fn add(self, b: Vec3) -> Vec3 {
        Vec3 { x: self.x + b.x, y: self.y + b.y, z: self.z + b.z }
    }
}

impl std::ops::Sub for Vec3 {
    type Output = Vec3;
    fn sub(self, b: Vec3) -> Vec3 {
        Vec3 { x: self.x - b.x, y: self.y - b.y, z: self.z - b.z }
    }
}

impl std::ops::Mul<f32> for Vec3 {
    type Output = Vec3;
    fn mul(self, k: f32) -> Vec3 {
        Vec3 { x: self.x * k, y: self.y * k, z: self.z * k }
    }
}

/// A point while the finger is down
#[derive(Clone, Debug, Default)]
struct Draft {
    point: Point,
    /// From the point before
    farthest: Vec2,
    /// Where the slow chaser was
    trail_start: Vec2,
    trail_end: Vec2,
    /// The direction of the finger, from its lag
    heading: Vec2,
    resting: bool,
    /// The speed towards the next point
    roughness: f32,
    /// The number of the slow down it belongs to
    slow_down: u32,
    slow_down_ratio: f32,
    /// How far keys may be from the point
    reach: f32,
    first_sample: Option<usize>,
    last_sample: Option<usize>,
}

impl Deref for Draft {
    type Target = Point;
    fn deref(&self) -> &Point {
        &self.point
    }
}

impl DerefMut for Draft {
    fn deref_mut(&mut self) -> &mut Point {
        &mut self.point
    }
}

#[derive(Clone, Copy, Debug)]
struct Sample {
    pos: Vec2,
    time: f64,
    /// Repeats the last position
    frame: bool,
}

#[derive(Clone, Copy, Debug)]
struct Pace {
    duration: f32,
    /// Pixels per second
    speed: i32,
}

/// The duration of the latest paces, as many as it takes to get to `span`, and the way
fn recent<'a>(paces: impl Iterator<Item = &'a Pace>, span: f32) -> (f64, f64) {
    let (mut duration, mut way) = (0.0, 0.0);
    for p in paces {
        duration += f64::from(p.duration);
        way += f64::from(p.duration * p.speed as f32);
        if duration > seconds(span) {
            break;
        }
    }
    (duration, way)
}

#[derive(Clone, Debug, Default)]
pub struct StrokeSampler {
    points: Vec<Draft>,
    check_points: Vec<Draft>,
    samples: Vec<Sample>,
    start_time: f64,
    now: f64,
    end_time: f64,
    down_pos: Vec2,
    pos: Vec2,
    down: bool,
    key: Option<usize>,

    fast: Chaser<Vec2>,
    slow: Chaser<Vec2>,
    resting: Chaser<Vec3>,
    /// The distance of the slow chaser
    lag: Chaser<f32>,
    lag_shrinks: bool,

    paces: VecDeque<Pace>,
    /// Where and when the last pace ended
    pace: Option<(Vec2, f64)>,
    speed: Chaser<f32>,
    /// After a change of pace
    cooldown: Chaser<f32>,
    sped_up: bool,
    slowed_down: Option<f64>,
    slow_downs: u32,
}

impl StrokeSampler {
    pub fn new(time: f64) -> StrokeSampler {
        StrokeSampler { start_time: time, ..StrokeSampler::default() }
    }

    pub fn down_pos(&self) -> Vec2 {
        self.down_pos
    }

    pub fn start_time(&self) -> f64 {
        self.start_time
    }

    /// The points so far
    pub fn points(&self) -> impl DoubleEndedIterator<Item = &Point> + Clone {
        self.points.iter().map(|p| &p.point)
    }

    /// The finger stayed where it touched down, for more than so many seconds.
    pub fn rested(&self, keyboard: &Geometry, seconds: f64) -> bool {
        self.down
            && self.points.len() < 2
            && self.down_pos.distance(self.pos) <= keyboard.key_width * 0.3
            && self.start_time < self.now - seconds
    }

    /// The finger touches down at the first call and is moved by the others. Long ways are filled in every 4 pixels.
    pub fn advance(&mut self, keyboard: &Geometry, pos: Vec2, time: f64) {
        let (from, last) = (self.pos, self.now);
        let steps = if self.down { ((from.distance(pos) * 0.25).ceil() as i32).max(1) } else { 1 };
        for i in 1..=steps {
            let f = i as f32 / steps as f32;
            let part = f64::from(f);
            let (at, t) = if steps == 1 { (pos, time) } else { (from.lerp(pos, f), time * part + last * (1.0 - part)) };
            self.record(keyboard, at, t);
            self.samples.push(Sample { pos: at, time: t, frame: false });
        }
    }

    /// To be called for every frame on the screen while the finger is down, `elapsed` seconds after the last one. This measures how
    /// long the finger rests, even when no events arrive.
    pub fn frame(&mut self, keyboard: &Geometry, time: f64, elapsed: f64) {
        let steps = (elapsed * 60.0) as f32;
        self.record(keyboard, self.pos, time);
        let (fast_before, resting_before, lag_before) = (self.fast.value, self.resting.value, self.lag.value);
        self.resting.target = Vec3 { x: self.pos.x, y: self.pos.y, z: 0.0 };
        self.fast.target = self.pos;
        self.slow.target = self.pos;
        self.fast.step(0.329_999_98f32.powf(steps));
        self.resting.chase(0.67, steps);
        self.slow.step(0.8f32.powf(steps));
        let fast_moved = fast_before.distance(self.fast.value);
        let moved = self.resting.value - resting_before;
        let resting_moved = (moved.x * moved.x + moved.y * moved.y + moved.z * moved.z).sqrt();
        self.lag.target = self.slow.value.distance(self.pos);
        self.lag.chase(0.8, steps);
        self.lag_shrinks = self.lag.value < lag_before;

        let now = self.now;
        if let Some(p) = self.points.last_mut() {
            p.duration = (elapsed + f64::from(p.duration)) as f32;
            if resting_moved < keyboard.key_width * 0.012 {
                p.dwell = (elapsed + f64::from(p.dwell)) as f32;
            }
            let rest = clamp01((2.5 - fast_moved) / 2.5);
            let resting = rest > 0.25;
            if resting && !p.resting {
                p.time = now;
            }
            p.resting = resting;
            p.focus_duration = (f64::from(rest) * elapsed + f64::from(p.focus_duration)) as f32;
        }
        self.sync_reach();
        let pos = self.samples.last().map_or(Vec2::default(), |s| s.pos);
        self.samples.push(Sample { pos, time, frame: true });
    }

    pub fn lift(mut self, keyboard: &Geometry, pos: Vec2, time: f64) -> Stroke {
        self.record(keyboard, pos, time);
        self.release(keyboard, time)
    }

    /// Whether the finger came to another key
    fn track_key(&mut self, keyboard: &Geometry, pos: Vec2) -> bool {
        let (x, y) = (pos.x as i32, pos.y as i32);
        if let Some(k) = self.key.map(|k| &keyboard.keys[k])
            && (k.left..=k.right).contains(&x)
            && (k.top..=k.bottom).contains(&y)
        {
            return false;
        }
        let before = self.key;
        self.key = keyboard.find_key(pos);
        self.key != before
    }

    /// The point the finger was at, as far as it did not turn since. Not one it only went for later: that would be a stop in the middle
    /// of the way, where nobody stopped.
    fn point_at(&mut self, time: f64) -> Option<usize> {
        let mut best = None;
        let (mut least, mut turned) = (9999.0, 0.0);
        let count = self.points.len();
        for i in (0..count).rev() {
            let left = if i + 1 == count { self.end_time } else { self.points[i].leave_time };
            let d = (time - left).abs() as f32;
            let there = i == 0 || self.points[i - 1].leave_time <= time;
            if there && (best.is_none() || d < least) {
                least = d;
                best = Some(i);
            }
            if i + 1 < count && i > 0 {
                let angle = turn(self.points[i - 1].smoothed, self.points[i].smoothed, self.points[i + 1].smoothed);
                self.points[i].turn_angle = angle;
                turned += angle;
                if turned > 20.0 {
                    break;
                }
            }
        }
        best
    }

    /// Watches the speed, and marks the points where it changes. True if the finger is pausing at the last one.
    fn sync_pace(&mut self, pos: Vec2) -> bool {
        let Some((pace_pos, pace_time)) = self.pace else {
            self.pace = Some((pos, self.now));
            return false;
        };
        let moved = pos.manhattan_distance(pace_pos);
        let elapsed = (self.now - pace_time) as f32;
        if elapsed <= 0.001 || elapsed.is_nan() {
            return false;
        }
        self.paces.push_back(Pace { duration: elapsed, speed: (moved / elapsed) as i32 });
        if self.paces.len() > 50 {
            self.paces.pop_front();
        }

        let (duration, way) = recent(self.paces.iter().rev(), 0.05);
        let speed = if duration >= seconds(0.001) { (way / max(duration, seconds(0.05))) as f32 } else { 0.0 };
        if let Some(p) = self.check_points.last_mut() {
            p.speed = min(p.speed, speed);
        }

        // The speed 0.05 to 0.14 s ago
        let mut skipped = 0.0f32;
        let before = self.paces.iter().rev().skip_while(|p| {
            let skip = skipped <= 0.05;
            skipped += p.duration;
            skip
        });
        let (duration, way) = recent(before, 0.09);
        let (mut earlier, mut seen) = (0.0, 0.0);
        if duration >= seconds(0.001) {
            earlier = (way / max(duration, seconds(0.09))) as f32;
            seen = if duration >= seconds(0.09) { duration as f32 } else { 0.09 };
        }
        self.speed.target = speed;
        self.speed.chase(if self.speed.value < speed { 0.4 } else { 0.7 }, elapsed / 0.02);
        self.cooldown.chase(0.3, elapsed / 0.02);

        let mut pausing = false;
        if earlier < 900.0 && speed > earlier + 400.0 && seen > 0.01 && speed > earlier * 1.8 {
            if !self.sped_up && self.cooldown.value < 0.15 {
                if let Some(i) = self.point_at(self.now + -seconds(0.085)) {
                    self.points[i].flags |= flag::PACE_CHANGE | flag::SPEED_UP;
                    pausing = i + 1 == self.points.len();
                }
                self.sped_up = true;
            }
        } else if speed < earlier {
            self.sped_up = false;
        }
        if earlier < speed {
            self.cooldown.reset(0.0);
        }
        if earlier > 1000.0 && speed < earlier * 0.52 {
            if self.slowed_down.is_none() {
                self.slowed_down = Some(self.now);
                self.slow_downs += 1;
            }
            if let Some(i) = self.point_at(self.now + -seconds(0.025)) {
                let p = &mut self.points[i];
                p.flags |= flag::PACE_CHANGE | flag::SLOW_DOWN;
                p.slow_down = self.slow_downs;
                p.slow_down_ratio = min(p.slow_down_ratio, speed / earlier);
                self.cool_down();
            }
        } else if self.slowed_down.is_some_and(|since| self.now - since > 0.04) {
            self.slowed_down = None;
        }
        if speed < 140.0 && speed < self.speed.value * 0.25 {
            pausing = true;
            self.cool_down();
        }
        self.pace = Some((pos, self.now));
        pausing
    }

    fn cool_down(&mut self) {
        self.cooldown.value = 1.0;
        self.cooldown.middle = 1.0;
    }

    /// How far around the last point keys count, from how closely the finger was followed
    fn sync_reach(&mut self) {
        let only = self.points.len() == 1;
        let lag = self.lag.target;
        let Some(p) = self.points.last_mut() else { return };
        if only {
            p.reach = 67.0;
        } else if !p.has(flag::TURNED_BACK) {
            p.reach = max(min(p.reach, signed_pow(lag * 0.03125, 0.6) * 32.0), 44.0);
        }
    }

    fn push_point(&mut self, keyboard: &Geometry, check: bool) {
        let (now, pos, slow) = (self.now, self.pos, self.slow.value);
        let points = if check { &mut self.check_points } else { &mut self.points };
        let first = points.is_empty();
        let mut before = pos;
        if let Some(last) = points.last_mut() {
            last.trail_end = slow;
            last.leave_time = now;
            last.flags &= !flag::LAST;
            before = last.smoothed;
        }
        let trail = if first { pos } else { slow };
        points.push(Draft {
            point: Point {
                speed: self.speed.target,
                came_from: before,
                rest: pos,
                smoothed: pos,
                focus_time: now,
                time: now,
                settle_time: now,
                last_settle_time: now,
                flags: flag::LAST | if check { flag::CHECK } else { 0 },
                key: self.key,
                ..Point::default()
            },
            farthest: pos,
            trail_start: trail,
            trail_end: trail,
            slow_down_ratio: 1.0,
            reach: 9999.0, // it only gets smaller
            ..Draft::default()
        });
        if !check {
            self.sync_reach();
        }

        let points = if check { &mut self.check_points } else { &mut self.points };
        let n = points.len();
        if n < 2 {
            return;
        }
        if n > 2 {
            points[n - 2].turn_angle = turn(points[n - 3].smoothed, points[n - 2].smoothed, pos);
        }
        let last = &mut points[n - 2];
        last.sync_importance();
        last.follow(check);
        if check {
            last.find_keys(keyboard);
        }
    }

    fn record(&mut self, keyboard: &Geometry, pos: Vec2, time: f64) {
        self.now = time;
        if !self.down {
            self.down_pos = pos;
        }
        self.down = true;
        let pausing = self.sync_pace(pos);
        let new_key = self.track_key(keyboard, pos);
        self.end_time = time;
        self.pos = pos;

        // The check point on a key drifts to where the finger comes closest to its center.
        if let Some(p) = self.check_points.last_mut()
            && let Some(center) = p.key.map(|k| keyboard.keys[k].center)
            && pos.distance(center) < p.smoothed.distance(center)
        {
            p.smoothed = pos;
            p.settle_time = time;
            p.last_settle_time = time;
            p.time = time;
        }
        if new_key {
            self.push_point(keyboard, true);
        }

        if self.points.is_empty() {
            self.push_point(keyboard, false);
            self.slow.reset(pos);
            self.fast.reset(pos);
            let there = Vec3 { x: pos.x, y: pos.y, z: 0.0 };
            self.resting = Chaser { value: Vec3 { z: keyboard.key_width * -5.0, ..there }, middle: there, target: there };
            self.points[0].flags |= flag::FIRST | flag::LAST;
            return;
        }
        let scale = keyboard.screen_scale;
        let count = self.points.len();
        if count == 1 {
            if scale * 14.0 <= self.points[0].rest.distance(pos) {
                self.push_point(keyboard, false);
            }
            return;
        }
        // Does the finger still go the way from the last but one point to the last?
        let origin = self.points[count - 2].smoothed;
        let slow = self.slow.value;
        let p = &mut self.points[count - 1];
        let (way, first_way) = (pos - origin, p.rest - origin);
        let (length, first_length) = (way.length(), first_way.length());
        let aside = way.across(first_way.normalized()).abs();
        let tolerance = insensitivity(p.duration);
        if length < first_length + -3.0 {
            p.flags |= flag::TURNED_BACK;
        }
        if pausing {
            p.flags |= flag::PACE_CHANGE | flag::PAUSE | if first_length > 5.6 { flag::SLOWING } else { 0 };
        }
        if self.lag_shrinks && pos.distance(slow) < scale * 22.4 {
            p.flags |= flag::SLOWING;
        }
        if aside < scale * tolerance * 9.8 && (p.farthest - origin).length() < length {
            p.farthest = pos;
        }

        if aside < scale * tolerance * 4.200_000_3 && (p.smoothed - origin).length() < length && !p.has(flag::SLOWING) {
            p.smoothed = pos;
            p.focus_time = time;
            self.sync_reach();
            return;
        }
        if !p.has(flag::TURNED_BACK) && p.smoothed.distance(pos) < scale * tolerance * 14.0 {
            return;
        }
        // The corner is where the finger was farthest.
        let beyond = p.farthest - p.smoothed;
        if beyond.length() > scale * 0.1 && beyond.normalized().dot((pos - p.smoothed).normalized()) < 0.0 {
            p.smoothed = p.farthest;
        }
        self.push_point(keyboard, false);
    }

    /// Drops marks that say the same as another one close by.
    fn finish_paces(&mut self, unit: f32) {
        let mut slowest: BTreeMap<u32, usize> = BTreeMap::new();
        for i in 0..self.points.len() {
            let p = &self.points[i];
            if !p.has(flag::SLOW_DOWN) {
                continue;
            }
            let best = slowest.entry(p.slow_down).or_insert(i);
            if self.points[*best].slow_down_ratio < p.slow_down_ratio {
                self.points[i].flags &= !flag::SLOW_DOWN;
            } else if *best != i {
                self.points[std::mem::replace(best, i)].flags &= !flag::SLOW_DOWN;
            }
        }
        let near = unit * 0.6;
        let (mut way, mut slow_way, mut slow_time) = (0.0, -999.0, -999.0f32);
        let mut slow_direction = Vec2::default();
        for i in 0..self.points.len() {
            let (before, rest) = self.points.split_at_mut(i);
            let (last, p) = (before.last(), &mut rest[0]);
            let mut direction = Vec2::default();
            let (mut since, mut step) = (0.0, 9999.0);
            if let Some(last) = last {
                step = last.smoothed.distance(p.smoothed);
                way += p.smoothed.distance(last.smoothed);
                direction = (p.smoothed - last.smoothed).normalized();
                since = ((p.leave_time - self.start_time) - f64::from(slow_time)) as f32;
            }
            if p.has(flag::SLOW_DOWN) {
                slow_direction = direction;
                slow_time = (p.leave_time - self.start_time) as f32;
                slow_way = way;
            }
            let slow_step = way - slow_way;
            if let Some(last) = last.filter(|_| p.has(flag::PAUSE) && step < unit * 0.7) {
                let rested_before = !last.has(flag::FIRST | flag::LAST) && last.dwell > 0.11 && p.dwell < last.dwell * 0.2;
                if since < 0.05 || (step < near && rested_before) {
                    p.flags &= !flag::PAUSE;
                }
            }
            if slow_step < unit * 1.6 && p.has(flag::SPEED_UP) {
                let mut same = 2.0;
                if since >= 0.05 && near <= slow_step {
                    same = tuning::SPEED_UP_DIRECTION.at(direction.dot(slow_direction))
                        + tuning::SPEED_UP_WAY.at(slow_step / unit)
                        + tuning::SPEED_UP_TIME.at(since);
                }
                if same > 1.9 {
                    p.flags &= !flag::SPEED_UP;
                }
            }
        }
        for p in &mut self.points {
            p.flags &= !flag::PACE_CHANGE;
            if p.has(flag::PAUSE | flag::SPEED_UP | flag::SLOW_DOWN) {
                p.flags |= flag::PACE_CHANGE;
            }
        }
    }

    /// Points move while the finger is near them. Their times are looked up in the recording once they are final.
    fn refine_times(&mut self) {
        let mut i = 0;
        let mut before: Option<Vec2> = None;
        for p in self.points.iter_mut().filter(|p| p.important) {
            let radius = before.map_or(28.0, |b| min(p.smoothed.distance(b) * 0.5, 28.0));
            let mut found = false;
            let mut last = 0.0;
            while let Some(s) = self.samples.get(i) {
                if !s.frame {
                    let d = s.pos.distance(p.smoothed);
                    if found {
                        p.last_sample = Some(i);
                        if last < d || d < 5.0 {
                            break;
                        }
                    } else if d < radius {
                        p.first_sample.get_or_insert(i);
                        if before.is_none_or(|b| d <= b.distance(s.pos)) {
                            p.time = s.time;
                            p.last_sample = Some(i);
                            found = true;
                        }
                    }
                    last = d;
                }
                i += 1;
            }
            before = Some(p.smoothed);
        }
        for p in self.points.iter_mut().filter(|p| p.important) {
            let mut least = 99999.0;
            let to = p.last_sample.map_or(14, |i| i + 15);
            for (k, s) in self.samples.iter().enumerate().take(to + 1).skip(p.first_sample.unwrap_or(0)) {
                let d = s.pos.distance(p.smoothed);
                if p.last_sample.is_some_and(|last| k <= last) && d < least {
                    p.settle_time = s.time;
                    p.last_settle_time = s.time;
                    least = d;
                }
                if d < least + 2.5 {
                    p.last_settle_time = s.time;
                }
            }
            p.time = max(p.time, p.settle_time + -0.04);
        }
    }

    fn sync_states(&mut self, keyboard: &Geometry) {
        let mut arc = 0.0;
        for i in 0..self.points.len() {
            let (before, rest) = self.points.split_at_mut(i);
            let (last, p) = (before.last_mut(), &mut rest[0]);
            let step = last.as_ref().map_or(0.0, |last| keyboard.unit_distance(p.smoothed, last.smoothed));
            if let Some(last) = last {
                arc += step;
                p.arc_index = arc;
                p.direction = (p.smoothed - last.smoothed).normalized();
                if last.has(flag::FIRST) {
                    last.direction = p.direction;
                }
            }
            let (first, last) = (p.has(flag::FIRST), p.has(flag::LAST));
            if !first && !last {
                if f64::from(p.duration) < 0.025 {
                    p.mark_skippable();
                }
            } else if first && !last {
                if !(f64::from(p.duration) >= 0.025 && p.last_settle_time - p.settle_time >= 0.025) {
                    p.flags |= flag::DETACHABLE;
                }
            } else if last && !first && p.leave_time - p.settle_time < seconds(0.025) && step < 0.8 {
                p.flags |= flag::DETACHABLE;
            }
        }
    }

    /// How likely neighbouring points are the same letter
    fn sync_skipping(&mut self, keyboard: &Geometry) {
        let scale = keyboard.screen_scale;
        let lasted = self.end_time - self.start_time;
        for i in 1..self.points.len() {
            let (before, rest) = self.points.split_at_mut(i);
            let (last, p) = (&mut before[i - 1], &mut rest[0]);
            let units = keyboard.unit_distance(last.smoothed, p.smoothed);
            if i == 1 {
                last.first_stop_weight = tuning::FIRST_WAY.at(units / scale) * tuning::FIRST_TIME.at((p.time - last.time) as f32);
            }
            let way = p.smoothed.distance(last.smoothed);
            let cosine = (last.slide_pos - last.smoothed).normalized().dot((p.slide_pos - p.smoothed).normalized());
            let whole = last.has(flag::FIRST) && p.has(flag::LAST);
            let mut gap = (p.settle_time - last.last_settle_time).abs();
            let mut hurry = 1.0;
            if whole {
                gap = min(gap, lasted + -0.04);
                hurry = tuning::SHORT_STROKE.at(lasted as f32);
            }
            let exponent = if last.has(flag::FIRST) { 1.0 } else { tuning::SAME_LETTER_TURN.at(cosine) };
            let at_once = tuning::SAME_LETTER_TIME.at((gap + gap) as f32);
            let skippable = if last.has(flag::SKIPPABLE) { 0.5 } else { 1.0 };
            let close = tuning::SAME_LETTER_WAY.at(way / keyboard.unit * hurry * skippable / scale);
            let mut weight = (1.0 - at_once * close).powf(exponent);
            if p.has(flag::PAUSE) {
                weight = weight * 0.5 + 0.5;
            }
            last.letter_weight = weight;
            p.index_weight = weight;

            let d = p.smoothed - last.smoothed;
            let d = vec2(
                (1.0 / f64::from(keyboard.key_width) * f64::from(d.x)) as f32,
                (1.0 / f64::from(keyboard.row_height) * f64::from(d.y)) as f32,
            );
            let apart = tuning::PAIR_WAY.at(hurry * d.length() / scale);
            let mut exponent = tuning::PAIR_TIME.at(gap as f32);
            if whole {
                exponent *= tuning::PAIR_STROKE.at(lasted as f32);
            }
            let pair = apart.powf(exponent);
            last.next_pair_mult = pair;
            p.prev_pair_mult = pair;
        }
    }

    fn release(mut self, keyboard: &Geometry, time: f64) -> Stroke {
        self.now = time;
        self.end_time = time;
        self.finish_paces(keyboard.unit);
        for (check, points) in [(false, &mut self.points), (true, &mut self.check_points)] {
            let Some(p) = points.last_mut() else { continue };
            p.smoothed = self.pos;
            p.farthest = self.pos;
            p.trail_end = self.slow.value;
            p.leave_time = time;
            p.sync_importance();
            p.follow(check);
            if check {
                p.find_keys(keyboard);
            }
            for p in points {
                p.sync_importance();
            }
        }
        self.refine_times();
        self.points.retain(|p| p.important);
        if let Some(p) = self.points.last_mut() {
            p.flags |= flag::LAST;
        }
        self.sync_states(keyboard);
        self.sync_skipping(keyboard);

        for i in 1..self.points.len() {
            let (before, rest) = self.points.split_at_mut(i);
            let (last, p) = (&mut before[i - 1], &mut rest[0]);
            let elapsed = (p.time - last.last_settle_time) as f32;
            p.roughness = if elapsed > 0.03 {
                last.smoothed.distance(p.smoothed) / elapsed / 1000.0
            } else if last.has(flag::FIRST) {
                0.0
            } else {
                last.roughness
            };
            if last.has(flag::FIRST) {
                last.roughness = p.roughness;
            }
        }
        for p in &mut self.points {
            p.find_keys(keyboard);
            let best = p.keys.iter().fold(0.0, |best, k| max(best, k.score));
            if best > 0.001 {
                for k in &mut p.keys {
                    k.score *= KeyHit::MAX_SCORE / best;
                }
            }
        }
        let mut arc = 0.0;
        let mut last: Option<Vec2> = None;
        for p in &mut self.check_points {
            p.time = p.focus_time;
            if let Some(last) = last {
                arc += keyboard.unit_distance(p.smoothed, last);
                p.arc_index = arc;
            }
            last = Some(p.smoothed);
        }

        Stroke {
            points: self.points.into_iter().map(|p| p.point).collect(),
            check_points: self.check_points.into_iter().map(|p| p.point).collect(),
            start_time: self.start_time,
            end_time: self.end_time,
            down_pos: self.down_pos,
            up_pos: self.pos,
        }
    }
}

impl Draft {
    /// Extends the point the way the finger went.
    fn follow(&mut self, check: bool) {
        let lag = self.smoothed - (self.trail_start + self.trail_end) * 0.5;
        if check {
            self.slide_pos = self.smoothed;
            return;
        }
        self.slide_pos = self.smoothed + lag * 0.25;
        if lag.length() > 1.0 {
            self.heading = lag.normalized();
        }
    }

    fn find_keys(&mut self, keyboard: &Geometry) {
        self.keys.clear();
        if self.has(flag::CHECK) {
            if let Some(k) = self.key {
                self.score_key(keyboard, &keyboard.keys[k]);
            }
        } else if self.important {
            for k in &keyboard.keys {
                self.score_key(keyboard, k);
            }
        }
        sort(&mut self.keys, |a, b| a.score < b.score);
    }

    /// The distance of a key's center, with small vertical errors forgiven
    fn key_distance(&self, keyboard: &Geometry, center: Vec2, from: Vec2, forgive: bool, forward: f32) -> f32 {
        let mut d = center - from;
        if forgive {
            if (forward + -1.0).abs() > 0.01 {
                d += self.heading * -((1.0 - forward) * self.heading.dot(d));
            }
            d.x /= keyboard.x_forgiveness;
        }
        let slack = keyboard.row_height * 0.3;
        if d.y > 0.0 {
            d.y -= min(d.y, slack);
        } else {
            d.y += min(-d.y, slack);
        }
        d.length()
    }

    fn score_key(&mut self, keyboard: &Geometry, key: &Key) {
        if matches!(key.letter, 0 | b' ') {
            return;
        }
        // Fast fingers cut corners and overshoot, so places before and after the point count as well.
        let way = self.smoothed - self.came_from;
        let important = self.important;
        let forward = if important { tuning::FORWARD_ERROR.at(self.roughness) } else { 1.0 };
        let from = |place: Vec2| self.key_distance(keyboard, key.center, place, important, forward);
        let at = from(self.smoothed);
        let before = from(self.came_from + way * 0.8);
        let after = from(self.came_from + way * 1.15);
        let mut d = at;
        if before < at {
            d = at * 0.3 + before * 0.7;
        }
        if after < at {
            d = at * 0.3 + after * 0.7;
        }
        let mut tap = 1.0;
        if important {
            let rest = from(self.rest);
            if rest < d {
                d = d * 0.5 + rest * 0.5;
            }
            if self.has(flag::FIRST) && self.has(flag::LAST) {
                tap = 0.77;
            }
        }
        d = tap * min(d, from(self.slide_pos));
        if d >= 160.0 || d.is_nan() {
            return;
        }

        let mut score;
        if self.has(flag::CHECK) {
            let v = key.center - self.smoothed;
            let near = 1.0 - vec2(v.x / keyboard.key_width, v.y / keyboard.row_height).length();
            score = if near >= 0.0 { max(min(near, 1.0) * 4.5, 1.5) } else { 1.5 };
        } else {
            score = clamp01((self.reach - d) / self.reach);
            if self.dwell > 0.06 {
                score = score.powf(tuning::DWELL_SHARPENS.at(self.dwell + -0.06));
            }
            score *= self.importance;
            if score <= 0.1 || score.is_nan() {
                return;
            }
        }
        self.keys.push(KeyHit { key: key.center, letter: key.letter, accent: key.accent, score });
    }
}
