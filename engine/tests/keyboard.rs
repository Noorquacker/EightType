//! What only the keyboard on the screen has to deal with.

mod common;

use common::*;
use eighttype_engine::keyboard::{Keyboard, Touch};
use eighttype_engine::keys::KeyShape;
use eighttype_engine::math::vec2;

fn keyboard(words: &str) -> Keyboard {
    let mut keys = Vec::new();
    for (row, x, y) in [("qwertyuiop", 0.0, 54.0), ("asdfghjkl", 21.0, 108.0), ("zxcvbnm", 81.0, 162.0)] {
        for (letter, i) in row.chars().zip(0i16..) {
            let left = x + 54.0 * f32::from(i);
            keys.push(KeyShape { letter, left, top: y, right: left + 54.0, bottom: y + 54.0 });
        }
    }
    keys.push(KeyShape { letter: ' ', left: 135.0, top: 216.0, right: 405.0, bottom: 270.0 });
    let mut k = Keyboard::new(words);
    k.composer.options.auto_capitals = false;
    k.set_layout(&keys, 540.0);
    k
}

/// How long the finger seems to be at one point. Between two times no touch arrives, and maybe no frame either; then all at once.
fn longest_stay(k: &mut Keyboard, word: &str, busy: (f64, f64), frames: bool) -> f32 {
    let events = swipe(word, ONE_FINGER);
    let (mut next, mut now) = (0, 0.0);
    while next < events.len() {
        now += 1.0 / 120.0;
        let late = busy.0 < now && now < busy.1;
        while let Some(e) = events.get(next).filter(|e| e.time <= now && !late) {
            let action = match e.action {
                Action::Down => Touch::Down,
                Action::Move => Touch::Move,
                Action::Up => Touch::Up,
            };
            k.touch(action, e.finger, vec2(e.pos.x, e.pos.y), 10.0 + e.time);
            next += 1;
        }
        if frames || !late {
            k.frame(10.0 + now);
        }
    }
    let longest = k.composer.engine.strokes().iter().flat_map(|s| &s.points).map(|p| p.duration).fold(0.0, f32::max);
    k.composer.engine.clear();
    longest
}

#[test]
fn a_busy_phone_is_no_resting_finger() {
    let mut k = keyboard("and\t250\n");
    let usual = longest_stay(&mut k, "world", (0.0, 0.0), true);
    for start in [0.1, 0.15, 0.2, 0.25] {
        for frames in [false, true] {
            let stay = longest_stay(&mut k, "world", (start, start + 0.1), frames);
            assert!((stay - usual).abs() < 0.001, "{stay} instead of {usual}");
        }
    }
}

#[test]
fn a_long_press_takes_as_long_as_it_says() {
    let mut k = keyboard("and\t250\n");
    k.touch(Touch::Down, 1, vec2(27.0, 81.0), 10.0);
    let mut held = 0.0;
    while !k.is_held(1, 0.34) {
        held += 1.0 / 120.0;
        k.frame(10.0 + held);
        assert!(held < 1.0);
    }
    assert!((held - 0.34).abs() < 0.035, "{held}");
}
