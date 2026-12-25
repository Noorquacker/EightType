//! What needs no words: spaces, the backspace key, moving the cursor, letter case, and text as tokens.

use eighttype_engine::context::tokens;
use eighttype_engine::dictionary::Word;
use eighttype_engine::gestures::{BackspaceAction, BackspaceKey, CursorDrag, CursorStep};
use eighttype_engine::math::{Vec2, vec2};
use eighttype_engine::spacing::{Edit, Spacing};
use eighttype_engine::text::{as_word, lower, straight, upper};

/// Words in brackets, everything else a key at a time; "_" is a space and "~" a pause.
fn typed(keys: &str) -> String {
    let (mut spacing, mut text, mut now) = (Spacing::default(), String::new(), 0.0);
    let mut keys = keys.chars();
    while let Some(key) = keys.next() {
        now += 0.2;
        let edit = match key {
            '[' => spacing.word(&text, &keys.by_ref().take_while(|&c| c != ']').collect::<String>()),
            '_' => spacing.space(&text, now),
            '~' => {
                now += 1.0;
                continue;
            }
            _ => spacing.character(&text, key),
        };
        for _ in 0..edit.remove {
            text.pop();
        }
        text += &edit.insert;
    }
    text
}

#[test]
fn spaces_come_when_they_are_needed() {
    let cases = [
        ("[Hello],[you]![How][are][you]?", "Hello, you! How are you?"),
        ("[Hello]_,[you]", "Hello, you"),
        ("[one]_[two]~_[three]", "one two three"),
        ("[one]__[two]", "one. two"),
        ("[one]_~_[two]", "one  two"),
        ("[one],__[two]", "one,  two"),
        ("[pi]3.14[or][so]", "pi 3.14 or so"),
        ("[at]10:30,[yes],5", "at 10:30, yes, 5"),
        ("[twenty]-[one]", "twenty-one"),
        ("[he][said]\"[no]\"[and][left]", "he said “no” and left"),
        ("[one]([two])[three]", "one (two) three"),
        ("[a][b]\n[c]", "a b\nc"),
        ("'[tis]", "‘tis"),
        ("[dogs]'[s]", "dogs’s"),
        ("[John]['s][dog]", "John's dog"),
    ];
    for (keys, text) in cases {
        assert_eq!(typed(keys), text, "{keys}");
    }
    assert_eq!(straight("“it’s”"), "\"it's\"");
    assert_eq!(Spacing::default().word("typed elsewhere", "s"), Edit { remove: 0, insert: "s".to_owned() });
}

/// Slides there in 50 steps.
fn drag(mut moved: impl FnMut(Vec2), from: Vec2, to: Vec2) {
    (1..=50).for_each(|i| moved(from.lerp(to, i as f32 / 50.0)));
}

#[test]
fn backspace_key() {
    use BackspaceAction::{DeleteLetter, DeleteWord, Restore};
    let mut did = Vec::new();
    let (start, left) = (vec2(500.0, 500.0), vec2(340.0, 500.0));
    let mut key = BackspaceKey::new(start, 100.0);
    key.moved(vec2(498.0, 500.0), &mut |a| did.push(a));
    key.up(&mut |a| did.push(a));
    assert_eq!(did, [DeleteWord], "tapped");

    did.clear();
    let mut key = BackspaceKey::new(start, 100.0);
    drag(|p| key.moved(p, &mut |a| did.push(a)), start, left);
    assert_eq!(did, [DeleteLetter; 3]);
    drag(|p| key.moved(p, &mut |a| did.push(a)), left, vec2(450.0, 500.0));
    assert!(did.len() > 3 && did[3..].iter().all(|&a| a == Restore));
    did.clear();
    drag(|p| key.moved(p, &mut |a| did.push(a)), vec2(450.0, 500.0), vec2(450.0, 400.0));
    drag(|p| key.moved(p, &mut |a| did.push(a)), vec2(450.0, 400.0), vec2(300.0, 400.0));
    key.up(&mut |a| did.push(a));
    assert!(did.contains(&DeleteWord) && !did.contains(&DeleteLetter), "up makes it whole words");

    let mut key = BackspaceKey::new(start, 100.0);
    let mut at = Vec::new();
    for hundredths in 0..200 {
        key.frame(0.01, &mut |_| at.push(hundredths));
    }
    assert!(at.len() > 9 && (49..52).contains(&at[0]) && at[1] - at[0] > at[5] - at[4], "faster and faster");
    key.up(&mut |_| panic!("lifting is no tap"));
}

#[test]
fn cursor_drag() {
    use CursorStep::{Down, Left, Right, Up};
    let mut at = vec2(500.0, 500.0);
    let mut cursor = CursorDrag::new(at, 100.0, 120.0);
    let mut by = |x: f32, y: f32| {
        let mut did = Vec::new();
        drag(|p| cursor.moved(p, &mut |s| did.push(s)), at, at + vec2(x, y));
        at += vec2(x, y);
        did
    };
    assert_eq!(by(-110.0, 0.0), [Left; 5]);
    let right = by(110.0, 10.0);
    assert!(right.len() >= 4 && right.iter().all(|&s| s == Right));
    assert_eq!(by(0.0, 130.0), [Down; 2]);
    assert!(by(5.0, -130.0).contains(&Up));
}

#[test]
fn letter_case() {
    let word = as_word("Été");
    assert_eq!((word.text.as_str(), word.flags), ("été", Word::FIRST_CAPITAL));
    assert_eq!(upper("straße ё"), "STRAßE Ё");
    assert_eq!(lower("Ё"), "ё");
}

#[test]
fn text_as_tokens() {
    assert_eq!(tokens("it's a well-known fact... right?!  yes"), ["it's", "a", "well-known", "fact", ".", "right", "?", "yes"]);
    assert_eq!(tokens("café, no"), ["café", "no"]);
    assert!(tokens("").is_empty() && tokens("...").is_empty());
}
