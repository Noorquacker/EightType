//! The engine with everything around it that learns: suggestions for the word being typed, in its context.
//!
//! Times are in seconds, from one clock that goes on between sessions. The engine's touches have to use it too.

use std::collections::BTreeMap;

use crate::completion::{Completion, RecentWords};
use crate::context::{CorrectionMemory, Expectations, Phrase, PhraseHistory, ends_sentence, tokens};
use crate::dictionary::{Dictionary, Word};
use crate::engine::Engine;
use crate::keys::Geometry;
use crate::learning::{ChangedWord, Misreadings, WordLearner};
use crate::math::{Vec2, min};
use crate::search::Split;
use crate::stroke::{Stroke, flag};
use crate::text::{Shift, as_word, curly, is_ending, standard, starts_sentence, straight, to_lower, written};
use crate::tuning;
use crate::typed::{SURELY_TYPED, TypedText};

/// A correction may be taken back for so long.
const RETHINK: f64 = 7.0;
/// A word typed instead of a deleted one is a correction for so long.
const RETYPE: f64 = 13.0;
/// After such a pause the words before do not matter.
const OUT_OF_CONTEXT: f32 = 4.0;
/// Of words that can still be changed
const CHOICES: usize = 100;

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Suggestion {
    /// As it is to be written; may be two words
    pub text: String,
    pub score: f32,
    /// The letters that were tapped
    pub literal: bool,
    split: Option<Split>,
}

#[derive(Clone, Debug)]
pub struct ComposerOptions {
    /// At the start of sentences
    pub auto_capitals: bool,
    /// He’ll
    pub curly_quotes: bool,
}

impl Default for ComposerOptions {
    fn default() -> ComposerOptions {
        ComposerOptions { auto_capitals: true, curly_quotes: true }
    }
}

/// What the user says about a word
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Rating {
    Learn,
    Up,
    Down,
    Favorite,
    Never,
}

#[derive(Clone, Debug, Default)]
struct Committed {
    tokens: Vec<String>,
    /// The chosen one first
    suggestions: Vec<Suggestion>,
    time: f64,
    before: WordsBefore,
    /// It was there already, so there is nothing to learn from it.
    found: bool,
}

/// The words of the sentence before one
#[derive(Clone, Debug, Default)]
struct WordsBefore {
    last: Option<String>,
    before_that: Option<String>,
}

#[derive(Clone, Debug)]
struct Correction {
    before_that: Option<String>,
    before: String,
    from: String,
    to: String,
    time: f64,
}

pub struct Composer {
    pub options: ComposerOptions,
    dictionary: Dictionary,
    pub engine: Engine,
    learner: WordLearner,
    corrections: CorrectionMemory,
    history: PhraseHistory,
    recent: RecentWords,
    misreadings: Misreadings,
    expected: Expectations,

    /// Tokens of the paragraph up to the last word
    before: Vec<String>,
    /// It starts with the first of them.
    whole: bool,
    /// Can still be changed
    last: Option<Committed>,
    /// For the words before it, without tokens
    choices: Vec<Committed>,
    last_time: f64,
    sentence_start: bool,
    shift: Option<Shift>,
    deleted: Option<Committed>,
    waiting: Vec<Correction>,
    /// The first of several words, see [`Composer::settle_word`]
    settled: Option<String>,
    /// See [`Composer::similar`]
    similar: BTreeMap<String, Vec<Suggestion>>,
}

fn same_word(a: &str, b: &str) -> bool {
    standard(a) == standard(b)
}

/// The ones that are not there yet
fn add_others(all: &mut Vec<Suggestion>, others: impl IntoIterator<Item = Suggestion>) {
    for s in others {
        if all.iter().all(|o| !same_word(&o.text, &s.text)) {
            all.push(s);
        }
    }
}

/// The same word with other capitals stays among them, so that it can be taken back.
fn put_first(all: &mut Vec<Suggestion>, text: &str) {
    match all.iter().position(|s| straight(&s.text) == straight(text)) {
        Some(chosen) => all[..=chosen].rotate_right(1),
        None => all.insert(0, Suggestion { text: text.to_owned(), ..Suggestion::default() }),
    }
}

/// Who hesitates on the way through a word means it, and context counts less.
fn eagerness(strokes: &[Stroke]) -> f32 {
    let between = || strokes.iter().flat_map(|s| &s.points).filter(|p| !p.has(flag::FIRST | flag::LAST));
    let eager = if between().any(|p| p.dwell > 0.11) { 0.5 } else { 1.0 };
    let slow_downs = between().filter(|p| p.has(flag::PACE_CHANGE) && p.turn_angle < 30.0).count();
    if slow_downs > 0 { eager * tuning::HESITATION.at(slow_downs as f32) } else { eager }
}

impl Composer {
    pub fn new(keyboard: Geometry, dictionary: Dictionary) -> Composer {
        Composer {
            options: ComposerOptions::default(),
            dictionary,
            engine: Engine::new(keyboard),
            learner: WordLearner::default(),
            corrections: CorrectionMemory::default(),
            history: PhraseHistory::default(),
            recent: RecentWords::default(),
            misreadings: Misreadings::default(),
            expected: Expectations::default(),
            before: Vec::new(),
            whole: true,
            last: None,
            choices: Vec::new(),
            last_time: -1e9,
            sentence_start: true,
            shift: None,
            deleted: None,
            waiting: Vec::new(),
            settled: None,
            similar: BTreeMap::new(),
        }
    }

    pub fn dictionary(&self) -> &Dictionary {
        &self.dictionary
    }

    /// The text in front of the cursor, one paragraph at most. Not needed after commit() and delete_last()
    pub fn set_text_before(&mut self, text: &str, now: f64) {
        self.settle();
        self.sentence_start = starts_sentence(text);
        self.shift = None;
        let line = text.rsplit_once('\n').map(|(_, line)| line);
        self.whole = line.is_some() || text.len() < 50;
        self.before = tokens(&standard(line.unwrap_or(text)));
        self.last_time = now;
        self.deleted = None;
        self.expect();
    }

    fn expect(&mut self) {
        let last = self.last.iter().flat_map(|l| &l.tokens);
        let before: Vec<String> = self.before.iter().chain(last).cloned().collect();
        self.expected = Expectations::new(&self.history, &before, self.whole);
        self.engine.options.expected_words = self.expected.words();
    }

    /// The last word will not be changed any more.
    fn settle(&mut self) {
        let Some(mut last) = self.last.take() else { return };
        for t in std::mem::take(&mut last.tokens) {
            self.history.add(&t);
            self.before.push(t);
        }
        self.add_choice(last);
    }

    fn add_choice(&mut self, c: Committed) {
        if self.choices.len() == CHOICES {
            self.choices.remove(0);
        }
        self.choices.push(c);
    }

    fn words_before(&self) -> WordsBefore {
        let last = self.last.iter().flat_map(|l| l.tokens.iter().rev());
        let mut words = last.chain(self.before.iter().rev()).take_while(|t| !ends_sentence(t)).cloned();
        WordsBefore { last: words.next(), before_that: words.next() }
    }

    /// Capital letters for the word being typed. The user's choice lasts until the next commit(), or on with [`Shift::Lock`].
    pub fn shift(&self) -> Shift {
        let auto = if self.options.auto_capitals && self.sentence_start { Shift::Next } else { Shift::None };
        self.shift.unwrap_or(auto)
    }

    pub fn set_shift(&mut self, shift: Shift) {
        self.shift = Some(shift);
    }

    /// The words of the dictionary with the capitals they need
    fn display(&self, text: &str, shift: Shift) -> String {
        let word = |(i, word): (usize, &str)| {
            let shift = if i > 0 && shift == Shift::Next { Shift::None } else { shift };
            self.dictionary.find(word).map_or_else(|| written(&Word::new(word, 0), shift), |known| written(known, shift))
        };
        let out = text.split_terminator(' ').enumerate().map(word).collect::<Vec<_>>().join(" ");
        if self.options.curly_quotes { curly(&out) } else { out }
    }

    /// Longer words that begin with what was typed, best first
    pub fn completions(&mut self, most: usize, now: f64) -> Vec<Completion> {
        let mut out = self.engine.completions(&self.dictionary, &self.recent, most, now);
        for c in &mut out {
            c.text = self.display(&c.text, self.shift());
        }
        out
    }

    /// Phrases that may come next, before anything is typed
    pub fn next_phrases(&self) -> Vec<Phrase> {
        let mut out = self.expected.phrases();
        for p in &mut out {
            for (i, w) in p.words.iter_mut().enumerate() {
                *w = self.display(w, if i == 0 { self.shift() } else { Shift::None });
            }
        }
        out
    }

    fn context_factor(&self, text: &str, before: &WordsBefore, haste: f32, strength: f32) -> f32 {
        let (word, second) = match text.split_once(' ') {
            Some((word, second)) => (word, Some(second)),
            None => (text, None),
        };
        let last = before.last.as_deref();
        // Of two words the second one follows the first.
        let (before_that, previous) = if second.is_some() { (last, Some(word)) } else { (before.before_that.as_deref(), last) };
        let pair = previous.map_or(1.0, |previous| self.corrections.factor(before_that, previous, second.unwrap_or(word)).powf(haste));
        let phrase = if last.is_some() { self.expected.factor(word, second) } else { 1.0 };
        pair.powf(strength * 0.6) * phrase.powf(strength * 0.34)
    }

    /// With pauses, before a touch that does not start a new word: whether it is the third one, as suggestions() already begins with
    /// two. If so, only the strokes of the first are left until it is committed; take the suggestions again before and after that.
    pub fn first_word_done(&mut self, pos: Vec2, time: f64) -> bool {
        let e = &self.engine;
        if !e.options.breaks.at_pauses || e.is_touching() || e.strokes().len() < 2 || !e.paused(pos, time) {
            return false;
        }
        let best = self.suggestions(1, time);
        let Some(split) = best.first().filter(|s| s.text.contains(' ')).and_then(|s| s.split) else { return false };
        self.engine.split(split);
        true
    }

    /// In conventional mode, when suggestions() begins with several words: leaves only the strokes of the first one, which is to be
    /// committed then. The others come back after that. False if there is nothing to do. Without `all`, only words before the last
    /// swipe are done, as the taps after it may still turn out to be something else.
    pub fn settle_word(&mut self, all: bool, now: f64) -> bool {
        if !self.engine.options.breaks.conventional {
            return false;
        }
        let best = self.suggestions(1, now);
        let Some(best) = best.first() else { return false };
        let (Some(split), Some((first, _))) = (best.split, best.text.split_once(' ')) else { return false };
        if !all && !self.engine.swipes_from(split.second_from) {
            return false;
        }
        self.settled = Some(first.to_owned());
        self.engine.split(split);
        true
    }

    /// Takes back the last strokes of the word being typed; false if there is none. Who corrects letters means them, so tapped text
    /// comes first from then on, and context does not count.
    pub fn undo(&mut self) -> bool {
        self.engine.undo()
    }

    /// Best first
    pub fn suggestions(&mut self, most: usize, now: f64) -> Vec<Suggestion> {
        if self.engine.strokes().is_empty() {
            return Vec::new();
        }
        let count = self.engine.sensible_strokes(&self.dictionary);
        let candidates = self.engine.candidates_of(&self.dictionary, most.max(10), count);
        let strokes = self.engine.strokes();
        let mut out: Vec<Suggestion> = Vec::new();
        for c in candidates {
            let mut text = c.text;
            // An ending that was tapped after a pause is one, whatever words look like it.
            if let (Some(split), Some((first, _))) = (c.split, text.split_once(' ')) {
                let second = TypedText::of(&strokes[split.second_from..], self.engine.keyboard());
                if let Some(second) = second.filter(|s| is_ending(&s.text)) {
                    text = format!("{first}{}", second.text);
                }
            }
            if out.iter().all(|s| s.text != text) {
                out.push(Suggestion { text, score: c.score, literal: false, split: c.split });
            }
        }

        // A word that often turned out to be another one, unless it is very common itself
        if let Some((text, score)) = out.first().map(|s| (&s.text, s.score))
            && self.dictionary.find(text).is_some_and(|w| f32::from(w.score) / 255.0 <= 0.7)
        {
            let meant = self.misreadings.meant_by(text);
            out.extend(meant.into_iter().map(|text| Suggestion { text, score: score + 0.01, ..Suggestion::default() }));
        }
        self.add_typed(&mut out, count);
        out.retain(|s| s.score >= 0.01);

        let start = strokes.iter().map(|s| s.start_time).fold(f64::INFINITY, min);
        let pause = (start - self.last_time) as f32;
        if pause <= OUT_OF_CONTEXT && self.engine.undone() == 0 {
            let before = self.words_before();
            let (strength, haste) = (eagerness(strokes), tuning::HASTE.at(pause));
            for s in &mut out {
                s.score *= self.context_factor(&s.text, &before, haste, strength);
            }
        }
        // The word that was just deleted is not what was meant.
        if let Some((word, time)) = self.deleted.as_ref().and_then(|d| Some((&d.suggestions.first()?.text, d.time))) {
            for s in out.iter_mut().filter(|s| same_word(&s.text, word)) {
                s.score *= tuning::JUST_DELETED.at((now - time) as f32);
            }
        }
        out.sort_by(|a, b| b.score.total_cmp(&a.score));

        // Nobody bothers to shift for "I" or "London", so a known word gets its capitals even if it is tapped. What was tapped comes next.
        let mut shown: Vec<Suggestion> = Vec::new();
        for s in out {
            if shown.len() >= most {
                break;
            }
            let text = self.display(&s.text, self.shift());
            let typed = s.literal.then(|| self.as_typed(&s.text)).filter(|t| *t != text);
            let at = shown.iter().position(|o| o.text == text).unwrap_or(shown.len());
            match shown.get_mut(at) {
                Some(twice) => twice.literal |= s.literal,
                None => shown.push(Suggestion { text, ..s.clone() }),
            }
            if let Some(text) = typed.filter(|t| shown.iter().all(|o| o.text != *t)) {
                shown.insert(at + 1, Suggestion { text, ..s });
            }
        }
        if self.engine.options.breaks.conventional && most > 1 {
            self.vary_last_word(&mut shown);
        }
        shown.truncate(most);
        shown
    }

    /// Several words of which the last one is tapped: offers others in its place, after the letters without spaces.
    fn vary_last_word(&mut self, shown: &mut Vec<Suggestion>) {
        let Some(best) = shown.first().cloned() else { return };
        let (Some(split), Some((before, last))) = (best.split, best.text.rsplit_once(' ')) else { return };
        if self.engine.swipes_from(split.second_from) {
            return;
        }
        let at = if shown.get(1).is_some_and(|s| s.literal) { 2 } else { 1 };
        let others = self.similar(last).into_iter().skip(1).map(|o| Suggestion { text: format!("{before} {}", o.text), ..best.clone() });
        shown.splice(at..at, others);
    }

    fn as_typed(&self, text: &str) -> String {
        let out = written(&Word::new(text, 0), self.shift());
        if self.options.curly_quotes { curly(&out) } else { out }
    }

    /// Adds the letters that were tapped. `count`: of the strokes that make sense
    fn add_typed(&self, out: &mut Vec<Suggestion>, count: usize) {
        let strokes = self.engine.strokes();
        let Some(typed) = TypedText::of(strokes, self.engine.keyboard()) else { return };
        let rated_low = self.dictionary.find(&typed.text).is_some_and(|w| f32::from(w.score) / 255.0 < 0.5);
        let ending = typed.text.len() > 1 && typed.text.starts_with('\''); // nobody hits the apostrophe first by mistake
        let usual = typed.score(rated_low, out.first().map_or(0.0, |s| s.score));
        let score = if ending || self.engine.undone() > 0 || count < strokes.len() {
            // The same letters with spaces are what was typed as well.
            if self.engine.options.breaks.conventional
                && let Some(spaced) = out.first_mut().filter(|s| s.split.is_some() && s.score > usual)
                && spaced.text.replace([' ', '\''], "") == typed.text
            {
                spaced.score = SURELY_TYPED + 1.0;
            }
            SURELY_TYPED
        } else {
            usual
        };
        let literal = Suggestion { text: typed.text, score, literal: true, split: None };
        match out.iter_mut().find(|s| s.text == literal.text) {
            None => out.push(literal),
            Some(same) if same.score < literal.score => *same = literal,
            Some(same) => same.literal = true,
        }
    }

    fn correct(&mut self, from: &str, to: &str, before: &WordsBefore, now: f64) {
        if same_word(from, to) {
            return;
        }
        self.learner.corrected(&self.dictionary, &straight(from), &straight(to), now);
        if let Some(last) = &before.last {
            self.waiting.push(Correction {
                before_that: before.before_that.clone(),
                before: last.clone(),
                from: standard(from),
                to: standard(to),
                time: now,
            });
        }
    }

    /// Words that are unknown, or were chosen against the odds
    fn learn(&mut self, text: &str, offered: &[Suggestion], now: f64) {
        let sure = offered.first().is_none_or(|first| first.literal || !same_word(&first.text, text));
        for word in text.split(' ') {
            self.learner.used(&mut self.dictionary, word, sure, now);
        }
        if sure && !text.contains(' ') {
            self.learner.picked(&self.dictionary, text, now);
        }
    }

    /// The user goes on with a suggestion, or with any other text. Clears the engine.
    pub fn commit(&mut self, text: &str, now: f64) {
        let mut offered = self.suggestions(10, now);
        let longer = self.completions(3, now);
        // It was the best one together with the words after it, so it corrects nothing.
        if self.settled.take().is_some_and(|first| first == text) {
            put_first(&mut offered, text);
        }
        // A capital that only starts the sentence is not part of the word. One that the user asked for is.
        let mut plain = straight(text);
        let word = as_word(&plain);
        if self.shift.is_none() && self.shift() == Shift::Next && word.flags == Word::FIRST_CAPITAL {
            plain = word.text;
        }
        self.engine.next_word();
        self.settle();
        let before = self.words_before();
        let deleted = self.deleted.take();
        if let Some(first) = offered.first().filter(|s| !same_word(&s.text, text)) {
            self.correct(&first.text, text, &before, now);
        } else if let Some(old) = deleted.filter(|d| now - d.time < RETYPE) {
            // Deleting a word and typing another one of its suggestions corrects it as well.
            let first = &old.suggestions[0].text;
            if old.suggestions.iter().any(|s| same_word(&s.text, text)) {
                self.correct(first, text, &before, now);
            } else {
                self.misreadings.corrected(standard(first), standard(text), now);
            }
        }
        self.learn(&plain, &offered, now);
        put_first(&mut offered, text);
        add_others(&mut offered, longer.into_iter().map(|c| Suggestion { text: c.text, ..Suggestion::default() }));
        self.set_last(text, offered, now);
        self.recent.used(&standard(text), now);
        if self.dictionary.find(&straight(text)).is_some() {
            self.misreadings.used(standard(text), now);
        }
        self.last_time = now;
        self.sentence_start = false;
        if self.shift != Some(Shift::Lock) {
            self.shift = None;
        }
        self.expect();
    }

    /// The same for a word that was pecked, so that the engine did not hear of it. `text` may be another one.
    pub fn commit_pecked(&mut self, pecked: &str, text: &str, now: f64) {
        let others = self.alternatives(pecked, 0);
        self.commit(text, now);
        if let Some(last) = &mut self.last {
            add_others(&mut last.suggestions, others);
        }
    }

    fn set_last(&mut self, text: &str, suggestions: Vec<Suggestion>, now: f64) {
        let tokens = tokens(&standard(text));
        // Without a word in it, there is nothing to change later.
        self.last = (!tokens.is_empty()).then(|| Committed { tokens, suggestions, time: now, before: self.words_before(), found: false });
    }

    pub fn end_sentence(&mut self, mark: char, now: f64) {
        self.settle();
        let token = mark.to_string();
        if !ends_sentence(&token) {
            return;
        }
        self.sentence_start = true;
        if self.before.last().is_none_or(|t| ends_sentence(t)) {
            return;
        }
        self.history.add(&token);
        self.before.push(token);
        self.last_time = now;
        self.expect();
    }

    /// Takes back what is learned from a word that is deleted or replaced.
    fn unlearn(&mut self, text: &str, now: f64) {
        self.learner.deleted(&self.dictionary, &straight(text), now);
        self.recent.deleted(&standard(text), now);
        self.misreadings.deleted(&standard(text));
    }

    /// The word committed last is deleted again.
    pub fn delete_last(&mut self, now: f64) {
        let Some(mut last) = self.last.take() else { return };
        let text = last.suggestions[0].text.clone();
        self.unlearn(&text, now);
        let text = standard(&text);
        let (learner, dictionary) = (&mut self.learner, &self.dictionary);
        self.waiting.retain(|c| {
            if c.to == text {
                learner.corrected(dictionary, &c.to, &c.from, now); // takes back the other half
            }
            c.to != text
        });
        last.time = now;
        self.deleted = Some(last);
        self.last_time = now;
        self.sentence_start = self.before.last().map_or(self.whole, |t| ends_sentence(t));
        self.expect();
    }

    /// Another suggestion is chosen for the word committed last.
    pub fn replace_last(&mut self, text: &str, now: f64) {
        let Some(last) = self.last.take_if(|l| l.suggestions[0].text != text) else { return };
        let mut offered = last.suggestions;
        self.fill(&mut offered);
        let before = self.words_before();
        self.change(&mut offered, text, &before, now);
        self.set_last(text, offered, now);
        self.expect();
    }

    fn change(&mut self, offered: &mut Vec<Suggestion>, to: &str, before: &WordsBefore, now: f64) {
        let from = offered[0].text.clone();
        self.unlearn(&from, now);
        self.recent.used(&standard(to), now);
        self.correct(&from, to, before, now);
        self.learn(&straight(to), offered, now);
        put_first(offered, to);
    }

    /// Before the last one; `later` as in [`Composer::suggestions_for`].
    fn choice(&self, written: &str, later: usize) -> Option<usize> {
        let later = later.checked_sub(self.is_last(written).into())?;
        let mut same = (0..self.choices.len()).rev().filter(|&i| same_word(&self.choices[i].suggestions[0].text, written));
        same.nth(later)
    }

    fn is_last(&self, written: &str) -> bool {
        self.last.as_ref().is_some_and(|l| same_word(&l.suggestions[0].text, written))
    }

    /// For the word committed last, the chosen one first
    pub fn last_suggestions(&self) -> &[Suggestion] {
        self.last.as_ref().map_or(&[], |l| &l.suggestions)
    }

    /// For a word further back that the cursor is put on: what else it could have been. The word itself comes first; nothing if it
    /// was not typed here lately. `later`: how often the same word comes again after it
    pub fn suggestions_for(&self, written: &str, later: usize) -> &[Suggestion] {
        let last = self.last.as_ref().filter(|_| later == 0 && self.is_last(written));
        last.or_else(|| self.choice(written, later).map(|i| &self.choices[i])).map_or(&[], |c| &c.suggestions)
    }

    /// One of these is chosen. The text around does not change.
    pub fn replace(&mut self, from: &str, to: &str, later: usize, now: f64) {
        if from == to {
            return;
        }
        if later == 0 && self.is_last(from) {
            return self.replace_last(to, now);
        }
        let Some(i) = self.choice(from, later) else {
            let mut suggestions = self.alternatives(from, later);
            put_first(&mut suggestions, to);
            return self.add_choice(Committed { suggestions, found: true, ..Committed::default() });
        };
        let mut c = std::mem::take(&mut self.choices[i]);
        self.fill(&mut c.suggestions);
        if c.found {
            put_first(&mut c.suggestions, to);
        } else {
            self.change(&mut c.suggestions, to, &c.before, now);
        }
        self.choices[i] = c;
    }

    /// What any word could be instead, also one that was not typed here. It comes first itself.
    pub fn alternatives(&mut self, written: &str, later: usize) -> Vec<Suggestion> {
        let mut out = self.suggestions_for(written, later).to_vec();
        if out.is_empty() {
            out.push(Suggestion { text: written.to_owned(), ..Suggestion::default() });
        }
        self.fill(&mut out);
        out
    }

    /// There should be one to show above a word and one below it.
    fn fill(&mut self, all: &mut Vec<Suggestion>) {
        if all.len() < 3 {
            let similar = self.similar(&all[0].text.clone());
            add_others(all, similar);
        }
    }

    /// What somebody could have meant who taps these letters, or if that is hardly anything, the first ones
    fn similar(&mut self, written: &str) -> Vec<Suggestion> {
        const REMEMBERED: usize = 200;
        /// Of the score of the best one
        const FAR_FETCHED: f32 = 0.5;
        if let Some(known) = self.similar.get(written) {
            return known.clone();
        }
        let capital = |c: char| to_lower(c) != c;
        let shift = match written.chars().next() {
            Some(first) if !capital(first) => Shift::None,
            Some(_) if written.chars().nth(1).is_some() && written.chars().all(capital) => Shift::Lock,
            _ => Shift::Next,
        };
        let unfinished = self.dictionary.find(&straight(written)).is_none();
        let mut letters: Vec<char> = straight(written).chars().filter(|&c| c != '\'').collect();
        let mut out = vec![Suggestion { text: written.to_owned(), ..Suggestion::default() }];
        let mut taps = Engine::new(self.engine.keyboard().clone());
        while out.len() < 3 && taps.tap_word(&letters) {
            let words = taps.candidates(&self.dictionary, 5);
            let best = words.first().map_or(0.0, |w| w.score);
            let near = words.into_iter().filter(|w| w.score >= best * FAR_FETCHED).map(|w| w.text);
            let mut all: Vec<String> = near.collect();
            let count = all.len();
            all.extend(taps.completions(&self.dictionary, &self.recent, 3, self.last_time).into_iter().map(|c| c.text));
            if unfinished {
                all.rotate_left(count);
            }
            add_others(&mut out, all.into_iter().map(|text| Suggestion { text: self.display(&text, shift), ..Suggestion::default() }));
            taps.clear();
            letters.pop();
        }
        if self.similar.len() == REMEMBERED {
            self.similar.clear();
        }
        self.similar.insert(written.to_owned(), out.clone());
        out
    }

    /// To be called now and then, a frame will do: carries out what was learned a few seconds ago.
    pub fn update(&mut self, now: f64) {
        self.learner.update(&mut self.dictionary, now);
        self.misreadings.update(now);
        let corrections = &mut self.corrections;
        self.waiting.retain(|c| {
            let wait = c.time + RETHINK >= now;
            if !wait {
                for (word, meant) in [(&c.from, false), (&c.to, true)] {
                    corrections.reinforce(None, &c.before, word, meant);
                    if c.before_that.is_some() {
                        corrections.reinforce(c.before_that.as_deref(), &c.before, word, meant);
                    }
                }
            }
            wait
        });
    }

    // What the user says about words, whatever their case

    pub fn rate(&mut self, word: &str, rating: Rating) {
        self.similar.clear();
        let (learner, dictionary) = (&mut self.learner, &mut self.dictionary);
        let word = &straight(word);
        match rating {
            Rating::Learn => learner.learn(dictionary, word),
            Rating::Up => learner.vote(dictionary, word, WordLearner::VOTE),
            Rating::Down => learner.vote(dictionary, word, -WordLearner::VOTE),
            Rating::Favorite => learner.favor(dictionary, word),
            Rating::Never => learner.exile(dictionary, word),
        }
    }

    /// How a word is written within a sentence: as the dictionary has it, or if nobody knows it, as it is here after `text_before`.
    /// A capital that only starts the sentence is not part of it.
    pub fn written_as(&self, word: &str, text_before: &str) -> String {
        let word = straight(word);
        if let Some(known) = self.dictionary.find(&word) {
            return written(known, Shift::None);
        }
        let new = as_word(&word);
        let starts = self.options.auto_capitals && starts_sentence(text_before);
        if starts && new.flags == Word::FIRST_CAPITAL { new.text } else { word }
    }

    /// The score of a word from 0 to 1, if it is known, and its points while it is on probation
    pub fn word_status(&self, word: &str) -> (Option<f32>, u32) {
        let word = straight(word);
        let score = self.dictionary.find(&word).map(|w| f32::from(w.score) / 255.0);
        (score, self.learner.points(&self.dictionary, &word))
    }

    pub fn changed_words(&self) -> Vec<ChangedWord> {
        self.learner.changed(&self.dictionary)
    }

    /// Everything that was learned, as text
    pub fn save(&self) -> String {
        let mut out = String::new();
        self.learner.save(&self.dictionary, &mut out);
        self.corrections.save(&mut out);
        self.history.save(&mut out);
        self.recent.save(&mut out);
        self.misreadings.save(&mut out);
        out
    }

    /// Adds words that were saved. The rest takes the place of what was learned.
    pub fn load(&mut self, saved: &str) {
        self.similar.clear();
        let mut lines = saved.lines();
        let mut part = || lines.by_ref().take_while(|l| !l.is_empty()).collect::<Vec<_>>().into_iter();
        self.learner.load_changed(&mut self.dictionary, part());
        self.learner.load_pending(&mut self.dictionary, part());
        self.corrections.load(part());
        self.history.load(part());
        self.recent.load(part());
        self.misreadings.load(part());
        self.expect();
    }
}
