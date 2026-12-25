//! Small helpers. The order of operations matters all over the engine: results have to be the same to the last bit, so that
//! changes can be compared.

use std::ops::{Add, AddAssign, Mul, Neg, Sub};

#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Vec2 {
    pub x: f32,
    pub y: f32,
}

pub const fn vec2(x: f32, y: f32) -> Vec2 {
    Vec2 { x, y }
}

impl Add for Vec2 {
    type Output = Vec2;
    fn add(self, b: Vec2) -> Vec2 {
        vec2(self.x + b.x, self.y + b.y)
    }
}

impl AddAssign for Vec2 {
    fn add_assign(&mut self, b: Vec2) {
        *self = b + *self;
    }
}

impl Sub for Vec2 {
    type Output = Vec2;
    fn sub(self, b: Vec2) -> Vec2 {
        vec2(self.x - b.x, self.y - b.y)
    }
}

impl Mul<f32> for Vec2 {
    type Output = Vec2;
    fn mul(self, k: f32) -> Vec2 {
        vec2(self.x * k, self.y * k)
    }
}

impl Neg for Vec2 {
    type Output = Vec2;
    fn neg(self) -> Vec2 {
        vec2(-self.x, -self.y)
    }
}

impl Vec2 {
    pub fn length(self) -> f32 {
        (self.x * self.x + self.y * self.y).sqrt()
    }

    /// The zero vector if it is (nearly) one.
    pub fn normalized(self) -> Vec2 {
        let length = self.length();
        if length >= 0.0001 { vec2(self.x / length, self.y / length) } else { Vec2::default() }
    }

    pub fn dot(self, b: Vec2) -> f32 {
        self.x * b.x + self.y * b.y
    }

    /// The part of this vector that is across a direction.
    pub fn across(self, direction: Vec2) -> f32 {
        direction.x * self.y + self.x * -direction.y
    }

    pub fn distance(self, b: Vec2) -> f32 {
        (b - self).length()
    }

    pub fn manhattan_distance(self, b: Vec2) -> f32 {
        let d = b - self;
        d.x.abs() + d.y.abs()
    }

    pub fn degrees(self) -> f32 {
        degrees(angle(self.x, self.y))
    }

    pub fn lerp(self, b: Vec2, t: f32) -> Vec2 {
        vec2((1.0 - t) * self.x + b.x * t, (1.0 - t) * self.y + b.y * t)
    }
}

pub fn degrees(radians: f32) -> f32 {
    (f64::from(radians * 180.0) / std::f64::consts::PI) as f32
}

/// In (-pi, pi]; 0 for the zero vector.
fn angle(x: f32, y: f32) -> f32 {
    use std::f64::consts::PI;
    if x == 0.0 {
        return if y > 0.0 {
            (PI / 2.0) as f32
        } else if y < 0.0 {
            (-PI / 2.0) as f32
        } else {
            0.0
        };
    }
    if x > 0.0 {
        return (y / x).atan();
    }
    if y >= 0.0 { (PI - f64::from((y / -x).atan())) as f32 } else { (f64::from((y / x).atan()) - PI) as f32 }
}

/// The angle that turns b onto a.
pub fn angle_between(a: Vec2, b: Vec2) -> f32 {
    angle(b.x * a.x + a.y * b.y, b.x * a.y - a.x * b.y)
}

/// The first one if they are equal or cannot be compared.
pub fn max<T: PartialOrd>(a: T, b: T) -> T {
    if a < b { b } else { a }
}

pub fn min<T: PartialOrd>(a: T, b: T) -> T {
    if b < a { b } else { a }
}

pub fn clamp(v: f32, low: f32, high: f32) -> f32 {
    if v < low {
        low
    } else if high < v {
        high
    } else {
        v
    }
}

/// 0 also for what is no number.
pub fn clamp01(v: f32) -> f32 {
    if v >= 0.0 { if v > 1.0 { 1.0 } else { v } } else { 0.0 }
}

/// A power that keeps the sign.
pub fn signed_pow(v: f32, exponent: f32) -> f32 {
    if v < 0.0 { -(-v).powf(exponent) } else { v.powf(exponent) }
}

/// A value that follows a target smoothly, through a second one, so that it starts slowly as well.
#[derive(Clone, Copy, Debug, Default)]
pub struct Chaser<T> {
    pub value: T,
    pub middle: T,
    pub target: T,
}

impl<T: Copy + Add<Output = T> + Sub<Output = T> + Mul<f32, Output = T>> Chaser<T> {
    pub fn reset(&mut self, value: T) {
        *self = Chaser { value, middle: value, target: value };
    }

    /// `still`: the part of the distance that remains.
    pub fn step(&mut self, still: f32) {
        self.value = self.value + (self.middle - self.value) * (1.0 - still);
        self.middle = self.middle + (self.target - self.middle) * (1.0 - still);
    }

    /// Per step (a frame, mostly) it covers `fraction` of the distance.
    pub fn chase(&mut self, fraction: f32, steps: f32) {
        self.step((1.0 - fraction).powf(steps));
    }
}

impl Chaser<f32> {
    pub fn chase_slowly(&mut self, fraction: f32, steps: f32, most_per_step: f32) {
        let moving = 1.0 - (1.0 - fraction).powf(steps);
        let most = steps * most_per_step;
        let middle = self.middle;
        self.value += clamp(moving * (middle - self.value), -most, most);
        self.middle = clamp(moving * (self.target - middle), -most, most) + middle;
    }
}
