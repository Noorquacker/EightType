//! Swiped words come out right, and pauses separate them.

mod common;

use common::*;
use eighttype_engine::dictionary::{Dictionary, Word};
use eighttype_engine::engine::Engine;
use eighttype_engine::keys::qwerty;
use eighttype_engine::math::{Vec2, vec2};

const WORDS: &str = "the\t255\nthere\t240\nthree\t210\nthey\t235\nthen\t225\nhello\t170\nhelp\t200\nhell\t150\nheld\t160\nworld\t215\n\
    word\t210\nwould\t235\nkeyboard\t150\nswipe\t120\nstop\t190\nshop\t180\nstep\t185\npeople\t230\npurple\t140\n\
    good\t225\ngod\t120\ngoods\t150\nletter\t190\nlater\t200\nbetter\t215\nbutter\t160\nquick\t170\nbrown\t165\nfox\t140\n\
    jumps\t120\nover\t225\nlazy\t130\ndog\t180\nit's\t220\nits\t225\ncan't\t215\na\t250\ni\t255\n\nbroken line\n";

/// What comes out, starting with nothing typed
fn best(engine: &mut Engine, words: &Dictionary, events: &[Event]) -> String {
    engine.clear();
    perform(engine, events, 0.0);
    assert!(!engine.is_touching());
    engine.candidates(words, 1).first().map(|c| c.text.clone()).unwrap_or_default()
}

#[test]
fn words_come_out_right() {
    let words = Dictionary::parse(WORDS);
    assert_eq!(words.words().len(), 38);
    let mut engine = Engine::new(qwerty(540));
    assert!(engine.candidates(&words, 5).is_empty());
    let styles = [("one finger", ONE_FINGER), ("two fingers", TWO_FINGERS), ("fast", FAST), ("taps", TAPS)];
    for word in ["the", "hello", "world", "keyboard", "stop", "letter", "good", "quick", "brown", "purple"] {
        for (name, style) in styles {
            assert_eq!(best(&mut engine, &words, &swipe(word, Style { seed: 2, ..style })), word, "{name}");
        }
    }
    // Apostrophes need not be swiped.
    assert_eq!(best(&mut engine, &words, &swipe("cant", TWO_FINGERS)), "can't");
}

#[test]
fn two_words_at_once() {
    let words = Dictionary::parse(WORDS);
    let mut engine = Engine::new(qwerty(540));
    let pair = |pause: f64, tap: bool| {
        let mut events = swipe("good", TWO_FINGERS);
        let end = events[events.len() - 1].time;
        if tap {
            // A bit too high for the space bar
            for (after, action) in [(0.08, Action::Down), (0.095, Action::Move), (0.12, Action::Up)] {
                events.push(Event { time: end + after, finger: 0, action, pos: vec2(270.0, 210.0) });
            }
        }
        events.extend(later(swipe("word", Style { seed: 2, ..TWO_FINGERS }), end + pause));
        events
    };
    assert_eq!(best(&mut engine, &words, &pair(0.2, true)), "good word");
    assert_ne!(best(&mut engine, &words, &pair(0.35, false)), "good word");
    engine.options.breaks.at_pauses = true;
    assert_eq!(best(&mut engine, &words, &pair(0.35, false)), "good word");
    // An even pace is no pause.
    assert_eq!(best(&mut engine, &words, &swipe("good", Style { letter_time: 0.3, ..TAPS })), "good");
}

#[test]
fn pauses_end_words() {
    let q = key_center('q');
    let mut engine = Engine::new(qwerty(540));
    engine.options.breaks.at_pauses = true;
    assert!(!engine.starts_new_word(q, 5.0) && !engine.finished_by_pause(60.0), "no word yet");
    perform(&mut engine, &swipe("good", TWO_FINGERS), 0.0);
    assert!(!engine.starts_new_word(q, 0.6) && engine.starts_new_word(q, 3.0));
    assert!(!engine.finished_by_pause(1.0) && engine.finished_by_pause(60.0));
    engine.clear();
}

/// One at a time, with 0.2 seconds in between
struct Finger {
    engine: Engine,
    now: f64,
}

impl Finger {
    /// Whether it was a new word
    fn stroke(&mut self, from: Vec2, to: Vec2) -> bool {
        self.engine.down(1, from, self.now);
        for i in 1..=9 {
            self.engine.moved(1, from.lerp(to, i as f32 / 9.0), self.now);
            self.now += FRAME;
            self.engine.frame(self.now, FRAME);
        }
        self.engine.up(1, to, self.now);
        self.now += 0.2;
        self.engine.started_new_word()
    }

    fn starts_new_word(&self, after: f64) -> bool {
        self.engine.starts_new_word(key_center('a'), self.now + after)
    }
}

fn finger_with_short_pauses() -> Finger {
    let mut engine = Engine::new(qwerty(540));
    engine.options.breaks.at_pauses = true;
    engine.options.breaks.pause = 0.09;
    Finger { engine, now: 0.0 }
}

#[test]
fn after_a_tap_it_takes_a_swipe_or_a_longer_pause() {
    let mut f = finger_with_short_pauses();
    let (i, a, m) = (key_center('i'), key_center('a'), key_center('m'));
    assert!(!f.stroke(i, i) && !f.starts_new_word(0.0) && f.starts_new_word(0.3));
    assert!(!f.stroke(a, a));
    assert_eq!(f.engine.strokes().len(), 2);
    assert!(f.stroke(a, m));
    assert_eq!(f.engine.strokes().len(), 2);
    f.engine.next_word();
    assert_eq!(f.engine.strokes().len(), 1);
    assert!(!f.engine.started_new_word() && f.starts_new_word(0.0));
    f.engine.clear();
    assert!(f.engine.strokes().is_empty());
}

#[test]
fn slow_and_even_taps_are_one_word() {
    let mut f = finger_with_short_pauses();
    let a = key_center('a');
    for i in 0..4 {
        assert_eq!(f.starts_new_word(0.0), i == 1 || i == 2, "tap {i}");
        f.stroke(a, a);
        f.now += 0.5;
    }
    assert!(!f.starts_new_word(0.0) && !f.engine.finished_by_pause(f.now + 60.0));
    assert_eq!(f.engine.pause_needed(), None);
}

#[test]
fn only_finished_touches_count() {
    let words = Dictionary::parse(WORDS);
    let mut engine = Engine::new(qwerty(540));
    engine.down(1, key_center('q'), 0.0);
    assert!(engine.is_touching() && engine.strokes().is_empty());
    engine.cancel(1);
    assert!(!engine.is_touching() && engine.candidates(&words, 1).is_empty());
    engine.up(1, key_center('q'), 0.1); // nobody is there
    assert!(engine.strokes().is_empty());
}

#[test]
fn words_that_come_later() {
    let mut words = Dictionary::default();
    let mut engine = Engine::new(qwerty(540));
    let shop = swipe("shop", TWO_FINGERS);
    assert_eq!(best(&mut engine, &words, &shop), "");
    words.add(Word::new("shop", 200));
    assert_eq!(best(&mut engine, &words, &shop), "shop");
    assert!(words.set_score("shop", 255) && !words.set_score("shoppe", 255));
}

/// Nothing that fingers do, and no layout, may make it panic.
#[test]
fn whatever_the_fingers_do() {
    let words = Dictionary::parse(WORDS);
    let mut random = Random::new(7);
    for round in 0..300 {
        let mut engine = Engine::new(if round % 50 == 49 { Default::default() } else { qwerty([540, 300, 1200][round % 3]) });
        engine.options.breaks.at_pauses = round % 2 == 0;
        let mut now = random.part() * 100.0;
        for _ in 0..random.below(150) {
            let finger = random.below(4) as i32;
            // Now and then far away, or not even a place
            let far = [1.0, 1.0, 1.0, 1.0, 30.0, 1e30, f64::NAN][random.below(7)];
            let pos = vec2((random.part() * 560.0 * far - 10.0) as f32, (random.part() * 280.0 * far - 10.0) as f32);
            match random.below(12) {
                0..=2 => engine.down(finger, pos, now),
                3..=6 => engine.moved(finger, pos, now),
                7..=8 => engine.up(finger, pos, now),
                9 => engine.frame(now, random.part() * 0.1),
                10 => drop(engine.choose(finger, ['é', 'x', '3'][random.below(3)], now)),
                _ => drop((engine.is_held(finger, 0.3), engine.started_new_word(), engine.undo())),
            }
            // Time may stand still, or go back.
            now += [0.0, 0.004, 0.016, 0.3, -0.01][random.below(5)];
        }
        engine.sensible_strokes(&words);
        assert!(engine.candidates(&words, 5).iter().all(|c| !c.text.is_empty()));
    }
}

#[test]
fn nobody_rests_on_a_double_letter_at_the_end() {
    let words = Dictionary::parse("all\t249\nask\t183\nam\t190\ntell\t190\ntrek\t157\ntel\t119\nbell\t180\nbel\t146\n");
    let mut e = Engine::new(qwerty(540));
    for (word, swiped) in [("all", "al"), ("tell", "tel"), ("bell", "bel")] {
        perform(&mut e, &swipe(swiped, ONE_FINGER), 0.0);
        assert_eq!(e.candidates(&words, 1)[0].text, word);
        e.clear();
    }
}
