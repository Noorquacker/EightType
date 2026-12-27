//! Swipes words with simulated fingers and shows what the engine makes of them.
//!
//! ```text
//! cargo run --release --example swipe -- hello keyboard     the best five candidates of each word
//! cargo run --release --example swipe -- --random 1000      how many of 1000 words come out right, and how long that takes
//! cargo run --release --example swipe -- --random 1000 216  the same with a gap in the middle, four keys wide
//! ```

#[path = "../tests/common/mod.rs"]
mod common;

use std::time::Instant;

use common::*;
use noortype_engine::dictionary::Dictionary;
use noortype_engine::engine::Engine;
use noortype_engine::keys::{Geometry, KeyShape, Layout, qwerty};

const WORDS: &str = concat!(env!("CARGO_MANIFEST_DIR"), "/../app/src/main/assets/words.tsv");

fn ms_since(start: Instant) -> f64 {
    start.elapsed().as_secs_f64() * 1000.0
}

/// Rows of keys as the app has them, with the letters of the right hand further to the right
fn split(gap: f32) -> Geometry {
    let shape = |letter: char, x: f32, y: f32, wide: f32| KeyShape {
        letter,
        left: x - wide / 2.0,
        top: y - 27.0,
        right: x + wide / 2.0,
        bottom: y + 27.0,
    };
    let mut keys: Vec<KeyShape> = ('a'..='z')
        .map(|c| {
            let at = key_center(c);
            shape(c, at.x + if LEFT_HALF.contains(c) { 0.0 } else { gap }, at.y, 54.0)
        })
        .collect();
    keys.push(shape('\'', 523.0 + gap, 135.0, 33.0));
    keys.push(shape('\0', 40.0, 189.0, 80.0));
    keys.push(shape('\0', 500.0 + gap, 189.0, 80.0));
    keys.push(KeyShape { letter: ' ', left: 189.0, top: 216.0, right: 405.0 + gap, bottom: 270.0 });
    Layout::new(&keys, 540.0 + gap).geometry
}

fn main() -> std::io::Result<()> {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let list = std::fs::read_to_string(WORDS)?;
    let start = Instant::now();
    let words = Dictionary::parse(&list);
    println!("{} words, {} nodes, loaded in {:.0} ms", words.words().len(), words.node_count(), ms_since(start));
    let mut engine = Engine::new(qwerty(540));

    if args.first().is_none_or(|a| a != "--random") {
        for word in &args {
            perform(&mut engine, &swipe(word, TWO_FINGERS), 0.0);
            let start = Instant::now();
            let found = engine.candidates(&words, 5);
            let found: Vec<String> = found.iter().map(|c| format!("{} {:.2}", c.text, c.score)).collect();
            println!("{word} ({:.2} ms): {}", ms_since(start), found.join("  "));
            engine.clear();
        }
        return Ok(());
    }

    let plain: Vec<&str> = words.words().iter().map(|w| w.text.as_str()).filter(|w| w.bytes().all(|c| c.is_ascii_lowercase())).collect();
    let gap: f32 = args.get(2).and_then(|n| n.parse().ok()).unwrap_or(0.0);
    if gap > 0.0 {
        engine.set_keyboard(split(gap));
    }
    let mut random = Random::new(1);
    let count = args.get(1).and_then(|n| n.parse().ok()).unwrap_or(1000);
    let sample: Vec<&str> = (0..count).map(|_| plain[random.below(plain.len())]).collect();
    for (name, style) in [("one finger", ONE_FINGER), ("two fingers", TWO_FINGERS), ("two fingers, fast", FAST), ("taps", TAPS)] {
        let (mut first, mut among_three, mut touches, mut times) = (0, 0, 0.0, Vec::new());
        for (word, seed) in sample.iter().zip(1..) {
            let events = swipe_split(word, Style { seed, ..style }, gap);
            let start = Instant::now();
            perform(&mut engine, &events, 0.0);
            touches += ms_since(start);
            let start = Instant::now();
            let found = engine.candidates(&words, 3);
            times.push(ms_since(start));
            engine.clear();
            first += usize::from(found.first().is_some_and(|c| c.text == *word));
            among_three += usize::from(found.iter().any(|c| c.text == *word));
        }
        times.sort_by(f64::total_cmp);
        let percent = |n: usize| 100.0 * n as f64 / count as f64;
        println!(
            "{name:<18} first {:5.1} %  in three {:5.1} %  search median {:.2} ms, 99th percentile {:.2} ms  touches {:.2} ms per word",
            percent(first),
            percent(among_three),
            times[count / 2],
            times[count * 99 / 100],
            touches / count as f64
        );
    }
    Ok(())
}
