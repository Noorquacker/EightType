//! The numbers that weigh the scores, the same as in Nintype. All of them were tuned together, so measure before changing one.

use crate::curve::Curve;

// Going back in time (penalty)
/// By seconds
pub const BACK_IN_TIME: Curve =
    Curve(&[(0.0, 1.0), (0.02, 0.98), (0.04, 0.93), (0.1, 0.5), (0.2, 0.3), (0.5, 0.1), (1.0, 0.05), (2.0, 0.01), (4.0, 0.004)]);
/// The same, for the latest letter of any finger
pub const BACK_IN_TIME_MILD: Curve =
    Curve(&[(0.0, 1.0), (0.02, 0.96), (0.04, 0.93), (0.1, 0.91), (0.2, 0.89), (0.5, 0.86), (1.0, 0.83), (2.0, 0.8), (4.0, 0.75)]);
/// By seconds between the touches
pub const BACK_TO_EARLIER_TOUCH: Curve =
    Curve(&[(0.0, 1.0), (0.02, 0.8), (0.04, 0.6), (0.1, 0.4), (0.2, 0.3), (0.5, 0.1), (1.0, 0.05), (2.0, 0.01), (4.0, 0.004)]);

// Coverage
/// How well a place covers a key, by the distance in keys
pub const KEY_DISTANCE: Curve = Curve(&[(0.25, 1.0), (0.5, 0.8), (0.75, 0.4), (1.0, 0.25), (1.5, 0.0)]);
/// By letters into the word
pub const SLOT_WIDTH: Curve = Curve(&[(1.0, 0.8), (2.0, 0.6), (3.0, 0.5), (4.0, 0.4)]);
/// By letters from the slot
pub const SLOT_WEIGHT: Curve = Curve(&[(0.0, 1.0), (1.0, 0.6), (2.0, 0.1), (3.0, 0.0)]);
/// By letters before the end
pub const LAST_LETTER: Curve = Curve(&[(-0.5, 0.0), (0.0, 1.0), (1.0, 0.3), (1.5, 0.0)]);
/// By letters that the word lacks
pub const TOO_SHORT: Curve = Curve(&[(0.0, 1.0), (1.0, 0.7), (2.0, 0.5), (3.0, 0.3), (4.0, 0.1)]);

// Timeline
/// By letters ahead
pub const NEXT_OF_SAME_FINGER: Curve = Curve(&[(0.0, 0.5), (0.3, 0.85), (1.0, 1.0), (2.0, 0.6), (3.0, 0.3), (4.0, 0.1)]);
/// By letters ahead
pub const NEXT_OF_OTHER_FINGER: Curve =
    Curve(&[(-3.0, 0.2), (-2.0, 0.6), (-1.0, 0.85), (0.0, 0.9), (1.0, 1.0), (2.0, 0.85), (3.0, 0.7), (4.0, 0.4), (5.0, 0.1)]);
/// By seconds
pub const SLIDE_AGE: Curve = Curve(&[(0.2, 1.0), (0.3, 0.9), (0.5, 0.7), (1.0, 0.4), (1.5, 0.0)]);
/// By keys
pub const SLIDE_LENGTH: Curve = Curve(&[(2.0, 1.0), (3.0, 0.7), (5.0, 0.5)]);
/// How far a tap may move, by its seconds
pub const TAP_TOLERANCE: Curve = Curve(&[(0.07, 1.0), (0.1, 0.5), (0.15, 0.3), (0.2, 0.1)]);
/// By seconds
pub const DOUBLE_LETTER_DWELL: Curve = Curve(&[(0.05, 0.0), (0.15, 1.0)]);
/// By seconds between the first letters of the fingers
pub const FINGER_LEAD: Curve = Curve(&[(0.0, 0.5), (0.05, 0.2), (0.1, 0.1), (0.2, 0.05), (0.3, 0.0)]);
/// By the number of stops
pub const STOPS_TELL_ENOUGH: Curve =
    Curve(&[(1.0, 1.0), (2.0, 1.0), (3.0, 0.96), (4.0, 0.9), (5.0, 0.85), (6.0, 0.8), (7.0, 0.7), (10.0, 0.6), (15.0, 0.4)]);

// Sampling
/// What it costs to leave out a point, by degrees
pub const PASSING_A_TURN: Curve = Curve(&[(0.0, 1.0), (15.0, 0.99), (30.0, 0.95), (45.0, 0.9), (90.0, 0.6), (130.0, 0.3)]);
/// By speed
pub const FORWARD_ERROR: Curve = Curve(&[(0.5, 1.0), (0.7, 0.95), (1.0, 0.9), (1.5, 0.8), (2.0, 0.7), (3.0, 0.65)]);
/// By seconds
pub const DWELL_SHARPENS: Curve = Curve(&[(0.0, 1.0), (0.1, 1.15), (0.2, 1.3), (0.33, 1.9), (0.5, 3.0)]);
/// By the cosine to the slow down before
pub const SPEED_UP_DIRECTION: Curve = Curve(&[(0.2, -4.0), (0.4, 0.2), (0.6, 0.6), (0.76, 1.0)]);
/// By keys since then
pub const SPEED_UP_WAY: Curve = Curve(&[(0.6, 2.0), (1.0, 1.0), (1.2, 0.3), (1.6, 0.2)]);
/// By seconds since then
pub const SPEED_UP_TIME: Curve = Curve(&[(0.03, 2.0), (0.05, 1.0), (0.1, 0.5), (0.15, 0.3), (0.2, 0.15), (0.35, -0.5)]);
/// By keys
pub const FIRST_WAY: Curve = Curve(&[(0.4, 0.0), (1.0, 0.3), (1.2, 0.8), (1.34, 1.0)]);
/// By seconds
pub const FIRST_TIME: Curve = Curve(&[(0.01, 0.0), (0.05, 0.2), (0.08, 0.8), (0.1, 1.0)]);
/// By seconds
pub const SHORT_STROKE: Curve = Curve(&[(0.02, 0.05), (0.04, 0.2), (0.08, 0.5), (0.12, 0.75), (0.15, 1.0)]);
/// By the cosine of the directions
pub const SAME_LETTER_TURN: Curve = Curve(&[(-1.0, 0.5), (-0.5, 0.7), (0.0, 1.0), (0.33, 1.1), (0.66, 1.5), (1.0, 6.0)]);
/// By seconds
pub const SAME_LETTER_TIME: Curve = Curve(&[(0.0, 1.0), (0.02, 0.98), (0.04, 0.96), (0.07, 0.67), (0.1, 0.4), (0.2, 0.1), (0.3, 0.0)]);
/// By keys
pub const SAME_LETTER_WAY: Curve = Curve(&[(0.0, 1.0), (0.5, 0.95), (1.0, 0.85), (1.15, 0.5), (1.5, 0.15), (1.75, 0.0)]);
/// By keys
pub const PAIR_WAY: Curve = Curve(&[(0.0, 0.4), (0.5, 0.75), (1.0, 0.89), (1.3, 0.96)]);
/// By seconds
pub const PAIR_TIME: Curve = Curve(&[(0.02, 1.9), (0.04, 1.3), (0.055, 1.0), (0.07, 0.8), (0.1, 0.5), (0.13, 0.25), (0.15, 0.01)]);
/// By seconds of the stroke
pub const PAIR_STROKE: Curve = Curve(&[(0.06, 7.0), (0.08, 3.0), (0.1, 1.0), (0.3, 0.5)]);

// Search
/// By letters
pub const SHORT_WORD: Curve = Curve(&[(3.0, 1.0), (4.0, 0.5), (5.0, 0.15), (6.0, 0.0)]);
/// By their share of the word
pub const SKIPPED_LETTERS: Curve =
    Curve(&[(0.0, 1.0), (0.1, 0.85), (0.14285715, 0.75), (0.16666667, 0.6), (0.2, 0.4), (0.33, 0.2), (0.5, 0.05), (0.6, 0.0)]);
/// For stops of the other finger, by speed
pub const PATIENCE: Curve = Curve(&[(70.0, 0.13), (120.0, 0.28)]);
/// By letters into the word
pub const PATIENCE_LATER: Curve = Curve(&[(2.0, 0.0), (5.0, 1.0)]);
/// By speed
pub const MISSED_WHEN_FAST: Curve = Curve(&[(50.0, 1.0), (120.0, 0.6)]);
/// By letters
pub const MISSED_IN_LONG_WORD: Curve = Curve(&[(5.0, 1.0), (8.0, 0.5), (12.0, 0.2)]);
/// By letters into the word
pub const MISSED_LATER: Curve = Curve(&[(2.0, 0.0), (4.0, 0.5), (6.0, 1.0)]);
/// By keys
pub const EARLIER_SLIDE: Curve = Curve(&[(0.4, 0.1), (1.0, 0.7), (1.5, 1.0)]);
/// Degrees that are fine, by keys
pub const SLIDE_ANGLE: Curve = Curve(&[(0.25, 35.0), (0.5, 28.0), (1.0, 16.0), (2.0, 7.0), (3.0, 4.0)]);
/// By keys
pub const SLIDE_STRICTNESS: Curve = Curve(&[(0.25, 0.1), (0.5, 0.2), (1.0, 0.5), (2.0, 0.8), (3.0, 1.0)]);
/// By speed
pub const LETTER_IN_PASSING: Curve = Curve(&[(600.0, 1.0), (1000.0, 0.5), (1400.0, 0.1), (1900.0, 0.0)]);
/// By their number
pub const MISSING_ACCENTS: Curve = Curve(&[(0.0, 1.0), (1.0, 0.7), (2.0, 0.4), (3.0, 0.2)]);

// Two words
/// By keys
pub const TIME_TO_NEXT_KEY: Curve = Curve(&[(0.3, 0.05), (0.7, 0.023), (1.2, 0.01), (1.5, 0.0)]);
/// By the length of the pause
pub const PAUSE_IS_SPACE: Curve = Curve(&[(0.5, 0.1), (0.6, 0.3), (0.7, 0.7), (0.8, 0.9), (0.9, 1.0), (1.0, 1.25)]);
/// If there is another one as long
pub const PAUSE_IS_SPACE_WITH_RIVAL: Curve = Curve(&[(0.5, 0.1), (0.6, 0.2), (0.7, 0.5), (0.8, 0.78), (0.9, 0.94), (1.0, 1.1)]);

/// What a space costs between two swipes, by seconds. Below 0 it is likely. Thumbs that share a word follow each other at once.
pub const SPACE_BETWEEN_SWIPES: Curve = Curve(&[(0.0, 0.0), (0.05, -1.0), (0.12, -5.0), (0.3, -16.0), (0.5, -30.0)]);

// Completion
/// By seconds
pub const AGE_OF_USE: Curve = Curve(&[(0.0, 1.0), (3600.0, 0.9), (86400.0, 0.8), (2592000.0, 0.5)]);
/// Degrees, by keys
pub const DIRECTION_WIDTH: Curve = Curve(&[(1.0, 90.0), (2.0, 60.0), (3.0, 45.0), (4.0, 35.0)]);
/// By letters
pub const DIRECTION_SAME_FINGER: Curve = Curve(&[(-0.1, 0.0), (0.0, 0.4), (1.0, 1.0), (2.0, 0.2), (2.5, 0.0)]);
/// By letters
pub const DIRECTION_OTHER_FINGER: Curve = Curve(&[(-1.0, 0.0), (0.0, 0.6), (1.0, 1.0), (2.0, 0.2), (2.5, 0.0)]);
/// By seconds
pub const DIRECTION_RECENCY: Curve = Curve(&[(-0.4, 0.0), (-0.2, 0.4), (0.0, 1.0)]);

// What was typed and learned
/// By how well earlier phrases fit
pub const PHRASE_FACTOR: Curve =
    Curve(&[(0.0, 1.0), (1.0, 1.3), (2.0, 1.4), (6.0, 1.6), (12.0, 1.85), (22.0, 2.1), (30.0, 2.3), (100.0, 2.7)]);
/// The same as a weight
pub const PHRASE_CONFIDENCE: Curve = Curve(&[(0.0, 0.0), (1.4, 0.4), (4.0, 0.6), (10.0, 0.8), (15.0, 1.0)]);
/// By letters
pub const TAP_CARELESSNESS: Curve = Curve(&[(1.0, 0.0), (2.0, 0.0), (3.0, 0.1), (4.0, 0.2), (5.0, 0.3), (7.0, 0.5), (10.0, 1.0)]);
/// By keys that the fingers slid
pub const TAP_PRECISION: Curve = Curve(&[(0.0, 1.0), (0.5, 0.7), (1.0, 0.5), (2.0, 0.1), (3.0, 0.0)]);
/// By the number of slow downs
pub const HESITATION: Curve = Curve(&[(1.0, 0.9), (2.0, 0.6), (3.0, 0.3), (4.0, 0.1)]);
/// By seconds since the last word
pub const HASTE: Curve = Curve(&[(0.2, 2.5), (0.5, 1.5), (0.7, 1.0), (1.5, 0.6), (2.5, 0.3), (4.0, 0.1)]);
/// By seconds
pub const JUST_DELETED: Curve = Curve(&[(0.2, 0.95), (0.4, 0.6), (0.7, 0.5), (1.2, 0.7), (1.8, 0.85), (2.5, 1.0)]);
