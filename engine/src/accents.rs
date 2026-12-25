//! Long press: the accents and symbols behind a key, and choosing one by sliding there.

use std::collections::BTreeMap;

use crate::keys::{Geometry, Key};
use crate::math::{Chaser, Vec2, clamp, vec2};

/// What else a letter, a digit or a punctuation mark may stand for, in the order it is offered. So many of them are offered always,
/// the rest if a language uses them.
const ACCENTS: [(char, &str, usize); 32] = [
    ('!', "¡", 1),
    ('"', "”“„»«", 5),
    ('$', "¢¥₩", 3),
    ('%', "‰‱", 2),
    ('&', "§", 1),
    ('\'', "’‘`", 3),
    ('-', "–—―•", 4),
    ('.', "…", 1),
    ('/', "\\", 1),
    ('0', "°⁰", 2),
    ('1', "¹", 1),
    ('2', "²", 1),
    ('3', "³", 1),
    ('4', "⁴", 1),
    ('5', "⁵", 1),
    ('6', "⁶", 1),
    ('7', "⁷", 1),
    ('8', "⁸", 1),
    ('9', "⁹", 1),
    ('?', "¿", 1),
    ('a', "äàáâæãåăāảạấầẩẫậắằẳẵặ", 9),
    ('c', "çćĉ", 3),
    ('e', "éèêëęėēẻẽẹếềểễệ", 7),
    ('g', "ğ", 1),
    ('i', "ıîïìíỉị", 5),
    ('l', "ł", 1),
    ('n', "ñń", 2),
    ('o', "òóôõöøœōŏőỏọốồổỗộớờởỡợ", 10),
    ('s', "ßș", 2),
    ('t', "ț", 1),
    ('u', "ùúûüūủụứừửữự", 5),
    ('y', "ÿỳỷỹỵ", 1),
];

/// `first`: the ones to put before the others, in this order
pub fn accents(c: char, first: &[char]) -> Vec<char> {
    let Some(&(_, others, common)) = ACCENTS.iter().find(|a| a.0 == c) else { return Vec::new() };
    let rank = |c: &char| first.iter().position(|f| f == c).unwrap_or(usize::MAX);
    let mut out: Vec<char> = others.chars().enumerate().filter(|(i, c)| *i < common || first.contains(c)).map(|(_, c)| c).collect();
    out.sort_by_key(rank);
    out
}

/// The digit and the symbols above a letter of the top row; `column` from 0 to 9
pub fn top_row_symbols(column: usize) -> &'static str {
    ["1[(", "2@", "3#", "4\\/", "5%", "6^", "7&*", "8-", "9+", "0])"].get(column).copied().unwrap_or("")
}

#[derive(Clone, Debug)]
pub struct Choice {
    pub letter: char,
    /// From the key; rows go down, the finger's own choices are in 0.
    column: i32,
    row: i32,
    pub center: Vec2,
    pub left: f32,
    pub right: f32,
}

#[derive(Clone, Debug)]
pub struct Chooser {
    choices: Vec<Choice>,
    key: Vec2,
    finger: Vec2,
    key_width: f32,
    row_height: f32,
    /// Stays while the finger moves up or down
    x: f32,
    direction: Chaser<Vec2>,
    selected: Option<usize>,
}

/// The next free column: next to the key first, then on both sides in turn, as long as there is room
fn next_column(taken: &mut (i32, i32), most_left: i32, most_right: i32) -> i32 {
    let (left, right) = *taken;
    if (left, right) == (0, 0) {
        *taken = (-1, 1);
        return 0;
    }
    let to_right = if right <= -left { right < most_right } else { left - 1 < most_left };
    if to_right {
        taken.1 += 1;
        right
    } else {
        taken.0 -= 1;
        left
    }
}

impl Chooser {
    /// The key's own letter is the one the finger starts on. Symbols are in the row above the accents.
    pub fn new(keyboard: &Geometry, key: &Key, letter: char, accents: &[char], symbols: &str, finger: Vec2) -> Chooser {
        let (key_width, row_height) = (keyboard.key_width, keyboard.row_height);
        let width = key_width as i32;
        let (most_left, most_right) = (-(key.left / width) - 1, (keyboard.width - key.right) / width + 1);
        let mut rows: BTreeMap<i32, (i32, i32)> = BTreeMap::new();
        let choice = |(letter, row): (char, i32)| {
            let column = next_column(rows.entry(row).or_default(), most_left, most_right);
            let center = vec2(key.center.x + column as f32 * key_width, key.center.y + (row - 1) as f32 * row_height);
            Choice { letter, column, row, center, left: center.x - key_width * 0.5, right: center.x + key_width * 0.5 }
        };
        // Many of them get a second row.
        let row = |i: usize| i32::from(accents.len() > 10 && i >= 7);
        let all = symbols.chars().map(|c| (c, -1)).chain([(letter, 0)]).chain(accents.iter().enumerate().map(|(i, &c)| (c, row(i))));
        let mut choices: Vec<Choice> = all.map(choice).collect();
        choices.sort_by_key(|c| (c.column, c.row));
        let mut chooser =
            Chooser { choices, key: key.center, finger, key_width, row_height, x: finger.x, direction: Chaser::default(), selected: None };
        chooser.select(finger);
        chooser
    }

    pub fn choices(&self) -> &[Choice] {
        &self.choices
    }

    /// None when the finger went down, away from them.
    pub fn selected(&self) -> Option<usize> {
        self.selected
    }

    pub fn frame(&mut self, elapsed: f64) {
        let frames = (elapsed * 60.0) as f32;
        self.direction.step(0.6f32.powf(frames));
        self.direction.target = self.direction.target * 0.76f32.powf(frames);
    }

    pub fn moved(&mut self, finger: Vec2) {
        self.direction.target += finger - self.finger;
        self.finger = finger;
        self.select(finger);
    }

    fn select(&mut self, finger: Vec2) {
        let direction = self.direction.value;
        if self.key_width * 2.6 < (self.x - finger.x).abs() || direction.y.abs() * 1.5 < direction.x.abs() {
            self.x = finger.x;
        }
        let at = vec2(self.x, finger.y - self.row_height); // the choices are above the finger
        let distance = |c: &Choice| at.distance(vec2(clamp(at.x, c.left, c.right), c.center.y));
        let nearest = self.choices.iter().map(distance).enumerate().reduce(|a, b| if b.1 < a.1 { b } else { a });
        self.selected = nearest.map(|(i, _)| i).filter(|_| self.key.y >= at.y);
    }
}
