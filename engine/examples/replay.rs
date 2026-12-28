//! Swipes again what the app saved as misread ("Save misread swipes" in its settings), and shows what the engine makes of it now.
//!
//! ```text
//! cargo run --release --example replay -- misread-swipes.txt
//! ```

use noortype_engine::keyboard::{Keyboard, Touch};
use noortype_engine::keys::KeyShape;
use noortype_engine::math::vec2;

const WORDS: &str = concat!(env!("CARGO_MANIFEST_DIR"), "/../app/src/main/assets/words.tsv");

type Result<T> = std::result::Result<T, Box<dyn std::error::Error>>;

fn numbers(s: &str) -> Result<Vec<f64>> {
    Ok(s.split(',').map(str::parse).collect::<std::result::Result<_, _>>()?)
}

fn set_layout(k: &mut Keyboard, fields: &[&str]) -> Result<()> {
    let mut keys = Vec::new();
    for key in &fields[1..] {
        let [letter, left, top, right, bottom] = numbers(key)?[..] else { return Err(format!("a key like {key}").into()) };
        let letter = char::from_u32(letter as u32).ok_or("a key without a letter")?;
        keys.push(KeyShape { letter, left: left as f32, top: top as f32, right: right as f32, bottom: bottom as f32 });
    }
    k.set_layout(&keys, fields[0].parse()?);
    Ok(())
}

/// Each stroke is the finger, and x, y and milliseconds of its points.
fn swipe(k: &mut Keyboard, strokes: &[&str]) -> Result<f64> {
    let mut touches = Vec::new();
    for stroke in strokes {
        let (finger, points) = stroke.split_once(' ').ok_or("a stroke without points")?;
        let finger = finger.parse()?;
        let last = points.split(' ').count() - 1;
        for (i, point) in points.split(' ').enumerate() {
            let [x, y, time] = numbers(point)?[..] else { return Err(format!("a point like {point}").into()) };
            let action = if i == 0 {
                Touch::Down
            } else if i == last {
                Touch::Up
            } else {
                Touch::Move
            };
            touches.push((time / 1000.0, action, finger, vec2(x as f32, y as f32)));
        }
    }
    touches.sort_by(|a, b| a.0.total_cmp(&b.0));
    for &(time, action, finger, pos) in &touches {
        k.touch(action, finger, pos, time);
    }
    Ok(touches.last().map_or(0.0, |t| t.0))
}

fn main() -> Result<()> {
    let path = std::env::args().nth(1).ok_or("which file?")?;
    let mut k = Keyboard::new(&std::fs::read_to_string(WORDS)?);
    k.composer.options.auto_capitals = false;
    let (mut all, mut first, mut among_five, mut erased) = (0, 0, 0, 0);
    for line in std::fs::read_to_string(path)?.lines() {
        match line.split('\t').collect::<Vec<_>>()[..] {
            ["keys", ref fields @ ..] => set_layout(&mut k, fields)?,
            ["word", how, got, meant, _, ref strokes @ ..] => {
                let end = swipe(&mut k, strokes)?;
                let found: Vec<String> = k.composer.suggestions(5, end).into_iter().map(|s| s.text).collect();
                k.composer.engine.clear();
                if how == "erased" {
                    // Deleted again and again, until the user gave up. Nobody knows what it should have been.
                    erased += 1;
                    println!("? ({how}, was {got}): {}", found.join(", "));
                    continue;
                }
                let place = found.iter().position(|w| w.to_lowercase() == meant.to_lowercase());
                all += 1;
                first += usize::from(place == Some(0));
                among_five += usize::from(place.is_some());
                println!("{meant} ({how}, was {got}): {}", found.join(", "));
            }
            _ => return Err(format!("a line like {line}").into()),
        }
    }
    println!("{first} of {all} are right now, {among_five} among the first five");
    if erased > 0 {
        println!("{erased} more were erased, without a word that stayed");
    }
    Ok(())
}
