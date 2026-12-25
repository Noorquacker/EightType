//! The letters that were tapped, taken literally: a word nobody taught the keyboard can only be typed this way.

use crate::keys::{Geometry, WILDCARD};
use crate::math::max;
use crate::stroke::Stroke;
use crate::tuning;

#[derive(Clone, Debug, Default, PartialEq)]
pub struct TypedText {
    pub text: String,
    /// Keys the fingers moved while touching
    slid: f32,
}

/// Beats every word, if the last strokes make no sense otherwise.
pub const SURELY_TYPED: f32 = 999.0;

impl TypedText {
    /// None if a stroke slides over several keys.
    pub fn of(strokes: &[Stroke], keyboard: &Geometry) -> Option<TypedText> {
        let mut typed = TypedText::default();
        for s in strokes {
            let last = s.points.last();
            typed.slid += last.map_or(0.0, |p| p.arc_index);
            let key = &keyboard.keys[keyboard.find_key(s.up_pos)?];
            let two_letters = s.points.len() > 2 || (s.points.len() == 2 && s.points[0].next_pair_mult > 0.85);
            if key.letter == 0 || (two_letters && !s.is_simple_tap(keyboard)) {
                return None;
            }
            let accent = last.and_then(|p| p.keys.last()).and_then(|k| char::from_u32(k.accent)).filter(|&c| c != '\0');
            typed.text.push(accent.unwrap_or(if key.letter == WILDCARD { '\'' } else { key.letter as char }));
        }
        (!typed.text.is_empty()).then_some(typed)
    }

    /// The score it competes with against the words of a search. Up to 5, or `best`, the score of the best word, minus a bit: it is
    /// always among the first two. A known word that is rated low should not win by being tapped.
    pub fn score(&self, rated_low: bool, best: f32) -> f32 {
        if rated_low {
            return max(best + -0.01, 0.01);
        }
        let length = self.text.len();
        // Long words may be tapped more carelessly.
        let mut score = 0.5 * tuning::TAP_PRECISION.at(self.slid - tuning::TAP_CARELESSNESS.at(length as f32)) * 10.0;
        if length == 1 {
            score *= 0.5;
        }
        max(score, best + -0.01)
    }
}
