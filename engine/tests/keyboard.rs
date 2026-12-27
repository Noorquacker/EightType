//! What only the keyboard on the screen has to deal with.

mod common;

use common::*;
use noortype_engine::keyboard::{Keyboard, Touch};
use noortype_engine::keys::KeyShape;
use noortype_engine::math::vec2;

fn keyboard(words: &str) -> Keyboard {
    split_keyboard(words, 0.0)
}

/// With a gap in the middle, which the space bar goes across
fn split_keyboard(words: &str, gap: f32) -> Keyboard {
    let mut keys = Vec::new();
    for (row, x, y) in [("qwertyuiop", 0.0, 54.0), ("asdfghjkl", 21.0, 108.0), ("zxcvbnm", 81.0, 162.0)] {
        for (letter, i) in row.chars().zip(0i16..) {
            let left = x + 54.0 * f32::from(i) + if LEFT_HALF.contains(letter) { 0.0 } else { gap };
            keys.push(KeyShape { letter, left, top: y, right: left + 54.0, bottom: y + 54.0 });
        }
    }
    if gap > 0.0 {
        let left = 297.0 + gap; // both thumbs have a B
        keys.push(KeyShape { letter: 'b', left, top: 162.0, right: left + 54.0, bottom: 216.0 });
    }
    keys.push(KeyShape { letter: ' ', left: 135.0, top: 216.0, right: 405.0 + gap, bottom: 270.0 });
    let mut k = Keyboard::new(words);
    k.composer.options.auto_capitals = false;
    k.set_layout(&keys, 540.0 + gap);
    k
}

#[test]
fn a_split_keyboard_types_the_same() {
    let gap = 216.0;
    let mut k = split_keyboard("hello\t170\nworld\t215\nthing\t200\ngood\t225\nto\t250\n", gap);
    for word in ["hello", "world", "thing", "good", "to"] {
        for style in [ONE_FINGER, TWO_FINGERS, TAPS] {
            for e in swipe_split(word, style, gap) {
                let action = [Touch::Down, Touch::Move, Touch::Up][e.action as usize];
                k.touch(action, e.finger, vec2(e.pos.x, e.pos.y), 10.0 + e.time);
            }
            assert_eq!(k.composer.suggestions(1, 12.0).first().map(|s| s.text.as_str()), Some(word));
            k.composer.engine.clear();
        }
    }
    // Taps in the gap are for the key that is nearer.
    let gap_taps = [(290.0, 81.0, "t"), (370.0, 81.0, "t"), (386.0, 81.0, "y"), (470.0, 81.0, "y")];
    let both = [(324.0, 189.0, "b"), (540.0, 189.0, "b"), (594.0, 189.0, "n")];
    for (x, y, letter) in gap_taps.into_iter().chain(both) {
        k.touch(Touch::Down, 1, vec2(x, y), 20.0);
        k.touch(Touch::Up, 1, vec2(x, y), 20.05);
        assert_eq!(k.composer.suggestions(1, 21.0).first().map(|s| s.text.as_str()), Some(letter), "at {x}");
        k.composer.engine.clear();
    }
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
