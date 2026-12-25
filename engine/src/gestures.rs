//! Keys that are dragged: backspace, and the space bar to move the cursor.

use crate::math::Vec2;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum BackspaceAction {
    DeleteWord,
    DeleteLetter,
    Restore,
}

/// The backspace key as a gesture:
/// - a tap deletes a word, or takes back the last strokes of the one being typed
/// - holding it deletes word after word, faster and faster
/// - dragging to the left deletes letters, for each half of a key's width; to the right brings them back
/// - dragging up as well makes these whole words, down again letters
#[derive(Clone, Debug)]
pub struct BackspaceKey {
    half_key: f32,
    start: Vec2,
    last: Vec2,
    direction: Vec2,
    dragged: bool,
    acted: bool,
    whole_words: bool,
    /// Half keys to the left that are not used up
    way: f32,
    /// Recent movement upwards
    climb: f32,
    held: f64,
    repeats: u32,
}

impl BackspaceKey {
    /// It is pressed.
    pub fn new(pos: Vec2, key_width: f32) -> BackspaceKey {
        BackspaceKey {
            half_key: key_width * 0.5,
            start: pos,
            last: pos,
            direction: Vec2::default(),
            dragged: false,
            acted: false,
            whole_words: false,
            way: 0.0,
            climb: 0.0,
            held: 0.0,
            repeats: 0,
        }
    }

    pub fn moved(&mut self, pos: Vec2, act: &mut impl FnMut(BackspaceAction)) {
        let d = pos - self.last;
        self.last = pos;
        self.dragged |= pos.distance(self.start) > self.half_key * 0.5; // so held no longer
        self.direction = self.direction * 0.7 + d * 0.3;
        self.way -= d.x / self.half_key;
        if self.direction.x.abs() < self.direction.y.abs() {
            self.way *= 0.8; // going up is not going left
            self.climb += -d.y / self.half_key * 2.7;
        } else {
            self.climb *= 0.7;
        }
        if self.climb.abs() > 1.0 {
            self.whole_words = self.climb > 0.0;
            self.climb = 0.0;
        }
        while self.way < -1.0 {
            self.way += 1.0;
            act(BackspaceAction::Restore);
        }
        while self.way > 1.0 {
            self.way -= 1.0;
            act(if self.whole_words { BackspaceAction::DeleteWord } else { BackspaceAction::DeleteLetter });
            self.acted = true;
        }
    }

    /// The finger is lifted.
    pub fn up(self, act: &mut impl FnMut(BackspaceAction)) {
        if !self.acted && !self.dragged {
            act(BackspaceAction::DeleteWord);
        }
    }

    pub fn frame(&mut self, elapsed: f64, act: &mut impl FnMut(BackspaceAction)) {
        if self.dragged {
            return;
        }
        let speed = match self.repeats {
            0 => 1.0,
            1..=2 => 2.0,
            _ => 4.0,
        };
        self.held += elapsed * 2.0 * speed;
        if self.held > 1.0 {
            self.held -= 1.0;
            self.repeats += 1;
            act(BackspaceAction::DeleteWord);
            self.acted = true;
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum CursorStep {
    Left,
    Right,
    Up,
    Down,
}

#[derive(Clone, Debug)]
pub struct CursorDrag {
    last: Vec2,
    direction: Vec2,
    /// Ways for one step
    letter: f32,
    line: f32,
    /// Steps not done yet
    across: f32,
    down: f32,
}

impl CursorDrag {
    /// With the size of a letter's key
    pub fn new(start: Vec2, key_width: f32, key_height: f32) -> CursorDrag {
        CursorDrag { last: start, direction: Vec2::default(), letter: key_width * 0.2, line: key_height * 0.5, across: 0.0, down: 0.0 }
    }

    pub fn moved(&mut self, pos: Vec2, act: &mut impl FnMut(CursorStep)) {
        let d = pos - self.last;
        self.last = pos;
        self.direction = self.direction * 0.7 + d * 0.3;
        // One direction at a time; what is left of the other one fades.
        if self.direction.x.abs() > self.direction.y.abs() {
            self.across += d.x / self.letter;
            self.down *= 0.97;
        } else {
            self.down += d.y / self.line;
            self.across *= 0.97;
        }
        for (way, back, forth) in
            [(&mut self.across, CursorStep::Left, CursorStep::Right), (&mut self.down, CursorStep::Up, CursorStep::Down)]
        {
            while *way < -1.0 {
                *way += 1.0;
                act(back);
            }
            while *way > 1.0 {
                *way -= 1.0;
                act(forth);
            }
        }
    }
}
