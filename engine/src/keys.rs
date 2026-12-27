//! Letters as the dictionary and the coverage tables see them, and where the keys are.

use crate::math::{Vec2, vec2};

/// Stands for everything that a swipe cannot spell: apostrophes, digits, punctuation.
pub const WILDCARD: u8 = b'&';

/// Which letter stands for a character in the dictionary: base letters, and letters of their own for sharp s and the like. Other
/// alphabets use a to z too, in the order of the characters. `&` where there is none.
const LETTER_RANGES: [(char, &[u8]); 8] = [
    ('\u{c0}', b"aaaaaa\"ceeeeiiiiAnooooo&ouuuuy#!aaaaaa\"ceeeeiiiiAnooooo&ouuuuy#yaaaaaaccccccccddddeeeeeeeeeegggggggghhhhiiiiiiiiii%%jjkkkllllllllllnnnnnn&nnoooooo((rrrrrrssssssssttttttuuuuuuuuuuuuwwyyyzzzzzz&b&bbbb&cc&&ddde&&ff&&h&&kkll&&n&oo&&pp&ss&sttt&uu&&yyzz"),
    ('\u{1cd}', b"aaiioouuuuuuuuuueaaaa\"\"ggggkkoooo&&j&&&ggh&nnaa\"\"ooaaaaeeeeiiiioooorrrruuuusstt&&hhnd&&zzaaeeooooooooyylntj&&&ccl&sz&&b&&eejjqqrryy"),
    ('\u{410}', b"abcdefghijklmnopqrstuvwxyz!\"!#$%abcdefghijklmnopqrstuvwxyz!\"!#$%&f&&#&\"\""),
    ('\u{491}', b"d"),
    ('\u{5d0}', b"abcdefghijklmnopqrstuvwxyz!"),
    ('\u{1100}', b"3&21&0ZY&X&WV&UTSRQ"),
    ('\u{1161}', b"PON&MLK&J&&&IH&&&GF&E"),
    ('\u{1ea1}', b"a&a&a&a&a&a&a&a&a&a&a&a&e&e&e&e&e&e&e&e&i&i&o&o&o&o&o&o&o&o&o&o&o&o&u&u&u&u&u&u&u&y&y&y&y"),
];

/// How the dictionary spells a character.
pub fn dictionary_letter(c: char) -> u8 {
    if c.is_ascii_alphabetic() {
        return c.to_ascii_lowercase() as u8;
    }
    let find = |&(first, letters): &(char, &[u8])| letters.get((c as usize).checked_sub(first as usize)?).copied();
    LETTER_RANGES.iter().find_map(find).unwrap_or(WILDCARD)
}

pub const AREAS: usize = 64;

/// The place of a letter in the coverage tables; none for the wildcard.
pub fn key_area(letter: u8) -> Option<usize> {
    let area = match letter {
        b'a'..=b'z' => letter - b'a',
        WILDCARD => return None,
        b'!'..=b'(' => letter - 7,
        b'A'..=b'Z' => letter - 0x1f,
        _ => letter + 0xc,
    };
    ((area as usize) < AREAS).then_some(area as usize)
}

#[derive(Clone, Debug, Default)]
pub struct Key {
    pub center: Vec2,
    /// A finger on the key stays on it up to here.
    pub left: i32,
    pub right: i32,
    /// The same for a finger that comes from elsewhere.
    pub find_left: i32,
    pub find_right: i32,
    pub top: i32,
    pub bottom: i32,
    /// As the dictionary spells it; a space for the space bar, 0 if it is not for swiping.
    pub letter: u8,
    /// The accented letter that has this key for itself, or 0.
    pub accent: u32,
}

#[derive(Clone, Copy, Debug)]
pub struct Row {
    pub top: i32,
    pub bottom: i32,
    pub left: i32,
    pub right: i32,
}

/// The engine's tuning has absolute distances and speeds in it, for rows that are 54 units high. [`Layout::new`] takes care of that.
#[derive(Clone, Debug)]
pub struct Geometry {
    /// The key size used for coverage.
    pub unit: f32,
    pub hybrid_unit: f32,
    pub key_width: f32,
    pub row_height: f32,
    pub top: i32,
    pub bottom: i32,
    pub rows: Vec<Row>,
    pub keys: Vec<Key>,
    pub width: i32,
    /// Points below count as on the lowest row.
    pub height: i32,
    pub screen_scale: f32,
    pub x_forgiveness: f32,
}

impl Default for Geometry {
    fn default() -> Geometry {
        Geometry {
            unit: 1.0,
            hybrid_unit: 1.0,
            key_width: 1.0,
            row_height: 1.0,
            top: 0,
            bottom: 0,
            rows: Vec::new(),
            keys: Vec::new(),
            width: 0,
            height: 0,
            screen_scale: 1.0,
            x_forgiveness: 1.3,
        }
    }
}

fn scaled(d: Vec2, unit: f32) -> f32 {
    vec2(d.x / unit, d.y / unit).length()
}

impl Geometry {
    pub const ROW_HEIGHT: f32 = 54.0;

    pub fn unit_distance(&self, a: Vec2, b: Vec2) -> f32 {
        scaled(b - a, self.unit)
    }

    pub fn hybrid_distance(&self, a: Vec2, b: Vec2) -> f32 {
        scaled(b - a, self.hybrid_unit)
    }

    pub fn space_bar(&self) -> Option<&Key> {
        self.keys.iter().find(|k| k.letter == b' ')
    }

    /// The key at a place, by its index.
    pub fn find_key(&self, at: Vec2) -> Option<usize> {
        let p = vec2(at.x as i32 as f32, (at.y as i32).min(self.height - 1) as f32);
        let mut best = None;
        let mut least = 4999.0;
        for (i, k) in self.keys.iter().enumerate() {
            if p.x < k.find_left as f32 || p.x > k.find_right as f32 || p.y < k.top as f32 || p.y > k.bottom as f32 {
                continue;
            }
            let d = p.distance(k.center);
            if d < least {
                least = d;
                best = Some(i);
            }
        }
        best
    }

    /// Pulls a point that overshot the letters back onto the nearest row.
    pub fn clamp(&self, mut p: Vec2) -> Vec2 {
        if self.bottom < self.top {
            return p;
        }
        let limit = |v: f32, low: i32, high: i32| if v < low as f32 { low as f32 } else { crate::math::min(v, high as f32) };
        p.y = limit(p.y, self.top, self.bottom);
        if let Some(row) = self.rows.iter().find(|r| r.top <= p.y as i32 && (p.y as i32) < r.bottom) {
            p.x = limit(p.x, row.left, row.right);
        }
        p
    }
}

/// A key on the screen.
#[derive(Clone, Copy, Debug)]
pub struct KeyShape {
    /// A space for the space bar, 0 for keys that have nothing to do with words.
    pub letter: char,
    pub left: f32,
    pub top: f32,
    pub right: f32,
    pub bottom: f32,
}

impl KeyShape {
    fn is_letter(&self) -> bool {
        !matches!(self.letter, '\0' | ' ')
    }
}

#[derive(Clone, Debug)]
pub struct Layout {
    pub geometry: Geometry,
    scale: Vec2,
    /// On the screen.
    origin: Vec2,
}

impl Default for Layout {
    fn default() -> Layout {
        Layout { geometry: Geometry::default(), scale: vec2(1.0, 1.0), origin: Vec2::default() }
    }
}

struct Builder {
    keys: Vec<Key>,
    line: i32,
    x: f32,
}

impl Builder {
    fn add(&mut self, left: f32, right: f32, letter: char) -> &mut Key {
        let row = Geometry::ROW_HEIGHT;
        let mut k = Key {
            left: left as i32,
            right: right as i32,
            find_left: left as i32,
            find_right: right as i32,
            top: (self.line as f32 * row) as i32,
            bottom: ((self.line + 1) as f32 * row) as i32,
            letter: if matches!(letter, '\0' | ' ') { letter as u8 } else { dictionary_letter(letter) },
            ..Key::default()
        };
        k.center = vec2((k.left + k.right) as f32 / 2.0, (k.top + k.bottom) as f32 / 2.0);
        if letter as u32 >= 0x80 && k.letter != WILDCARD {
            k.accent = letter as u32;
        }
        self.x = right;
        self.keys.push(k);
        self.keys.last_mut().expect("it was just added")
    }
}

impl Layout {
    /// From where the keys are on the screen. Rows have to be of the same height.
    pub fn new(shapes: &[KeyShape], width: f32) -> Layout {
        // The size of the usual letter key
        let median = |size: fn(&KeyShape) -> f32| {
            let mut all: Vec<f32> = shapes.iter().filter(|k| k.is_letter()).map(size).collect();
            all.sort_by(f32::total_cmp);
            all.get(all.len() / 2).copied()
        };
        let (Some(usual_width), Some(usual_height)) = (median(|k| k.right - k.left), median(|k| k.bottom - k.top)) else {
            return Layout::default();
        };
        let first_top = shapes.iter().filter(|k| k.is_letter()).map(|k| k.top).fold(f32::INFINITY, f32::min);

        let row = Geometry::ROW_HEIGHT;
        let key = row;
        // Keys count as square whatever their shape: the engine is tuned for that, and gets more words right.
        let scale = vec2(key / usual_width, row / usual_height);
        let origin = vec2(0.0, first_top - row / scale.y); // there is one more row above the letters
        let width = (width * scale.x) as i32;

        let mut b = Builder { keys: Vec::new(), line: 0, x: 0.0 };
        // Swiping up to a number stands for anything that is not a letter. Fingers do not get stuck there.
        let mut at = key;
        while at + key < width as f32 {
            let k = b.add(at, at + key, WILDCARD as char);
            k.top = -10;
            k.center.y = 22.0;
            k.find_right = k.find_left - 1;
            at += key;
        }

        // Rows from the top, keys from the left
        let line_of = |k: &KeyShape| ((k.top - origin.y) * scale.y / row).round() as i32;
        let mut keys = shapes.to_vec();
        keys.sort_by(|a, b| line_of(a).cmp(&line_of(b)).then(a.left.total_cmp(&b.left)));
        const OVERSHOOT: i32 = 60;
        let (mut first_letters, mut last_letters) = (0, 0);
        for keys in keys.chunk_by(|a, b| line_of(a) == line_of(b)) {
            b.line = line_of(&keys[0]);
            if b.line < 1 {
                continue;
            }
            let first = keys.iter().position(KeyShape::is_letter);
            let mut before: Option<usize> = None;
            if first.is_some() {
                if first_letters == 0 {
                    first_letters = b.line;
                }
                last_letters = b.line;
            }
            for (i, k) in keys.iter().enumerate() {
                // Swipes miss the outer letters easily. The shift key is as good as the letter next to it.
                let letter = first.filter(|&first| i < first).map_or(k.letter, |first| keys[first].letter);
                let added = b.add(k.left * scale.x, k.right * scale.x, letter);
                if i == 0 && first == Some(0) {
                    added.find_left -= OVERSHOOT;
                }
                // What is in the middle of a split keyboard belongs to the keys next to it.
                let (left, now) = (added.left, b.keys.len() - 1);
                if let Some(last) = before.replace(now).filter(|&last| left - b.keys[last].right > 2) {
                    let middle = (b.keys[last].right + left) / 2;
                    b.keys[last].find_right = middle;
                    b.keys[now].find_left = middle;
                }
                if first.is_none() || i + 1 != keys.len() || !k.is_letter() {
                    continue;
                }
                // Right of the last letter is room for an apostrophe.
                if width as f32 - b.x > key * 0.5 {
                    b.add(b.x, b.x + key * 0.5, WILDCARD as char);
                } else if let Some(last) = b.keys.last_mut() {
                    last.find_right += OVERSHOOT;
                }
            }
        }
        let lines = b.line.max(last_letters + 1);

        // Coverage is measured between the centers of the outer letters.
        let rows = (0..=lines).map(|i| {
            let top = (i as f32 * row) as i32;
            let mut centers = b.keys.iter().filter(|k| k.top == top && !matches!(k.letter, 0 | b' ')).map(|k| k.center.x as i32);
            let left = centers.next();
            let right = centers.next_back().or(left);
            Row { top, bottom: ((i + 1) as f32 * row) as i32, left: left.unwrap_or(0), right: right.unwrap_or(-10) }
        });
        let geometry = Geometry {
            unit: key,
            hybrid_unit: (key + row) / 2.0,
            key_width: key,
            row_height: row,
            top: (row * (first_letters as f32 + 0.5)) as i32,
            bottom: (row * (last_letters as f32 + 0.5)) as i32,
            rows: rows.collect(),
            width,
            height: (lines + 1) * row as i32,
            screen_scale: 1.0 / 1.3,
            x_forgiveness: 1.3,
            keys: b.keys,
        };
        Layout { geometry, scale, origin }
    }

    /// Touches have to go through this.
    pub fn from_screen(&self, p: Vec2) -> Vec2 {
        vec2((p.x - self.origin.x) * self.scale.x, (p.y - self.origin.y) * self.scale.y)
    }

    pub fn to_screen(&self, p: Vec2) -> Vec2 {
        vec2(p.x / self.scale.x + self.origin.x, p.y / self.scale.y + self.origin.y)
    }
}

/// An English layout. Letters are at y = 81, 135 and 189, the space bar at 243.
pub fn qwerty(width: i32) -> Geometry {
    let width = width as f32;
    let (key, row) = (width / 10.0, Geometry::ROW_HEIGHT);
    let mut keys = Vec::new();
    let mut add_row = |mut x: f32, line: f32, row_keys: &mut dyn Iterator<Item = (f32, char)>| {
        let y = row * line;
        for (widths, letter) in row_keys {
            keys.push(KeyShape { letter, left: x, top: y, right: x + widths * key, bottom: y + row });
            x += widths * key;
        }
    };
    let letters = |row: &'static str| row.chars().map(|c| (1.0, c));
    add_row(0.0, 1.0, &mut letters("qwertyuiop"));
    add_row(width * 21.0 / 540.0, 2.0, &mut letters("asdfghjkl"));
    add_row(0.0, 3.0, &mut [(1.5, '\0')].into_iter().chain(letters("zxcvbnm")).chain([(1.5, '\0')]));
    add_row(0.0, 4.0, &mut [(1.5, '\0'), (1.0, '\0'), (5.0, ' '), (1.0, '\0'), (1.5, '\0')].into_iter());
    Layout::new(&keys, width).geometry
}
