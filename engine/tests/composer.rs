//! What goes on around the engine: words that come and go, learning, context, accents, capitals.

mod common;

use common::*;
use noortype_engine::accents::{Chooser, Flick, accents};
use noortype_engine::completion::RecentWords;
use noortype_engine::composer::Rating;
use noortype_engine::dictionary::Word;
use noortype_engine::math::{Vec2, vec2};
use noortype_engine::text::Shift;

const WORDS: &str = "the\t255\nthere\t240\nthree\t210\nhello\t170\nhell\t150\nworld\t215\nword\t210\nwould\t235\ngood\t225\n\
    god\t220\ngo\t240\nrare\t90\nrate\t200\ni\t255\t40\na\t250\nsee\t230\nyou\t250\nsoon\t200\nson\t205\n";

fn user() -> User {
    User::new(WORDS)
}

/// Somebody else who starts with what this one learned
fn successor(u: &User) -> User {
    let mut other = user();
    other.composer.load(&u.composer.save());
    other
}

#[test]
fn new_words_are_learned() {
    let mut u = user();
    // Unknown words can be tapped, and then swiped.
    assert_eq!(u.tapped("zorblax"), "zorblax");
    u.commit("zorblax");
    assert_eq!(u.swiped("zorblax"), "zorblax");
    u.commit("zorblax");
    u.composer.delete_last(u.now);
    assert!(u.knows("zorblax"));
    // One that was only a mistake goes away again.
    u.tapped("qwx");
    u.commit("qwx");
    assert!(u.knows("qwx"));
    u.composer.delete_last(u.now);
    u.wait(21.0);
    assert!(!u.knows("qwx") && u.knows("zorblax"));
    // Swiping it again and again keeps it.
    (0..6).for_each(|_| u.write("zorblax"));
    u.composer.delete_last(u.now);
    u.wait(30.0);
    assert!(u.knows("zorblax"));
    assert_eq!(u.tapped("hello"), "hello");
}

/// How much more likely "good" is than "god" when it is swiped after this
fn good_or_god(u: &mut User, text_before: &str) -> f32 {
    u.before(text_before);
    u.score("good", "good") / u.score("good", "god")
}

#[test]
fn corrections_count() {
    let mut u = user();
    let before = good_or_god(&mut u, "so ");
    let (good, god) = (u.rated("good"), u.rated("god"));
    for i in 0..3 {
        u.before("so ");
        u.type_as("good", TWO_FINGERS);
        u.commit("god");
        u.composer.replace_last("good", u.now);
        u.wait(5.0);
        assert!(i > 0 || (u.rated("good"), u.rated("god")) == (good, god), "too early");
        u.wait(3.0);
    }
    assert!(u.rated("god") < god && u.rated("good") >= good);
    // Here the word is "good", more so than elsewhere.
    let (here, elsewhere) = (good_or_god(&mut u, "so "), good_or_god(&mut u, "very "));
    assert!(here > elsewhere * 1.05 && elsewhere > before, "{here} {elsewhere} {before}");
}

#[test]
fn changing_ones_mind_leaves_no_trace() {
    let mut u = user();
    let ratings = |u: &User| (u.rated("there"), u.rated("three"));
    let before = ratings(&u);
    assert_eq!(u.swiped("there"), "there");
    u.commit("there");
    u.composer.replace_last("three", u.now);
    u.composer.replace_last("there", u.now);
    u.wait(8.0);
    assert_eq!(ratings(&u), before);

    // Deleting a word and picking another one of its suggestions is a correction, though.
    u.write("there");
    u.composer.delete_last(u.now);
    u.type_as("there", TWO_FINGERS);
    u.commit("three");
    u.wait(8.0);
    let after = ratings(&u);
    assert!(after.0 < before.0 && after.1 > before.1);

    // So is picking a word that is rated low.
    u.type_as("rate", TWO_FINGERS);
    u.commit("rare");
    u.wait(8.0);
    assert!(u.rated("rare") > 90 + 30);
}

#[test]
fn phrases_come_again() {
    let mut u = user();
    for _ in 0..2 {
        ["see", "you", "soon"].into_iter().for_each(|w| u.write(w));
        u.composer.end_sentence('.', u.now);
        ["hello", "world"].into_iter().for_each(|w| u.write(w));
        u.composer.end_sentence('!', u.now);
    }
    u.before("Hello world! See you ");
    assert_eq!(u.composer.next_phrases()[0].words, ["soon"]);
    let with = u.score("soon", "soon") / u.score("soon", "son");
    u.before("a ");
    assert!(u.composer.next_phrases().is_empty());
    let without = u.score("soon", "soon") / u.score("soon", "son");
    assert!(with > without * 1.05);

    let mut other = successor(&u);
    other.before("see you ");
    assert_eq!(other.composer.next_phrases()[0].words[0], "soon");
    assert_eq!(other.composer.save(), u.composer.save());
}

#[test]
fn beginnings_are_completed() {
    let mut u = user();
    let completions = |u: &mut User, beginning: &str, style: Style| {
        u.type_as(beginning, style);
        let all: Vec<String> = u.composer.completions(5, u.now).into_iter().map(|c| c.text).collect();
        u.composer.engine.clear();
        all
    };
    for style in [TWO_FINGERS, TAPS] {
        let all = completions(&mut u, "wo", style);
        let position = |word: &str| all.iter().position(|w| w == word);
        assert!(position("world").is_some() && position("good").is_none());
        assert!(position("would").expect("a common word") < position("word").unwrap_or(9), "the more common one comes first");
        assert!(!completions(&mut u, "word", style).contains(&"word".to_owned()), "to itself");
    }
    u.write("word");
    assert_eq!(completions(&mut u, "wo", TAPS)[0], "word", "it was used just now");
    assert!(u.composer.completions(5, u.now).is_empty(), "nothing is typed");

    // Not too many are remembered for each beginning.
    let mut recent = RecentWords::default();
    for i in 0..40u8 {
        recent.used(&format!("ab{}de", char::from(b'a' + i % 20)), i.into());
    }
    assert!(recent.find(b"a", 1.0, 40.0).len() < 20);
    assert_eq!(recent.find(b"aba", 1.0, 40.0).len(), 1);
}

#[test]
fn capitals() {
    let mut u = user();
    let best = |u: &mut User| u.composer.suggestions(1, u.now)[0].text.clone();
    u.composer.options.auto_capitals = true;
    u.before("");
    assert_eq!(u.swiped("hello"), "Hello");
    u.commit("Hello");
    assert_eq!(u.swiped("world"), "world");
    u.composer.set_shift(Shift::Next);
    assert_eq!(best(&mut u), "World");
    u.commit("World");
    assert_eq!(u.swiped("world"), "world");
    u.composer.set_shift(Shift::Lock);
    assert_eq!(best(&mut u), "WORLD");
    u.commit("WORLD");
    assert_eq!(u.swiped("word"), "WORD");
    u.composer.engine.clear();
    u.composer.set_shift(Shift::None);
    assert_eq!(u.tapped("i"), "I"); // short words know their capitals even if they are tapped
    u.commit("I");
    u.composer.end_sentence('.', u.now);
    assert_eq!(u.swiped("world"), "World");
    u.composer.engine.clear();

    for (text, capital) in [
        ("Yes.", true),
        ("Yes! ", true),
        ("Yes?", true),
        ("yes\n", true),
        ("“Yes.” ", true),
        ("(Yes!) ", true),
        ("Yes. “", true),
        ("Yes, ", false),
        ("yes (", false),
        ("Yes “", false),
        ("Yes: ", false),
    ] {
        u.before(text);
        assert_eq!(u.swiped("world"), if capital { "World" } else { "world" }, "{text}");
        u.composer.engine.clear();
    }
    u.before("Yes. 5: ");
    u.composer.end_sentence('?', u.now);
    assert_eq!(u.swiped("world"), "World");
    u.composer.engine.clear();

    // New words: the capital that starts a sentence is not part of them, others are.
    u.tapped("zorblax");
    u.commit("Zorblax");
    assert_eq!(u.composer.dictionary().find("zorblax").map(|w| w.flags), Some(0));
    u.composer.set_shift(Shift::Next);
    assert_eq!(u.tapped("quonzo"), "Quonzo");
    u.commit("Quonzo");
    assert_eq!(u.swiped("quonzo"), "Quonzo");
    u.commit("Quonzo");
    for word in ["Kowloon", "NASA", "iPhone"] {
        let typed = word.to_lowercase();
        u.tapped(&typed);
        u.commit(word);
        assert_eq!(u.swiped(&typed), word);
        u.commit(word);
    }
    assert_eq!(u.composer.dictionary().find("IPHONE").map(|w| w.text.as_str()), Some("iPhone"));
    let mut other = successor(&u);
    other.before("my ");
    assert_eq!(other.swiped("nasa"), "NASA");
    other.commit("NASA");
    assert_eq!(other.swiped("iphone"), "iPhone");
}

#[test]
fn tapped_words_get_their_capitals() {
    let mut u = User::new("london\t206\t40\nnasa\t181\t80\nmark\t191\t60\ntable\t200\n");
    let tapped = |u: &mut User, word: &str| -> Vec<String> {
        u.composer.engine.clear();
        u.type_as(word, TAPS).into_iter().take(2).map(|s| s.text).collect()
    };
    assert_eq!(tapped(&mut u, "london"), ["London", "london"]);
    assert_eq!(tapped(&mut u, "nasa"), ["NASA", "nasa"]);
    assert_eq!(tapped(&mut u, "mark")[0], "mark");
    // What was tapped can be meant, and changed again.
    tapped(&mut u, "london");
    u.commit("london");
    let last = |u: &User| u.composer.last_suggestions().iter().take(2).map(|s| s.text.clone()).collect::<Vec<_>>();
    assert_eq!(last(&u), ["london", "London"]);
    u.composer.replace_last("London", u.now);
    assert_eq!(last(&u), ["London", "london"]);
    u.composer.replace_last("LONDON", u.now);
    assert_eq!(last(&u), ["LONDON", "London"]);
    // At the start of a sentence
    u.composer.options.auto_capitals = true;
    u.before("");
    assert_eq!(tapped(&mut u, "nasa"), ["NASA", "Nasa"]);
    assert_eq!(tapped(&mut u, "table")[0], "Table");
}

#[test]
fn capitals_from_now_on() {
    let mut u = User::new("table\t90\nlondon\t206\t40\niphone\t150\n");
    for (word, plain) in
        [("Table", "table"), ("TABLE", "table"), ("table", "table"), ("london", "london"), ("iPhone", "iphone"), ("iphone", "iphone")]
    {
        u.composer.rate(word, Rating::Learn);
        assert_eq!(u.composer.written_as(plain, ""), word);
        u.composer.engine.clear();
        assert_eq!(u.tapped(plain), word);
        let mut other = User::new("table\t90\nlondon\t206\t40\niphone\t150\n");
        other.composer.load(&u.composer.save());
        assert_eq!(other.composer.written_as(plain, ""), word, "saved");
    }
    assert_eq!(u.rated("table"), 90, "as common as before");

    // New ones: on probation, until the user says so.
    u.composer.engine.clear();
    u.tapped("blenky");
    u.commit("Blenky");
    u.wait(1.0);
    assert_eq!((u.composer.written_as("blenky", ""), u.composer.word_status("blenky").1), ("Blenky".to_owned(), 3));
    assert_eq!(u.tapped("blenky"), "Blenky");
    u.composer.rate("BLENKY", Rating::Learn);
    assert_eq!((u.composer.written_as("blenky", ""), u.composer.word_status("blenky").1), ("BLENKY".to_owned(), 0));

    // Never means never, also for words nobody knows, if there is anything else that fits.
    u.composer.rate("blinky", Rating::Learn);
    u.composer.rate("zorblex", Rating::Learn);
    for word in ["blenky", "zorblax"] {
        u.composer.engine.clear();
        u.composer.rate(word, Rating::Never);
        for _ in 0..4 {
            u.tapped(word);
            u.commit(word);
        }
        assert_eq!(u.composer.word_status(word), (Some(0.0), 0));
        assert_ne!(u.swiped(word).to_lowercase(), word);
        u.composer.engine.clear();
        u.composer.rate(word, Rating::Learn);
        assert_eq!(u.swiped(word), word);
    }
}

#[test]
fn apostrophes_are_curly_outside_and_straight_inside() {
    let mut u = User::new("it's\t230\t0\nin\t120\n");
    assert_eq!(u.swiped("its"), "it’s");
    u.commit("it’s");
    assert_eq!(u.composer.dictionary().words().len(), 2);
}

/// Contractions with the apostrophe key right of the l
#[test]
fn contractions() {
    let mut u = User::new("it's\t200\nits\t200\nla\t200\na\t200\nwell\t200\nwe'll\t200\ndon't\t200\ndint\t200\n");
    u.composer.options.curly_quotes = false;
    let mut typed = |word: &str, style: Style| {
        u.composer.engine.clear();
        let all = u.type_as(word, Style { noise: 0.0, ..style });
        all[0].text.clone()
    };
    for word in ["it's", "don't", "we'll", "'s", "'re"] {
        assert_eq!(typed(word, TAPS), word);
    }
    for word in ["it's", "don't", "its"] {
        assert_eq!(typed(word, ONE_FINGER), word);
    }
}

/// Holds a key and lifts the finger from the choice for this letter.
fn hold(u: &mut User, key: char, letter: char) -> bool {
    let key = u.key(key);
    u.now += 0.3;
    u.composer.engine.down(5, key.center, u.now);
    (0..15).for_each(|_| u.frame());
    assert!(!u.composer.engine.is_held(5, 0.34));
    (0..10).for_each(|_| u.frame());
    assert!(u.composer.engine.is_held(5, 0.34));
    let own = char::from(key.letter);
    let mut chooser = Chooser::new(u.composer.engine.keyboard(), key.center, own, &accents(own, &[]), "", key.center);
    let letter_of = |c: &Chooser| c.selected().map(|i| c.choices()[i].letter);
    assert_eq!(letter_of(&chooser), Some(own));
    let x = chooser.choices().iter().find(|c| c.letter == letter).expect("a choice").center.x;
    for i in 1..=12 {
        chooser.moved(key.center + vec2(x - key.center.x, 3.0) * (i as f32 / 12.0));
        chooser.frame(FRAME);
        u.frame();
    }
    assert_eq!(letter_of(&chooser), Some(letter));
    u.composer.engine.choose(5, letter, u.now)
}

/// Accents are chosen, everything else is tapped.
fn spell(u: &mut User, word: &str) -> String {
    u.composer.engine.clear();
    for c in word.chars() {
        match "ñnáaéeßs".chars().skip_while(|&a| a != c).nth(1).filter(|_| !c.is_ascii()) {
            Some(key) => assert!(hold(u, key, c)),
            None => u.tap(c),
        }
    }
    u.composer.suggestions(1, u.now)[0].text.clone()
}

#[test]
fn accents_are_chosen() {
    assert_eq!(accents('n', &[]), ['ñ', 'ń']);
    assert!(accents('N', &[]).is_empty() && accents('q', &[]).is_empty());
    assert!(accents('a', &['å', 'á']).starts_with(&['å', 'á', 'ä']));
    // Rare ones are there only if a language uses them.
    assert!(accents('a', &['ả'])[0] == 'ả' && !accents('a', &[]).contains(&'ả'));

    let mut u = User::new("ano\t200\naño\t150\nesta\t220\nestá\t150\ncafe\t120\nno\t240\nstraße\t150\nstrap\t150\n");
    assert_eq!(u.composer.dictionary().accented_letters(), ['ß', 'á', 'ñ']);
    for word in ["año", "está", "esta", "straße"] {
        assert_eq!(spell(&mut u, word), word);
    }
    // A word nobody knows is typed as it is, even next to one that is like it.
    assert_eq!(spell(&mut u, "café"), "café");
    u.commit("café");
    assert!(u.knows("café"));
    u.composer.set_shift(Shift::Next);
    assert_eq!(spell(&mut u, "é"), "É");
    assert!(u.composer.undo() && u.composer.suggestions(1, u.now).is_empty());
    // Symbols are no part of words.
    let e = u.key('e').center;
    let engine = &mut u.composer.engine;
    engine.down(1, e, u.now);
    assert!(!engine.choose(1, '3', u.now) && !engine.is_touching() && engine.strokes().is_empty());
}

#[test]
fn choices_stay_on_the_screen() {
    let u = user();
    let keyboard = u.composer.engine.keyboard();
    let wide = keyboard.width as f32;
    let many: Vec<char> = accents('a', &"ạảấầẩẫậắằẳẵặ".chars().collect::<Vec<_>>());
    assert!(many.len() > 18); // three rows
    for key in &keyboard.keys {
        let own = char::from(key.letter);
        for all in [accents(own, &[]), many.clone()] {
            let chooser = Chooser::new(keyboard, key.center, own, &all, "1[(", key.center);
            let choices = chooser.choices();
            assert_eq!(choices.len(), all.len() + 4);
            for (i, c) in choices.iter().enumerate() {
                assert!(c.left > -6.0 && c.right < wide + 6.0, "{own}: {} from {} to {} of {wide}", c.letter, c.left, c.right);
                assert!(choices[..i].iter().all(|d| d.center.distance(c.center) > 20.0), "{own}: {} covers another", c.letter);
            }
            assert_eq!(chooser.selected().map(|i| choices[i].letter), Some(own));
        }
    }
}

#[test]
fn flicks_start_on_their_symbol() {
    let u = user();
    let (keyboard, e, b) = (u.composer.engine.keyboard(), u.key('e').center, u.key('b').center);
    let (row, key) = (keyboard.row_height, keyboard.key_width);
    let letter_of = |c: &Chooser| c.selected().map(|i| c.choices()[i].letter);
    let go = |c: &mut Chooser, from: Vec2, to: Vec2| {
        for i in 1..=12 {
            c.moved(from + (to - from) * (i as f32 / 12.0));
            c.frame(FRAME);
        }
    };
    let up = |far: f32| e + vec2(0.3 * key, -far * row);
    let start = || Chooser::new(keyboard, e, 'e', &accents('e', &[]), "3#", e).flicked(Flick::Up, '3', up(0.6));
    let mut c = start();
    assert_eq!(letter_of(&c), Some('3'));
    go(&mut c, up(0.6), up(3.0)); // it does not matter how far it goes
    assert_eq!(letter_of(&c), Some('3'));
    go(&mut c, up(3.0), up(3.0) + vec2(key, 0.0));
    assert_eq!(letter_of(&c), Some('#'));
    let mut c = start();
    go(&mut c, up(0.6), up(2.0));
    go(&mut c, up(2.0), up(1.0)); // one row back
    assert_eq!(letter_of(&c), Some('e'));
    go(&mut c, up(1.0), up(1.0) + vec2(key, 0.0));
    assert_eq!(letter_of(&c), Some(accents('e', &[])[0]));
    go(&mut c, up(1.0), up(-2.0));
    assert_eq!(letter_of(&c), None);

    let below = |far: f32| b + vec2(0.0, far * row);
    let mut c = Chooser::new(keyboard, b, '.', &[], "", b).flicked(Flick::Down, '.', below(0.6));
    assert_eq!(letter_of(&c), Some('.'));
    go(&mut c, below(0.6), below(2.0));
    assert_eq!(letter_of(&c), Some('.'));
    go(&mut c, below(2.0), below(-0.2)); // back over the key
    assert_eq!(letter_of(&c), None);
}

#[test]
fn one_finger_does_not_hold_while_another_types() {
    let mut u = user();
    let (e, o) = (u.key('e').center, u.key('o').center);
    u.composer.engine.down(1, e, u.now);
    u.composer.engine.down(2, o, u.now);
    (0..40).for_each(|_| u.frame());
    assert!(!u.composer.engine.is_held(1, 0.34) && !u.composer.engine.is_held(2, 0.34));
}

#[test]
fn what_the_user_says_about_words() {
    let mut u = user();
    let fresh = |u: &mut User, word: &str, style: Style| {
        u.composer.engine.clear();
        u.type_as(word, style)[0].text.clone()
    };
    u.composer.rate("god", Rating::Down);
    assert_eq!((u.rated("god"), u.rated("good")), (194, 225));
    u.composer.rate("rare", Rating::Favorite);
    u.composer.rate("the", Rating::Favorite);
    assert_eq!((u.rated("rare"), u.rated("the")), (191, 255));
    assert_eq!(fresh(&mut u, "rate", TWO_FINGERS), "rate");
    u.composer.rate("rate", Rating::Never);
    assert_eq!(fresh(&mut u, "rate", TWO_FINGERS), "rare");
    u.composer.rate("NASA", Rating::Learn);
    u.composer.rate("Hello", Rating::Learn);
    assert_eq!(u.rated("hello"), 170);
    u.composer.rate("zorblax", Rating::Up); // nobody knew it
    assert_eq!(u.composer.word_status("zorblax").1, 0, "not on probation");
    assert!(u.rated("zorblax") > 127);

    let mut later = successor(&u);
    assert_eq!(fresh(&mut later, "rate", TWO_FINGERS), "rare");
    assert_eq!(fresh(&mut later, "hello", TWO_FINGERS), "Hello");
    assert_eq!(fresh(&mut later, "nasa", TAPS), "NASA");
    // Typing does not change what the user said.
    later.type_as("good", TWO_FINGERS);
    later.commit("god");
    later.composer.replace_last("good", later.now);
    later.wait(8.0);
    assert_eq!(later.rated("god"), 194);
}

/// "be" and "a" are tapped, and a third word starts with something that may be a tap as well.
#[test]
fn a_third_word_settles_the_first() {
    let mut u = User::new("be\t240\na\t250\nbra\t200\nlittle\t220\nlet\t200\nbeat\t200\n");
    let breaks = &mut u.composer.engine.options.breaks;
    breaks.at_pauses = true;
    breaks.pause = 0.09;
    let best = |u: &mut User| u.composer.suggestions(1, u.now)[0].text.clone();
    for (key, pause) in [('b', 1.0), ('e', 0.0), ('a', 0.3)] {
        u.now += pause;
        u.tap(key);
    }
    assert_eq!(best(&mut u), "be a");
    let l = u.key('l').center;
    assert!(!u.composer.first_word_done(l, u.now + 0.05));
    u.now += 0.2;
    assert!(!u.composer.engine.starts_new_word(l, u.now) && u.composer.first_word_done(l, u.now));
    assert_eq!(best(&mut u), "be");
    u.commit("be");
    assert_eq!(best(&mut u), "a");
    assert!(!u.composer.first_word_done(l, u.now));
}

#[test]
fn words_further_back_can_be_changed() {
    let mut u = user();
    u.before("");
    for word in ["so", "good", "hello"] {
        u.tapped(word);
        u.commit(word);
    }
    u.before("so go"); // the cursor went into "good"
    let offered = u.composer.suggestions_for("good", 0).len();
    assert_eq!(u.composer.suggestions_for("good", 0)[0].text, "good");
    assert_eq!(u.composer.suggestions_for("hello", 0)[0].text, "hello");
    assert!(u.composer.suggestions_for("day", 0).is_empty());
    let god = u.rated("god");
    u.composer.replace("good", "god", 0, u.now);
    assert!(u.composer.suggestions_for("good", 0).is_empty() && u.composer.suggestions_for("god", 0).len() >= offered);
    u.wait(8.0);
    assert!(u.rated("god") > god);
    // It counts in the place where it was.
    assert!(good_or_god(&mut u, "so ") < good_or_god(&mut u, "no "));
}

#[test]
fn misreadings_are_remembered() {
    let mut u = user();
    u.before("so ");
    for _ in 0..2 {
        assert_eq!(u.swiped("rate"), "rate");
        u.commit("rate");
        u.composer.delete_last(u.now);
        assert_eq!(u.tapped("soon"), "soon");
        u.commit("soon");
        u.wait(8.0);
    }
    assert_eq!(u.swiped("rate"), "rate"); // that is too common to be doubted, but not this one
    let mut doubtful = User::new("rate\t150\nsoon\t200\nhello\t170\n");
    doubtful.composer.load(&u.composer.save());
    doubtful.now = 2000.0;
    let offered = doubtful.type_as("rate", TWO_FINGERS);
    assert_eq!((offered[0].text.as_str(), offered[1].text.as_str()), ("soon", "rate"));
    doubtful.commit("rate"); // so it was meant this time
    doubtful.wait(9.0);
    assert_eq!(doubtful.swiped("rate"), "rate");
}

#[test]
fn letters_are_taken_back() {
    let mut u = user();
    assert_eq!(u.tapped("wprld"), "world");
    assert!((0..4).all(|_| u.composer.undo()));
    assert_eq!(u.composer.engine.strokes().len(), 1);
    assert_eq!(u.tapped("ptld"), "wptld"); // meant, as it was corrected
    u.commit("wptld");
    assert!(!u.composer.undo());
    assert_eq!(u.tapped("wprld"), "world"); // a new word
    u.composer.engine.clear();
    // Two fingers at once go together.
    u.type_as("world", TWO_FINGERS);
    assert!(u.composer.undo() && u.composer.engine.strokes().is_empty() && !u.composer.undo());
}

/// A file that is cut off or damaged must not make it panic; what is left of it is used.
#[test]
fn damaged_files() {
    let mut u = user();
    for word in ["zorblax", "NASA", "hello", "see", "you", "soon", "see", "you"] {
        u.tapped(&word.to_lowercase());
        u.commit(word);
    }
    u.composer.rate("quux", Rating::Learn);
    let saved = u.composer.save();
    let mut random = Random::new(5);
    for _ in 0..200 {
        let mut chars: Vec<char> = saved.chars().collect();
        for _ in 0..random.below(8) {
            let at = random.below(chars.len());
            match random.below(3) {
                0 => chars.truncate(at.max(1)),
                1 => drop(chars.remove(at)),
                _ => chars[at] = ['\t', '\n', '-', '9', 'é', '\0'][random.below(6)],
            }
        }
        let mut other = user();
        other.composer.load(&chars.iter().collect::<String>());
        other.before("see you ");
        assert_eq!(other.swiped("hello").to_lowercase(), "hello");
        other.commit("hello");
        other.wait(1e8);
        other.composer.changed_words();
        other.composer.next_phrases();
        // What it saves it can read.
        assert_eq!(successor(&other).composer.save(), other.composer.save());
    }
}

#[test]
fn a_new_word_may_be_anything() {
    let mut u = user();
    for word in ["", " ", "'", "a b c", "\u{1f600}", "ｘ", "İ", "x\ty", "\n", "ﬀ", &"long".repeat(200)] {
        u.tapped("hi");
        u.commit(word);
        u.composer.suggestions_for(word, 0);
        u.composer.rate(word, Rating::Learn);
        u.composer.replace_last("so", u.now);
        u.composer.delete_last(u.now);
    }
    assert_ne!(u.composer.dictionary().words(), [Word::default()]);
    successor(&u);
}

#[test]
fn every_word_could_be_another() {
    let mut u = user();
    for word in ["good", "Good", "goo", "hell"] {
        let all: Vec<String> = u.composer.alternatives(word, 0).into_iter().map(|s| s.text).collect();
        assert!(all.len() > 1 && all[0] == word, "{word}: {all:?}");
    }
    for word in ["", "12", "a b", "\u{1f600}"] {
        assert_eq!(u.composer.alternatives(word, 0).len(), 1, "{word}");
    }
}

#[test]
fn a_change_loses_no_alternative() {
    let mut u = user();
    u.before("good");
    let texts = |u: &mut User, word: &str| {
        let mut all: Vec<String> = u.composer.alternatives(word, 0).into_iter().map(|s| s.text).collect();
        all.sort();
        all
    };
    let before = texts(&mut u, "good");
    let other = u.composer.alternatives("good", 0)[1].text.clone();
    let rated = u.rated(&other);
    u.composer.replace("good", &other, 0, u.now);
    let after = texts(&mut u, &other);
    assert!(before.iter().all(|w| after.contains(w)), "{before:?} {after:?}");
    u.composer.replace(&other, "good", 0, u.now);
    assert_eq!(texts(&mut u, "good"), after);
    u.wait(8.0);
    assert_eq!(u.rated(&other), rated); // somebody else's text teaches nothing
}

#[test]
fn the_same_word_twice_is_two_words() {
    let mut u = user();
    u.before("");
    u.swiped("good");
    u.commit("good");
    let first = u.composer.suggestions_for("good", 0).to_vec();
    u.tapped("god");
    u.commit("good");
    assert_eq!(u.composer.suggestions_for("good", 1), first);
    u.composer.replace("good", "go", 1, u.now);
    assert_eq!(u.composer.suggestions_for("good", 0)[0].text, "good");
    assert_eq!(u.composer.suggestions_for("go", 0)[0].text, "go");
}

#[test]
fn what_was_pecked_stays_when_another_word_is_taken() {
    let mut u = user();
    u.before("");
    u.composer.commit_pecked("goo", "good", u.now);
    let all = u.composer.alternatives("good", 0);
    assert!(all[0].text == "good" && all.iter().any(|s| s.text == "goo"));
}
