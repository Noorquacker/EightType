//! Piecewise linear curves.

use std::fmt;

#[derive(Clone, Copy)]
pub struct Curve(pub &'static [(f32, f32)]);

impl Curve {
    /// Constant before the first and after the last point. The points are sorted by x.
    pub fn at(&self, x: f32) -> f32 {
        let points = self.0;
        for i in (0..points.len()).rev() {
            let a = points[i];
            if a.0 >= x || x.is_nan() {
                continue;
            }
            let Some(&b) = points.get(i + 1) else { return a.1 };
            let t = (x - a.0) / (b.0 - a.0);
            return (1.0 - t) * a.1 + t * b.1;
        }
        points[0].1
    }
}

impl fmt::Debug for Curve {
    fn fmt(&self, f: &mut fmt::Formatter) -> fmt::Result {
        write!(f, "Curve({} points)", self.0.len())
    }
}
