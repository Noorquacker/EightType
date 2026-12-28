//! Words without pauses in between, like the "conventional" mode of Nintype 2: a swipe after a swipe is another word. A tap gets no
//! space of its own, but where words begin among taps can be told from the dictionary: "and" swiped, "asifhe" tapped, "can" swiped.
//!
//! Strokes are cut where that makes the best words. Taps are taken literally here, as somebody who pecks means these letters. Only a
//! word of its own is corrected.

use std::collections::BTreeMap;

use crate::dictionary::{Dictionary, TriePath, spell};
use crate::keys::{Geometry, WILDCARD};
use crate::search::{Candidate, Split};
use crate::stroke::Stroke;
use crate::text::is_ending;
use crate::tuning;
use crate::typed::TypedText;

/// What some strokes may be as one word, from the first to before the last: texts, and what they cost. Best first
pub type Pieces = BTreeMap<(usize, usize), Vec<(String, f32)>>;

/// The score of a perfect word
const PERFECT: f32 = 10.0;
/// What costs less than the letters without any space scores more than this, which is what tapped letters are worth.
const BETTER_THAN_LETTERS: f32 = 5.1;
/// More taps than that do not belong to a swipe.
const TAPS_AROUND_SWIPE: usize = 10;
/// The longest word that is looked for among taps
const LONGEST: usize = 24;

// All costs are how unlikely something is: minus the logarithm of the probability, more or less.
/// Of the most common word. That makes one long word better than many short ones.
const WORD: f32 = 2.0;
/// For each point that a word is rated below the most common one, of 255
const RARE: f32 = 0.09;
/// Of a swipe that is not perfect, by the logarithm of its score
const SLOPPY: f32 = 17.0;
/// Of a word that a swipe makes with taps before or after it, if these are other letters. The search would leave out some.
const OTHER_LETTERS: f32 = 5.0;
/// Of a swipe that is nothing at all. It is left out, or it would spoil all words after it.
const NONSENSE: f32 = 30.0;
/// Of letters that are no known word
const NEW_WORD: f32 = 1.0;
const NEW_LETTER: f32 = 2.1;
const SHORTEST_NEW_WORD: usize = 2;
/// Of letters that may become a word, once there are several words
const BEGINNING: f32 = 1.0;
const BEGUN_LETTER: f32 = 1.5;
/// If there is only one before it, it is more likely that this one goes on.
const SECOND_WORD: f32 = 3.0;
/// I'm, don't and we'll without the apostrophe
const NO_APOSTROPHE: f32 = 2.0;
/// A space where the finger was not lifted yet when the next one came
const HASTE: f32 = 3.0;

/// The best way to get to a stroke
#[derive(Clone, Copy)]
struct Way {
    from: usize,
    cost: f32,
    words: usize,
}

fn new_word(letters: usize) -> f32 {
    NEW_WORD + NEW_LETTER * letters as f32
}

/// `cuts[i]`: what a space before stroke `i` costs, or None if both sides belong together.
fn cuts(strokes: &[Stroke], taps: &[bool]) -> Vec<Option<f32>> {
    let apart = |i: usize| strokes[i..].iter().all(|later| strokes[..i].iter().all(|s| s.end_time <= later.start_time));
    // Strokes that overlap are a group.
    let groups: Vec<usize> = (0..=strokes.len()).filter(|&i| i == 0 || i == strokes.len() || apart(i)).collect();
    let mut out = vec![None; strokes.len()];
    let slides = |from: usize, to: usize| taps[from..to].iter().any(|tap| !tap);
    for around in groups.windows(3) {
        let &[before, i, after] = around else { continue };
        let pause = (strokes[i..after].iter().map(|s| s.start_time).fold(f64::INFINITY, f64::min)
            - strokes[before..i].iter().map(|s| s.end_time).fold(f64::NEG_INFINITY, f64::max)) as f32;
        let swipes = slides(before, i) && slides(i, after);
        out[i] = Some(if swipes { tuning::SPACE_BETWEEN_SWIPES.at(pause) } else { 0.0 });
    }
    // Who types fast touches the next key before the last one is lifted.
    for (i, cut) in out.iter_mut().enumerate().skip(1) {
        let in_haste = |a: usize, b: usize| {
            let (s, later) = (&strokes[a], &strokes[b]);
            !s.overlaps(later) || ((taps[a] || taps[b]) && s.start_time < later.start_time && !later.encloses(s) && !s.encloses(later))
        };
        if cut.is_none() && (0..i).all(|a| (i..strokes.len()).all(|b| in_haste(a, b))) {
            *cut = Some(HASTE);
        }
    }
    out
}

/// A known word that was tapped exactly like this
fn tapped_word(dictionary: &Dictionary, letters: &str) -> Option<(String, f32)> {
    let cost = |score: u8| WORD + RARE * f32::from(255 - score);
    if let Some(word) = dictionary.find(letters) {
        return Some((word.text.clone(), cost(word.score)));
    }
    let end = letters.char_indices().rev().take(2).map(|(i, _)| i).filter(|&i| i > 0);
    let short = end.filter_map(|i| dictionary.find(&format!("{}'{}", &letters[..i], &letters[i..])));
    short.max_by_key(|w| w.score).map(|w| (w.text.clone(), cost(w.score) + NO_APOSTROPHE))
}

/// What a search found for a swipe with so many taps before and after it
fn swiped_words(strokes: &[Stroke], before: usize, after: usize, keyboard: &Geometry, found: Vec<Candidate>) -> Vec<(String, f32)> {
    let (taps_before, rest) = strokes.split_at(before);
    let (swipe, taps_after) = rest.split_at(rest.len() - after);
    // Those that overlap the swipe may be anywhere in the word.
    let begin = swipe.iter().map(|s| s.start_time).fold(f64::INFINITY, f64::min);
    let end = swipe.iter().map(|s| s.end_time).fold(f64::NEG_INFINITY, f64::max);
    let taps_before = &taps_before[..taps_before.iter().take_while(|s| s.end_time <= begin).count()];
    let taps_after = &taps_after[taps_after.iter().take_while(|s| s.start_time < end).count()..];
    let letters = |taps| spell(&TypedText::of(taps, keyboard).unwrap_or_default().text);
    let (first, last) = (letters(taps_before), letters(taps_after));
    let cost = |c: Candidate| {
        let mut word = spell(&c.text);
        word.retain(|&c| c != WILDCARD);
        let same = word.starts_with(&first) && word.ends_with(&last);
        let other = if same { 0.0 } else { OTHER_LETTERS };
        (c.text, WORD + other - SLOPPY * (c.score / PERFECT).clamp(0.001, 1.0).ln())
    };
    let mut words: Vec<(String, f32)> = found.into_iter().map(cost).collect();
    words.sort_by(|a, b| a.1.total_cmp(&b.1));
    words
}

/// Reads the strokes, by the time they end, as two words or more. `search` gives the best words for a part that is not only taps.
/// What is found is kept in `pieces` for the next time, as long as these strokes stay the same.
pub fn several_words(
    strokes: &[Stroke],
    keyboard: &Geometry,
    dictionary: &Dictionary,
    pieces: &mut Pieces,
    search: impl Fn(&[Stroke]) -> Vec<Candidate>,
) -> Vec<Candidate> {
    let count = strokes.len();
    if count < 2 {
        return Vec::new();
    }
    let taps: Vec<bool> = strokes.iter().map(|s| s.is_simple_tap(keyboard)).collect();
    let cuts = cuts(strokes, &taps);
    let only_taps = taps.iter().all(|&tap| tap);

    // `before`: how many words there are already
    let mut piece = |from: usize, to: usize, before: usize| -> Vec<(String, f32)> {
        if !taps[from..to].iter().all(|&tap| tap) {
            let first = taps[from..to].iter().take_while(|&&tap| tap).count();
            let last = taps[from..to].iter().rev().take_while(|&&tap| tap).count();
            if first.max(last) > TAPS_AROUND_SWIPE {
                return Vec::new();
            }
            let part = &strokes[from..to];
            let found = pieces.entry((from, to)).or_insert_with(|| swiped_words(part, first, last, keyboard, search(part)));
            let nonsense = found.is_empty() && first + last == 0;
            return if nonsense { vec![(String::new(), NONSENSE)] } else { found.clone() };
        }
        if to - from > LONGEST {
            return Vec::new();
        }
        let Some(typed) = TypedText::of(&strokes[from..to], keyboard) else { return Vec::new() };
        if let Some(word) = tapped_word(dictionary, &typed.text) {
            return vec![word];
        }
        // Something new is only expected next to swipes, or any new word would come out as a short one and the rest.
        let alone = (from == 0 || !taps[from - 1]) && (to == count || !taps[to]);
        // The last word may not be done yet.
        let begun = to == count && before > usize::from(only_taps) && TriePath::new(dictionary).can_advance(&spell(&typed.text));
        if begun {
            let second = if before == 1 { SECOND_WORD } else { 0.0 };
            vec![(typed.text, BEGINNING + BEGUN_LETTER * (to - from) as f32 + second)]
        } else if alone && !only_taps && to - from >= SHORTEST_NEW_WORD {
            vec![(typed.text, WORD + new_word(to - from))]
        } else {
            Vec::new()
        }
    };

    let mut ways: Vec<Option<Way>> = vec![None; count + 1];
    ways[0] = Some(Way { from: 0, cost: 0.0, words: 0 });
    for to in 1..=count {
        if to < count && cuts[to].is_none() {
            continue;
        }
        // All of it as one word is what the caller looks at anyway.
        for from in usize::from(to == count)..to {
            let Some(way) = ways[from] else { continue };
            let Some(&(_, cost)) = piece(from, to, way.words).first() else { continue };
            let cost = way.cost + cuts[from].unwrap_or(0.0) + cost;
            if ways[to].is_none_or(|w| cost < w.cost) {
                ways[to] = Some(Way { from, cost, words: way.words + 1 });
            }
        }
    }

    let Some(best) = ways[count].filter(|best| !only_taps || best.cost < new_word(count)) else { return Vec::new() };
    let mut parts = Vec::new();
    let mut to = best.from;
    while let Some(way) = ways[to].filter(|_| to > 0) {
        parts.push((way.from, to));
        to = way.from;
    }
    // Where the second word starts
    let mut second = None;
    let mut text = String::new();
    let add = |text: &str, word: &str, from: usize, second: Option<usize>| {
        let apart = !text.is_empty() && !word.is_empty() && !is_ending(word);
        (format!("{text}{}{word}", if apart { " " } else { "" }), second.or(apart.then_some(from)))
    };
    for (before, &(from, to)) in parts.iter().rev().enumerate() {
        let (word, _) = piece(from, to, before).swap_remove(0);
        (text, second) = add(&text, &word, from, second);
    }
    let last = piece(best.from, count, best.words - 1);
    let cheapest = last[0].1;
    let all = last.into_iter().enumerate().map(|(i, (word, cost))| {
        let (text, second) = add(&text, &word, best.from, second);
        // The same as for a swiped word
        let score = PERFECT * ((WORD - (best.cost - cheapest + cost)) / SLOPPY).exp();
        Candidate {
            text,
            score: if i == 0 { score.max(BETTER_THAN_LETTERS) } else { score },
            split: second.map(|at| Split { first_until: at, second_from: at }),
        }
    });
    all.filter(|c| !c.text.is_empty()).collect()
}
