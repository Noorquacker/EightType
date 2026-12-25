//! A keyboard on a screen: everything of the engine behind one door, with positions in pixels. What the app uses, through
//! [`crate::jni`].

use crate::accents::{Chooser, accents};
use crate::composer::Composer;
use crate::dictionary::Dictionary;
use crate::gestures::{BackspaceAction, BackspaceKey, CursorDrag, CursorStep};
use crate::keys::{Geometry, KeyShape, Layout};
use crate::math::{Vec2, vec2};
use crate::spacing::Spacing;

pub struct Keyboard {
    pub composer: Composer,
    pub spacing: Spacing,
    layout: Layout,
    /// The ones in the word list are offered first.
    accents: Vec<char>,
    backspace: Option<BackspaceKey>,
    cursor: Option<CursorDrag>,
    chooser: Option<Chooser>,
    last_frame: f64,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Touch {
    Down,
    Move,
    Up,
    Cancel,
}

impl Keyboard {
    pub fn new(words: &str) -> Keyboard {
        let dictionary = Dictionary::parse(words);
        Keyboard {
            accents: dictionary.accented_letters(),
            composer: Composer::new(Geometry::default(), dictionary),
            spacing: Spacing::default(),
            layout: Layout::default(),
            backspace: None,
            cursor: None,
            chooser: None,
            last_frame: 0.0,
        }
    }

    pub fn set_layout(&mut self, keys: &[KeyShape], width: f32) {
        self.layout = Layout::new(keys, width);
        self.composer.engine.set_keyboard(self.layout.geometry.clone());
    }

    pub fn touch(&mut self, action: Touch, pointer: i32, pos: Vec2, time: f64) {
        let engine = &mut self.composer.engine;
        let pos = self.layout.from_screen(pos);
        match action {
            Touch::Down => {
                if !engine.is_touching() {
                    self.last_frame = time;
                }
                engine.down(pointer, pos, time);
            }
            Touch::Move => engine.moved(pointer, pos, time),
            Touch::Up => engine.up(pointer, pos, time),
            Touch::Cancel => engine.cancel(pointer),
        }
    }

    pub fn frame(&mut self, time: f64) {
        self.composer.update(time);
        let elapsed = time - self.last_frame;
        if self.composer.engine.is_touching() && elapsed > 0.0 {
            self.composer.engine.frame(time, elapsed);
            if let Some(c) = &mut self.chooser {
                c.frame(elapsed);
            }
            self.last_frame = time;
        }
    }

    pub fn starts_new_word(&self, pos: Vec2, time: f64) -> bool {
        self.composer.engine.starts_new_word(self.layout.from_screen(pos), time)
    }

    pub fn first_word_done(&mut self, pos: Vec2, time: f64) -> bool {
        self.composer.first_word_done(self.layout.from_screen(pos), time)
    }

    // A long press

    /// What the held key may stand for. Nothing if the finger is on no key.
    pub fn start_choices(&mut self, pointer: i32, letter: char, symbols: &str) -> Vec<char> {
        let engine = &self.composer.engine;
        let keyboard = engine.keyboard();
        self.chooser = engine.touch(pointer).and_then(|touch| {
            let key = &keyboard.keys[keyboard.find_key(touch.down_pos())?];
            Some(Chooser::new(keyboard, key, letter, &accents(letter, &self.accents), symbols, touch.down_pos()))
        });
        self.chooser.iter().flat_map(|c| c.choices()).map(|c| c.letter).collect()
    }

    /// The top left and bottom right of each
    pub fn choice_bounds(&self) -> impl Iterator<Item = (Vec2, Vec2)> {
        let half = self.layout.geometry.row_height * 0.5;
        let corner = move |x: f32, y: f32| self.layout.to_screen(vec2(x, y));
        self.chooser.iter().flat_map(|c| c.choices()).map(move |c| (corner(c.left, c.center.y - half), corner(c.right, c.center.y + half)))
    }

    /// Which one the finger selects now
    pub fn move_choice(&mut self, pos: Vec2) -> Option<usize> {
        let c = self.chooser.as_mut()?;
        c.moved(self.layout.from_screen(pos));
        c.selected()
    }

    /// Gives what is not part of a word, for the text.
    pub fn finish_choice(&mut self, pointer: i32, time: f64) -> Option<char> {
        let chosen = self.chooser.take().and_then(|c| Some(c.choices()[c.selected()?].letter));
        let Some(letter) = chosen else {
            self.composer.engine.cancel(pointer);
            return None;
        };
        (!self.composer.engine.choose(pointer, letter, time)).then_some(letter)
    }

    // Keys that are dragged

    /// `key_width` only matters for [`Touch::Down`].
    pub fn backspace(&mut self, action: Touch, pos: Vec2, key_width: f32) -> Vec<BackspaceAction> {
        let mut out = Vec::new();
        let mut act = |a| out.push(a);
        match action {
            Touch::Down => self.backspace = Some(BackspaceKey::new(pos, key_width)),
            Touch::Move => self.backspace.iter_mut().for_each(|b| b.moved(pos, &mut act)),
            Touch::Up => self.backspace.take().into_iter().for_each(|b| b.up(&mut act)),
            Touch::Cancel => self.backspace = None,
        }
        out
    }

    pub fn backspace_frame(&mut self, elapsed: f64) -> Vec<BackspaceAction> {
        let mut out = Vec::new();
        self.backspace.iter_mut().for_each(|b| b.frame(elapsed, &mut |a| out.push(a)));
        out
    }

    pub fn start_cursor(&mut self, pos: Vec2, key_width: f32, key_height: f32) {
        self.cursor = Some(CursorDrag::new(pos, key_width, key_height));
    }

    pub fn move_cursor(&mut self, pos: Vec2) -> Vec<CursorStep> {
        let mut out = Vec::new();
        self.cursor.iter_mut().for_each(|c| c.moved(pos, &mut |s| out.push(s)));
        out
    }
}
