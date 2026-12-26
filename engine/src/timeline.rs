//! The strokes of a word merged into one timeline: which points come when, and how many letters into the word each one probably is.
//!
//! All points are in one list. They refer to each other by their place in it.

use std::ops::{Deref, DerefMut, Range};

use crate::coverage::{KeyCoverage, key_coverage};
use crate::keys::{Geometry, key_area};
use crate::math::{Vec2, clamp, max, min, signed_pow};
use crate::sort::sort;
use crate::stroke::{KeyHit, Point, Stroke, flag};
use crate::tuning;

pub type Id = usize;

#[derive(Clone, Copy, Debug, Default)]
pub struct Links {
    pub prev: Option<Id>,
    pub next: Option<Id>,
}

/// A key of another point that may be the next letter
#[derive(Clone, Copy, Debug)]
pub struct NextTarget {
    pub score: f32,
    pub point: Id,
    /// Among the keys of that point
    pub key: usize,
}

#[derive(Clone, Copy, Debug)]
pub struct SlideTarget {
    pub from: Id,
    pub weight: f32,
}

/// A point and its place in the word
#[derive(Clone, Debug, Default)]
pub struct Spot {
    pub point: Point,
    pub stroke: usize,
    /// 1 or 2
    pub finger: u8,
    /// The stop that a check point belongs to
    pub stop: Option<Id>,
    pub in_stroke: Links,
    pub in_all: Links,
    pub among_finger_stops: Links,
    pub slide_targets: Vec<SlideTarget>,
    pub next_same_finger: Vec<NextTarget>,
    pub next_other_finger: Vec<NextTarget>,
    pub first_next_same: f64,
    pub first_next_other: f64,
    /// The other finger was down as well.
    pub overlapped: bool,
    /// How much this looks like a letter typed twice
    pub double_letter: f32,
    pub stop_index: usize,
    /// The stop that is used by typing a letter here
    pub visited_stop: usize,
    /// Among all points
    pub index: usize,
    pub finger_stop_index: usize,
    /// How many stops the search may skip
    pub finger_look_ahead: usize,
    pub look_ahead: usize,
    /// "Soft" indexes: the letter of the word this point is at, estimated. Over both fingers
    pub soft_index: f32,
    /// The same when a resting finger leaves: it may type its letter whenever that is due, also again, while the other one goes on.
    pub last_soft_index: f32,
    /// Of the other finger at this time
    pub other_soft_index: f32,
    /// Of this finger
    pub finger_soft_index: f32,
    /// How well the stop covers a check point
    pub stop_coverage: f32,
    /// The number of its first key among those of all points
    pub first_key: usize,
}

impl Deref for Spot {
    type Target = Point;
    fn deref(&self) -> &Point {
        &self.point
    }
}

impl DerefMut for Spot {
    fn deref_mut(&mut self) -> &mut Point {
        &mut self.point
    }
}

impl Spot {
    /// The soft index of `other` minus this one's, on a common finger's scale if there is one.
    pub fn soft_distance(&self, other: &Spot) -> f32 {
        if other.finger == self.finger {
            return other.finger_soft_index - self.finger_soft_index;
        }
        let mine = other.other_soft_index - self.finger_soft_index;
        let theirs = other.finger_soft_index - self.other_soft_index;
        let theirs_first = if self.time < other.time { mine < theirs } else { theirs < mine };
        if theirs_first { theirs } else { mine }
    }

    /// How well the point covers a letter's key: 0 to 1.
    pub fn letter_coverage(&self, letter: u8) -> f32 {
        let area = key_area(letter);
        self.keys.iter().rev().find(|k| key_area(k.letter) == area).map_or(0.0, |k| k.score / KeyHit::MAX_SCORE)
    }

    /// When the finger left, if it rested here before: it may have waited for the other one.
    pub fn rested_until(&self) -> Option<f64> {
        (self.focus_duration >= 0.05).then_some(self.leave_time)
    }

    /// The place in the word where the point is closest to `index`
    pub fn soft_index_near(&self, index: f32) -> f32 {
        clamp(index, self.soft_index, max(self.soft_index, self.last_soft_index))
    }

    pub fn record_keys(&self, coverage: &mut KeyCoverage, weight: f32) {
        let exponent = if self.has(flag::CHECK) { 0.3 } else { 0.9 };
        for k in &self.keys {
            if let Some(area) = key_area(k.letter) {
                coverage.record(area, weight * signed_pow(k.score / KeyHit::MAX_SCORE, exponent));
            }
        }
    }
}

/// A piecewise linear map that is filled at run time
#[derive(Clone, Debug, Default)]
pub struct TimeMap(Vec<(f32, f32)>);

impl TimeMap {
    pub fn set(&mut self, x: f32, y: f32) {
        let at = self.0.partition_point(|p| p.0 < x);
        match self.0.get_mut(at) {
            Some(p) if p.0 == x => p.1 = y,
            _ => self.0.insert(at, (x, y)),
        }
    }

    fn after(&self, x: f32) -> usize {
        self.0.partition_point(|p| p.0 <= x)
    }

    fn between(a: (f32, f32), b: (f32, f32), x: f32) -> f32 {
        let t = (x - a.0) / (b.0 - a.0);
        (1.0 - t) * a.1 + t * b.1
    }

    /// Constant outside the points
    pub fn at(&self, x: f32) -> f32 {
        let after = self.after(x);
        match (after.checked_sub(1).map(|i| self.0[i]), self.0.get(after)) {
            (Some(a), Some(&b)) => TimeMap::between(a, b, x),
            (Some(only), None) => only.1,
            (None, Some(only)) => only.1,
            (None, None) => 0.0,
        }
    }

    /// Continues the first and last piece.
    pub fn extrapolate(&self, x: f32) -> f32 {
        if self.0.len() < 2 {
            return self.0.first().map_or(0.0, |p| p.1);
        }
        let b = self.after(x).clamp(1, self.0.len() - 1);
        TimeMap::between(self.0[b - 1], self.0[b], x)
    }
}

#[derive(Clone, Debug, Default)]
pub struct TimelineOptions {
    /// Resting much longer on a key than on the others doubles its letter.
    pub dwell_double_letters: bool,
}

#[derive(Clone, Debug)]
pub struct TimelineStroke {
    pub points: Range<Id>,
    pub check_points: Range<Id>,
    /// 1 left, 2 right
    pub finger: u8,
    pub start_time: f64,
    pub end_time: f64,
    /// With the first stroke of the word
    pub starts_together: bool,
}

impl TimelineStroke {
    fn overlaps(&self, other: &TimelineStroke) -> bool {
        self.start_time < other.end_time && other.start_time < self.end_time
    }
}

#[derive(Clone, Debug, Default)]
pub struct Timeline {
    pub spots: Vec<Spot>,
    pub strokes: Vec<TimelineStroke>,
    /// By their time
    pub all: Vec<Id>,
    pub stops: Vec<Id>,
    pub finger_stops: [Vec<Id>; 2],
    pub start: f64,
    pub first_focus: f64,
    pub end: f64,
    pub only_taps: bool,
    pub backtravel_exponent: f32,
    pub backtouch_exponent: f32,
    pub last_soft_index: f32,
    pub chars_per_minute: f32,
    pub overlapped_count: usize,
    /// How much the frequency of words counts; less when every stop is clear
    pub word_score_weight: f32,
    pub time_at_index: TimeMap,
    pub index_at_time: TimeMap,
    /// Of the keys of all points
    pub key_count: usize,
}

/// Linear, `from` when the span is empty
fn interpolate(t: f64, t0: f64, from: f32, t1: f64, to: f32) -> f32 {
    let from = f64::from(from);
    if t1 - t0 > 0.0 { (from + (f64::from(to) - from) * ((t - t0) / (t1 - t0))) as f32 } else { from as f32 }
}

/// Of the seconds that were written as floats at first
const fn seconds(s: f32) -> f64 {
    s as f64
}

fn other(finger: u8) -> u8 {
    3 - finger
}

impl Timeline {
    /// Takes the strokes of one word.
    pub fn new(strokes: &[Stroke], keyboard: &Geometry, options: &TimelineOptions) -> Timeline {
        let mut t = Timeline::default();
        t.add_strokes(strokes, keyboard.width);
        t.order_points();
        t.sync_stops(keyboard);
        t.sync_times();
        if options.dwell_double_letters {
            t.sync_double_letters();
        }
        t.only_taps = strokes.iter().all(|s| s.is_simple_tap(keyboard))
            && t.strokes.iter().all(|s| s.points.is_empty() || t.spots[s.points.start].double_letter <= 0.1);
        t.backtravel_exponent = if t.only_taps { 2.4 } else { 1.0 };
        t.backtouch_exponent = if t.only_taps { 3.9 } else { 1.0 };
        t.sync_finger_index(0);
        t.sync_finger_index(1);
        t.sync_other_finger_index(1);
        t.sync_other_finger_index(2);
        t.sync_soft_index();
        t.sync_check_point_index();
        t.sync_rests();
        for &p in &t.stops {
            let p = &t.spots[p];
            let time = (p.focus_time - t.start) as f32;
            t.time_at_index.set(p.soft_index, time);
            t.index_at_time.set(time, p.soft_index);
        }
        t.sync_next_steps();
        t.sync_slide_targets(keyboard);
        t.chars_per_minute = (t.last_soft_index + 1.0) / (((t.end - t.start) as f32).abs() + 0.15) * 60.0 / 5.0;
        t.sync_overlaps();
        t.sync_word_score_weight();
        t
    }

    pub fn single_stroke(&self) -> bool {
        self.strokes.len() == 1
    }

    /// The stop of a point: itself or the one a check point belongs to
    pub fn stop_of(&self, p: Id) -> &Spot {
        &self.spots[self.spots[p].stop.unwrap_or(p)]
    }

    pub fn spots_of<'a>(&'a self, ids: &'a [Id]) -> impl DoubleEndedIterator<Item = &'a Spot> + ExactSizeIterator {
        ids.iter().map(|&p| &self.spots[p])
    }

    fn add_strokes(&mut self, strokes: &[Stroke], width: i32) {
        let fingers = fingers_of(strokes, width);
        for (i, (s, finger)) in strokes.iter().zip(fingers).enumerate() {
            let mut add = |points: &[Point]| {
                let from = self.spots.len();
                for (k, p) in points.iter().enumerate() {
                    let at = from + k;
                    self.spots.push(Spot {
                        point: p.clone(),
                        stroke: i,
                        finger,
                        in_stroke: Links { prev: (k > 0).then(|| at - 1), next: (k + 1 < points.len()).then_some(at + 1) },
                        stop_coverage: 1.0,
                        first_key: self.key_count,
                        ..Spot::default()
                    });
                    self.key_count += p.keys.len();
                }
                from..self.spots.len()
            };
            let (points, check_points) = (add(&s.points), add(&s.check_points));
            self.strokes.push(TimelineStroke {
                points,
                check_points,
                finger,
                start_time: s.start_time,
                end_time: s.end_time,
                starts_together: false,
            });
        }
    }

    fn order_points(&mut self) {
        let spots = &mut self.spots;
        self.all = (0..spots.len()).collect();
        sort(&mut self.all, |&a, &b| spots[a].time < spots[b].time);
        for (index, &p) in self.all.iter().enumerate() {
            let s = &mut spots[p];
            let finger_stops = &mut self.finger_stops[usize::from(s.finger == 2)];
            s.index = index;
            s.stop_index = self.stops.len();
            s.visited_stop = s.stop_index;
            s.finger_stop_index = finger_stops.len();
            if s.important {
                self.stops.push(p);
                finger_stops.push(p);
            }
        }
        let mut link = |ids: &[Id], links: fn(&mut Spot) -> &mut Links| {
            for pair in ids.windows(2) {
                links(&mut spots[pair[0]]).next = Some(pair[1]);
                links(&mut spots[pair[1]]).prev = Some(pair[0]);
            }
        };
        link(&self.all, |s| &mut s.in_all);
        link(&self.finger_stops[0], |s| &mut s.among_finger_stops);
        link(&self.finger_stops[1], |s| &mut s.among_finger_stops);
    }

    /// Finds the stops that check points belong to.
    fn sync_stops(&mut self, keyboard: &Geometry) {
        for s in &self.strokes {
            for c in s.check_points.clone() {
                let Some(stop) = closest_stop(&self.spots[s.points.clone()], &self.spots[c]).map(|i| s.points.start + i) else { continue };
                let at = keyboard.clamp(self.spots[stop].smoothed);
                let stop_index = self.spots[stop].stop_index;
                let c = &mut self.spots[c];
                c.stop = Some(stop);
                c.stop_coverage = key_coverage(at, at, keyboard.clamp(c.smoothed), keyboard.unit);
                c.visited_stop = stop_index;
            }
        }
    }

    fn sync_times(&mut self) {
        let earliest = |all: &mut dyn Iterator<Item = f64>| all.reduce(min).unwrap_or(0.0);
        self.start = earliest(&mut self.strokes.iter().map(|s| s.start_time));
        self.end = self.strokes.iter().map(|s| s.end_time).reduce(max).unwrap_or(0.0);
        self.first_focus =
            earliest(&mut self.strokes.iter().map(|s| self.spots[s.points.clone()].first().map_or(s.start_time, |p| p.time)));
        for s in &mut self.strokes {
            s.starts_together = s.start_time - self.start < 0.04;
        }
    }

    /// A stop is a double letter if the finger rested much longer than on average, with the other one up.
    fn sync_double_letters(&mut self) {
        let total = self.spots_of(&self.stops).fold(0.0, |sum, p| sum + p.dwell);
        let threshold = total / self.stops.len() as f32 * 1.6;
        for &p in &self.stops {
            let p = &mut self.spots[p];
            if threshold < p.dwell {
                let near = |s: &TimelineStroke| p.time < s.end_time + seconds(0.04) && s.start_time - seconds(0.04) < p.time;
                let alone = !self.strokes.iter().enumerate().any(|(i, s)| i != p.stroke && near(s));
                if alone {
                    p.double_letter = tuning::DOUBLE_LETTER_DWELL.at(p.dwell);
                }
            }
        }
    }

    fn sync_finger_index(&mut self, finger: usize) {
        let stops = &self.finger_stops[finger];
        let mut index = 0.0;
        for (i, &p) in stops.iter().enumerate() {
            let mut letters = 0.0;
            let mut look_ahead = 0;
            for (ahead, &q) in stops[i + 1..].iter().enumerate() {
                if letters >= 1.98 {
                    break;
                }
                letters += self.spots[q].index_weight;
                look_ahead = ahead + 1;
            }
            let p = &mut self.spots[p];
            p.finger_look_ahead = look_ahead;
            let half = p.double_letter * 0.5;
            index += half;
            p.finger_soft_index = index;
            index = half + index + if p.has(flag::SKIPPABLE) { p.letter_weight * 0.5 } else { p.letter_weight };
        }
    }

    /// Tells the points of the other finger where this one is.
    fn sync_other_finger_index(&mut self, finger: u8) {
        let mut last: Option<(f64, f32)> = None;
        let mut from = 0;
        for i in 0..self.all.len() {
            let p = &self.spots[self.all[i]];
            if !p.important || p.finger != finger {
                continue;
            }
            let (time, index) = (p.time, p.finger_soft_index);
            for &q in &self.all[from..i] {
                let q = &mut self.spots[q];
                if q.finger != finger {
                    q.other_soft_index = last.map_or(index, |(t, x)| interpolate(q.time, t, x, time, index));
                }
            }
            from = i;
            last = Some((time, index));
        }
        let Some((_, index)) = last else { return };
        for &q in &self.all[from..] {
            if self.spots[q].finger != finger {
                self.spots[q].other_soft_index = index;
            }
        }
    }

    /// The index over both fingers advances with either finger's own index.
    fn sync_soft_index(&mut self) {
        #[derive(Clone, Copy)]
        struct Entry {
            point: Option<Id>,
            time: f64,
            finger: usize,
            index: [f32; 2],
        }
        let entry = |&id: &Id| {
            let p = &self.spots[id];
            let index = if p.finger == 1 { [p.finger_soft_index, p.other_soft_index] } else { [p.other_soft_index, p.finger_soft_index] };
            Entry { point: Some(id), time: p.time, finger: usize::from(p.finger != 1), index }
        };
        let mut entries: Vec<Entry> = self.stops.iter().map(entry).collect();
        let mut last = [0.0f32; 2];
        if let (Some(&a), Some(&b)) = (self.finger_stops[0].first(), self.finger_stops[1].first()) {
            // Before its first point a finger ramps up to index 0; the later finger does more of that.
            let (t0, t1) = (self.spots[a].time, self.spots[b].time);
            let (d0, d1) = ((t0 - self.start) as f32, (t1 - self.start) as f32);
            let lead = tuning::FINGER_LEAD.at((d0 - d1).abs());
            let share = (d0 + lead) / ((d0 + d1) + (lead + lead));
            for i in 0..20 {
                let part = i as f32 / 20.0;
                let before = f64::from(part * 0.2);
                last = [share * -part, (1.0 - share) * -part];
                entries.push(Entry { point: None, time: t0 - before, finger: 0, index: [last[0], 0.0] });
                entries.push(Entry { point: None, time: t1 - before, finger: 1, index: [0.0, last[1]] });
            }
        }
        sort(&mut entries, |a, b| a.time < b.time);

        // The ramp entries of one finger get the other finger's index interpolated.
        let mut pending: [Option<usize>; 2] = [None; 2];
        let mut seen: [Option<usize>; 2] = [None; 2];
        for i in 0..entries.len() {
            let e = entries[i];
            let (f, o) = (e.finger, 1 - e.finger);
            if e.point.is_none() {
                pending[f] = Some(i);
            }
            if let Some(w) = pending[o].take() {
                let from = seen[f].map(|s| (entries[s].time, entries[s].index[f]));
                entries[w].index[f] = from.map_or(e.index[f], |(t, x)| interpolate(entries[w].time, t, x, e.time, e.index[f]));
            }
            seen[f] = Some(i);
        }
        for f in 0..2 {
            if let (Some(p), Some(s)) = (pending[f], seen[1 - f]) {
                entries[p].index[1 - f] = entries[s].index[1 - f];
            }
        }
        for f in 0..2 {
            let mut least = 999.0;
            for e in entries.iter_mut().rev() {
                if e.index[f] < 0.0 || least < 0.0 {
                    least = min(e.index[f], least);
                    e.index[f] = least;
                }
            }
        }

        let (mut index, mut lowest) = (0.0, 9999.0);
        for e in &entries {
            index += (e.index[0] - last[0]) + (e.index[1] - last[1]);
            if let Some(p) = e.point {
                self.spots[p].soft_index = index;
                lowest = min(lowest, index);
            }
            last = e.index;
        }
        self.last_soft_index = index;
        if lowest + 0.01 < index {
            for &p in &self.stops {
                let soft = &mut self.spots[p].soft_index;
                *soft = index + index / (index - lowest) * (*soft - index);
            }
        }

        for (i, &p) in self.stops.iter().enumerate() {
            let mut letters = 0.0;
            for (ahead, pair) in self.stops[i..].windows(2).enumerate() {
                letters += self.spots[pair[1]].soft_index - self.spots[pair[0]].soft_index;
                self.spots[p].look_ahead = ahead + 1;
                if letters >= 2.98 {
                    break;
                }
            }
        }
    }

    fn sync_check_point_index(&mut self) {
        let mut last: Option<(usize, f64, f32)> = None;
        for i in 0..self.all.len() {
            let id = self.all[i];
            let p = &self.spots[id];
            if p.has(flag::CHECK) {
                let s = self.stop_of(id);
                let after = p.time >= s.time;
                let neighbour = if after { s.among_finger_stops.next } else { s.among_finger_stops.prev }.map(|o| &self.spots[o]);
                self.spots[id].finger_soft_index = match neighbour {
                    None => s.finger_soft_index,
                    Some(o) if after => interpolate(p.time, s.time, s.finger_soft_index, o.time, o.finger_soft_index),
                    Some(o) => interpolate(p.time, o.time, o.finger_soft_index, s.time, s.finger_soft_index),
                };
            }
            let p = &self.spots[id];
            if !p.important {
                continue;
            }
            let (time, index) = (p.time, p.soft_index);
            if let Some((from, t, x)) = last {
                for &q in &self.all[from + 1..i] {
                    self.spots[q].soft_index = interpolate(self.spots[q].time, t, x, time, index);
                }
            }
            last = Some((i, time, index));
        }
        let Some((from, _, index)) = last else { return };
        for &q in &self.all[from + 1..] {
            self.spots[q].soft_index = index;
        }
    }

    fn sync_rests(&mut self) {
        for i in 0..self.spots.len() {
            let p = &self.spots[i];
            let mut last = p.soft_index;
            if let Some(until) = p.rested_until().filter(|_| p.important) {
                let during = |q: &&Spot| q.finger != p.finger && p.time < q.time && q.time < until;
                last = self.spots_of(&self.stops).filter(during).fold(last, |last, q| max(last, q.soft_index + 1.0));
            }
            self.spots[i].last_soft_index = last;
        }
    }

    fn sync_next_steps(&mut self) {
        for s in &self.strokes {
            for p in s.points.clone() {
                let mut next = NextSteps::default();
                for q in 0..self.spots.len() {
                    next.consider(&self.spots[p], &self.spots[q], q);
                }
                sort(&mut next.same, |a, b| b.score < a.score);
                let p = &mut self.spots[p];
                p.next_same_finger = next.same;
                p.next_other_finger = next.other;
                p.first_next_same = next.first_same;
                p.first_next_other = next.first_other;
            }
        }
    }

    fn sync_slide_targets(&mut self, keyboard: &Geometry) {
        for (i, s) in self.strokes.iter().enumerate() {
            for id in s.points.clone() {
                let p = &self.spots[id];
                let mut targets = Vec::new();
                for (j, t) in self.strokes.iter().enumerate().filter(|(_, t)| t.start_time < s.end_time) {
                    for from in t.points.clone().filter(|&q| q != id && self.spots[q].time < p.time) {
                        let q = &self.spots[from];
                        let age = (p.time - q.time) as f32;
                        if age > 1.0 {
                            continue;
                        }
                        let way = keyboard.hybrid_distance(p.smoothed, q.smoothed);
                        let weight = tuning::SLIDE_AGE.at(age) * tuning::SLIDE_LENGTH.at(way);
                        targets.push(SlideTarget { from, weight: if i == j { weight } else { weight * 0.5 } });
                    }
                }
                targets.sort_by(|a, b| b.weight.total_cmp(&a.weight).then(self.spots[a.from].index.cmp(&self.spots[b.from].index)));
                targets.truncate(3);
                self.spots[id].slide_targets = targets;
            }
        }
    }

    fn sync_overlaps(&mut self) {
        for s in &self.strokes {
            for c in s.check_points.clone() {
                let time = (self.spots[c].time - self.start) as f32;
                let during = |o: &TimelineStroke| {
                    (o.start_time - self.start) as f32 + -0.03 <= time && time < (o.end_time - self.start) as f32 + 0.03
                };
                let overlapped = self.strokes.iter().any(|o| o.finger != s.finger && during(o));
                self.spots[c].overlapped = overlapped;
                self.overlapped_count += usize::from(overlapped);
            }
        }
    }

    fn sync_word_score_weight(&mut self) {
        let points = || self.strokes.iter().map(|s| s.points.len());
        let point_count = points().sum::<usize>();
        let slide_point_count = points().filter(|&n| n > 1).sum::<usize>();
        let dwells = self.spots_of(&self.stops).filter(|p| p.dwell > 0.04).count();
        let stops = self.stops.len();

        let taps = if point_count > 0 { 1.0 - slide_point_count as f32 / point_count as f32 } else { 1.0 };
        let separate = (self.overlap_groups() - 1).checked_div(stops).map_or(0.0, |groups| groups as f32 * 0.5);
        let shortness = tuning::STOPS_TELL_ENOUGH.at(stops as f32);
        let certainty = (1.0 - shortness) + shortness * (separate + taps * 0.5);
        let dwells =
            if self.single_stroke() { clamp(dwells as f32 / 3.0, 0.0, 1.0).powf(0.4) } else { clamp(dwells as f32 / 5.0, 0.0, 1.0) };
        self.word_score_weight = 1.0 - (dwells + (1.0 - dwells) * certainty);
    }

    /// How many groups of strokes there are that overlap in time.
    fn overlap_groups(&self) -> usize {
        let strokes = &self.strokes;
        let mut group: Vec<Option<usize>> = vec![None; strokes.len()];
        let mut groups = 0;
        for i in 0..strokes.len() {
            if group[i].is_some() {
                continue;
            }
            let near = |j: &usize| *j != i && strokes[i].overlaps(&strokes[*j]);
            group[i] = (0..strokes.len()).filter(near).find_map(|j| group[j]);
            if group[i].is_none() {
                group[i] = Some(groups);
                for j in (0..strokes.len()).filter(near) {
                    group[j] = Some(groups);
                }
                groups += 1;
            }
        }
        groups
    }
}

/// A stroke belongs to the finger of its half of the keyboard, unless that one is still busy.
fn fingers_of(strokes: &[Stroke], width: i32) -> Vec<u8> {
    let mut fingers = vec![0; strokes.len()];
    let mut by_start: Vec<usize> = (0..strokes.len()).collect();
    by_start.sort_by(|&a, &b| strokes[a].start_time.total_cmp(&strokes[b].start_time));
    for i in by_start {
        let s = &strokes[i];
        if fingers[i] == 0 {
            let sum = s.points.iter().fold(Vec2::default(), |sum, p| p.smoothed + sum);
            let average = if s.points.is_empty() { s.up_pos } else { sum * (1.0 / s.points.len() as f32) };
            fingers[i] = if average.x < (width / 2) as f32 { 1 } else { 2 };
        }
        for (j, t) in strokes.iter().enumerate() {
            if fingers[j] == 0 && seconds(0.01) + t.end_time > s.start_time && t.start_time < seconds(0.01) + s.end_time {
                fingers[j] = other(fingers[i]);
            }
        }
    }
    fingers
}

/// The one among the points of its stroke that a check point belongs to
fn closest_stop(points: &[Spot], p: &Spot) -> Option<usize> {
    let mut last: Option<usize> = None;
    for (i, q) in points.iter().enumerate() {
        if p.focus_time < q.focus_time + seconds(0.01) {
            let Some(before) = last else { return Some(i) };
            let b = &points[before];
            let (d0, d1) = (p.smoothed.distance(b.smoothed), p.smoothed.distance(q.smoothed));
            let (t0, t1) = ((p.time - b.time).abs() as f32, (p.time - q.time).abs() as f32);
            return Some(if d0 / (d0 + d1) * 0.6 + t0 / (t0 + t1) * 0.4 < 0.5 { before } else { i });
        }
        last = Some(i);
    }
    last
}

#[derive(Default)]
struct NextSteps {
    same: Vec<NextTarget>,
    other: Vec<NextTarget>,
    first_same: f64,
    first_other: f64,
}

impl NextSteps {
    /// Whether the letter after p may be at q
    fn consider(&mut self, p: &Spot, q: &Spot, id: Id) {
        let same = p.finger == q.finger;
        let dt = (q.time - p.time) as f32;
        let late = f64::from(dt);
        let mut weight = 1.0;
        if same {
            if q.finger_stop_index < p.finger_stop_index
                || (late > 0.14 && p.finger_look_ahead + p.finger_stop_index < q.finger_stop_index)
                || dt < -0.07
            {
                return;
            }
            weight = if dt > 0.03 {
                1.0
            } else if dt > 0.0 {
                0.76
            } else if dt > -0.03 {
                0.4
            } else {
                0.1
            };
            weight *= tuning::NEXT_OF_SAME_FINGER.at(q.finger_soft_index - p.finger_soft_index);
        }
        if (late > 0.34 && q.stop_index > p.look_ahead + p.stop_index)
            || (p.stop_index > q.stop_index + 3 && p.time - 0.16 > q.leave_time)
            || p.time - 0.24 > q.leave_time
        {
            return;
        }
        if !same {
            weight = if dt > -0.05 {
                1.0
            } else if late > -0.15 {
                0.8
            } else if dt > -0.3 {
                0.6
            } else {
                0.1
            };
            weight *= tuning::NEXT_OF_OTHER_FINGER.at(q.soft_index - p.soft_index);
        }
        let (targets, first) = if same { (&mut self.same, &mut self.first_same) } else { (&mut self.other, &mut self.first_other) };
        if !q.keys.is_empty() && (targets.is_empty() || *first >= q.time) {
            *first = q.time;
        }
        targets.extend(q.keys.iter().enumerate().map(|(key, k)| NextTarget { score: weight * k.score, point: id, key }));
    }
}
