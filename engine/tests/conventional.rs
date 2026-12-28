//! Without pauses: what is swiped and tapped in one go comes out as words.

mod common;

use common::*;

const WORDS: &str = "and\t255\nas\t254\nif\t236\nhe\t252\ncan\t248\na\t254\ni\t254\nin\t254\nto\t255\ninto\t235\nthe\t255\nthen\t225\nway\t235\n\
    away\t215\nhello\t170\nshould\t235\nnot\t250\nwish\t200\nweekly\t170\nwe\t251\ndon't\t235\nknow\t235\ngood\t240\n";

struct Typist {
    user: User,
    /// Words that are done
    done: Vec<String>,
    /// Between two of them, in seconds
    pause: f64,
}

impl Typist {
    fn new() -> Typist {
        let mut user = User::new(WORDS);
        user.composer.engine.options.breaks.conventional = true;
        Typist { user, done: Vec::new(), pause: 0.15 }
    }

    fn best(&mut self) -> String {
        self.user.composer.suggestions(1, self.user.now).first().map(|s| s.text.clone()).unwrap_or_default()
    }

    fn settle(&mut self, all: bool) {
        loop {
            let best = self.best();
            if !self.user.composer.settle_word(all, self.user.now) {
                break;
            }
            let first = best.split(' ').next().unwrap_or_default();
            self.user.commit(first);
            self.done.push(first.to_owned());
        }
    }

    fn type_as(&mut self, word: &str, style: Style) {
        for e in later(swipe(word, style), self.user.now + self.pause) {
            perform(&mut self.user.composer.engine, &[e], e.time);
            self.user.now = e.time;
            if e.action == Action::Up && !self.user.composer.engine.is_touching() {
                self.settle(false);
            }
        }
    }

    /// Words with capitals are tapped, all others are swiped with one finger. What is done, and what is still open
    fn types(&mut self, words: &str) -> (String, String) {
        for word in words.split(' ') {
            let style = if word.chars().all(char::is_uppercase) { TAPS } else { ONE_FINGER };
            self.type_as(&word.to_lowercase(), style);
        }
        (self.done.join(" "), self.best())
    }
}

fn typed(words: &str) -> (String, String) {
    Typist::new().types(words)
}

fn pair(done: &str, open: &str) -> (String, String) {
    (done.to_owned(), open.to_owned())
}

#[test]
fn a_swipe_after_a_swipe_is_another_word() {
    assert_eq!(typed("he can wish"), pair("he can", "wish"));
    assert_eq!(typed("in to"), pair("in", "to"), "although there is a word of both");
}

#[test]
fn thumbs_may_share_a_word() {
    assert_eq!(Typist { pause: 0.04, ..Typist::new() }.types("we ekly"), pair("", "weekly"));
}

/// Such as "ekly", when the pause is too long for "weekly"
#[test]
fn nonsense_does_not_spoil_other_words() {
    let typed = |words: &str| Typist { pause: 0.6, ..Typist::new() }.types(words);
    assert_eq!(typed("we ekly"), pair("", "we"));
    assert_eq!(typed("we ekly can wish"), pair("we can", "wish"));
    assert_eq!(typed("ekly can wish"), pair("can", "wish"));
}

#[test]
fn spaces_are_found_among_taps() {
    assert_eq!(typed("and ASIFHE"), pair("", "and as if he"));
    assert_eq!(typed("and ASIFHE can"), pair("and as if he", "can"));
    assert_eq!(typed("IDONTKNOW"), pair("", "i don\u{2019}t know"));
    // A low tap is no space bar that was missed.
    assert_eq!(typed("should NOT wish"), pair("should not", "wish"));
}

#[test]
fn taps_go_on_with_a_word() {
    assert_eq!(typed("the N"), pair("", "then"));
    assert_eq!(typed("goo D"), pair("", "good"));
    assert_eq!(typed("H ello"), pair("", "hello"));
    assert_eq!(typed("A way"), pair("", "away"));
    assert_eq!(typed("INTO"), pair("", "into"));
}

#[test]
fn new_words_stay_whole() {
    assert_eq!(typed("ZORBLAX"), pair("", "zorblax"));
    assert_eq!(typed("and ZORBLAX can"), pair("and zorblax", "can"));
}

#[test]
fn the_letters_are_offered_as_they_are() {
    let mut t = Typist::new();
    t.types("ASIFHE");
    let offered = t.user.composer.suggestions(3, t.user.now);
    assert_eq!((offered[0].text.as_str(), offered[1].text.as_str()), ("as if he", "asifhe"));
    assert!(offered[2].text.starts_with("as if ") && offered[2].text != offered[0].text, "{offered:?}");
    // After a backspace as well
    assert!(t.user.composer.undo() && t.user.composer.undo());
    assert_eq!(t.best(), "as if");
}

#[test]
fn done_words_can_be_changed_one_by_one() {
    let mut t = Typist::new();
    t.types("and ASIFHE");
    t.settle(true);
    assert_eq!((t.done.join(" "), t.best()), pair("and as if", "he"));
    t.user.commit("he");
    for word in ["and", "as", "if", "he"] {
        assert_eq!(t.user.composer.suggestions_for(word, 0)[0].text, word);
    }
}

#[test]
fn only_swipes_end_by_themselves() {
    let mut t = Typist::new();
    t.types("ASIFHE");
    assert!(!t.user.composer.engine.finished_by_pause(t.user.now + 60.0));
    let mut t = Typist::new();
    t.types("and AS");
    assert!(!t.user.composer.engine.finished_by_pause(t.user.now + 1.0) && t.user.composer.engine.finished_by_pause(t.user.now + 60.0));
    assert_eq!(t.user.composer.engine.pause_needed(), None);
}
