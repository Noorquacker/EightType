// Checks of what goes on around the engine: words that come and go, learning, context.
#include <algorithm>
#include <cstdio>
#include <random>
#include <sstream>

#include "gestures.h"
#include "nin/accents.h"
#include "nin/backspace.h"
#include "nin/composer.h"
#include "nin/cursor.h"
#include "nin/spacing.h"
#include "nin/text.h"

static int failures = 0;
#define CHECK(condition) \
    if (!(condition)) printf("%s:%d: %s\n", __FILE__, __LINE__, #condition), ++failures

namespace {

// Everything a dictionary says about its words, whatever nodes it is made of.
std::vector<std::string> spelled_out(const nin::Dictionary& d) {
    std::vector<std::string> out;
    size_t seen = 0;
    auto visit = [&](auto& self, uint32_t i, std::string before, size_t& nearest) -> void {
        const auto& n = d.node(i);
        before += n.text();
        nearest = n.word_count ? 0 : 255;
        uint8_t score = 0;
        for (const nin::Word& w : d.words(n)) {
            out.push_back(before + "|" + w.text + "|" + std::to_string(w.score));
            score = std::max(score, w.score);
            ++seen;
        }
        CHECK(n.score == score);
        for (const uint32_t c : d.children(n)) {
            CHECK(d.node(c).parent == i && d.node(c).depth == n.end_depth() && d.node(c).length > 0);
            size_t below;
            self(self, c, before, below);
            nearest = std::min(nearest, below);
        }
        nearest = std::min<size_t>(nearest + n.length, 255);
        CHECK(n.shortest == nearest);
    };
    size_t nearest;
    visit(visit, nin::Dictionary::kRoot, "", nearest);
    CHECK(seen == d.words().size());
    std::sort(out.begin(), out.end());
    return out;
}

void test_dictionary() {
    std::mt19937 rng(3);
    std::vector<nin::Word> words;
    nin::Dictionary changing;
    for (int round = 0; round < 3000; ++round) {
        std::string text;
        for (size_t length = 1 + rng() % (rng() % 4 ? 5 : 20); length--;) text += "abc'"[rng() % 4];
        const auto known = std::find_if(words.begin(), words.end(), [&](const nin::Word& w) { return w.text == text; });
        if (known != words.end() || (words.size() > 200 && rng() % 2)) {
            if (known == words.end()) text = words[rng() % words.size()].text;
            CHECK(changing.remove(text) && !changing.find(text) && !changing.remove(text));
            std::erase_if(words, [&](const nin::Word& w) { return w.text == text; });
        } else {
            words.push_back({.text = text, .score = uint8_t(rng())});
            changing.add(words.back());
            CHECK(changing.find(text) && changing.find(text)->score == words.back().score);
        }
        if (round % 50 == 0) CHECK(spelled_out(changing) == spelled_out(nin::Dictionary(words)));
    }
    // Emptied, it works like a new one.
    for (const nin::Word& w : words) CHECK(changing.remove(w.text));
    CHECK(changing.words().empty());
    changing.add({.text = "again", .score = 9});
    CHECK(changing.find("again") && spelled_out(changing).size() == 1);
}

nin::Dictionary words() {
    std::istringstream list("the\t255\nthere\t240\nthree\t210\nhello\t170\nhell\t150\nworld\t215\nword\t210\nwould\t235\ngood\t225\n"
                            "god\t220\ngo\t240\nrare\t90\nrate\t200\ni\t255\t40\na\t250\nsee\t230\nyou\t250\nsoon\t200\nson\t205\n");
    return nin::Dictionary::load(list);
}

struct User {
    explicit User(bool auto_capitals = false) : composer(nin::make_qwerty(), words(), {}, {.auto_capitals = auto_capitals}) {}
    explicit User(nin::Dictionary words) : composer(nin::make_qwerty(), std::move(words), {}, {.auto_capitals = false}) {}

    nin::Composer composer;
    double now = 1000;

    std::vector<nin::Suggestion> type(const std::string& word, bool tap = false) {
        now += 0.6;
        auto events = gestures::swipe(word, {.tap = tap});
        for (auto& e : events) e.time += now;
        gestures::perform(composer.engine(), events);
        now = events.back().time;
        return composer.suggestions(10, now);
    }
    std::string best(const std::string& word, bool tap = false) {
        const auto all = type(word, tap);
        return all.empty() ? "" : all[0].text;
    }
    float score(const std::string& typed, const std::string& of) {
        const auto all = type(typed);
        composer.engine().clear();
        const auto it = std::find_if(all.begin(), all.end(), [&](const auto& s) { return s.text == of; });
        return it == all.end() ? 0 : it->score;
    }
    void wait(double seconds) { composer.update(now += seconds); }
};

void test_new_words() {
    User u;
    // Unknown words can be tapped, and then swiped.
    CHECK(u.best("zorblax", true) == "zorblax");
    u.composer.commit("zorblax", u.now);
    CHECK(u.best("zorblax") == "zorblax");
    u.composer.commit("zorblax", u.now);
    u.composer.delete_last(u.now);
    CHECK(u.composer.dictionary().find("zorblax"));
    // One that was only a mistake goes away again.
    u.type("qwx", true);
    u.composer.commit("qwx", u.now);
    CHECK(u.composer.dictionary().find("qwx"));
    u.composer.delete_last(u.now);
    u.wait(21);
    CHECK(!u.composer.dictionary().find("qwx") && u.composer.dictionary().find("zorblax"));
    // Swiping it again and again does it, too.
    for (int i = 0; i < 6; ++i) {
        u.type("zorblax");
        u.composer.commit("zorblax", u.now);
    }
    u.composer.delete_last(u.now);
    u.wait(30);
    CHECK(u.composer.dictionary().find("zorblax"));
    CHECK(u.best("hello", true) == "hello");
    u.composer.engine().clear();
}

void test_corrections() {
    User u;
    const auto ratio = [&](const char* text_before) {
        u.composer.set_text_before(text_before, u.now);
        return u.score("good", "good") / u.score("good", "god");
    };
    const auto rated = [&](const char* word) { return int(u.composer.dictionary().find(word)->score); };
    const float before = ratio("so ");
    CHECK(before > 0 && before < 1);
    const int good = rated("good"), god = rated("god");
    for (int i = 0; i < 3; ++i) {
        u.composer.set_text_before("so ", u.now);
        CHECK(!u.type("good").empty());
        u.composer.commit(u.composer.suggestions(1, u.now)[0].text, u.now);
        u.composer.replace_last("good", u.now);
        u.wait(5);
        CHECK(i || (rated("good") == good && rated("god") == god));  // not yet
        u.wait(3);
    }
    CHECK(rated("good") > good && rated("god") < god);
    // Here the word is "good", more so than elsewhere.
    const float here = ratio("so "), elsewhere = ratio("very ");
    CHECK(here > elsewhere * 1.05f && elsewhere > before);

    // Changing one's mind at once leaves no trace.
    const int there = rated("there"), three = rated("three");
    CHECK(u.best("there") == "there");
    u.composer.commit("there", u.now);
    u.composer.replace_last("three", u.now);
    u.composer.replace_last("there", u.now);
    u.wait(8);
    CHECK(rated("there") == there && rated("three") == three);

    // Deleting a word and picking another one of its suggestions is a correction as well.
    u.type("there");
    u.composer.commit("there", u.now);
    u.composer.delete_last(u.now);
    u.type("there");
    u.composer.commit("three", u.now);
    u.wait(8);
    CHECK(rated("there") < there && rated("three") > three);

    // A word that is rated low but picked on purpose
    u.type("rate");
    u.composer.commit("rare", u.now);
    u.wait(8);
    CHECK(rated("rare") > 90 + 30);
}

void test_phrases() {
    User u;
    for (int i = 0; i < 2; ++i) {
        for (const char* w : {"see", "you", "soon"}) {
            u.type(w);
            u.composer.commit(w, u.now);
        }
        u.composer.end_sentence('.', u.now);
        for (const char* w : {"hello", "world"}) {
            u.type(w);
            u.composer.commit(w, u.now);
        }
        u.composer.end_sentence('!', u.now);
    }
    u.composer.set_text_before("Hello world! See you ", u.now);
    const auto next = u.composer.next_phrases();
    CHECK(!next.empty() && next[0].words == std::vector<std::string>{"soon"});
    const float with = u.score("soon", "soon") / u.score("soon", "son");
    u.composer.set_text_before("a ", u.now);
    CHECK(u.composer.next_phrases().empty());
    const float without = u.score("soon", "soon") / u.score("soon", "son");
    CHECK(with > without * 1.05f);

    // All of it survives.
    std::stringstream file;
    u.composer.save(file);
    User other;
    other.composer.load(file);
    other.composer.set_text_before("see you ", other.now);
    const auto again = other.composer.next_phrases();
    CHECK(!again.empty() && again[0].words[0] == "soon");
    std::stringstream second;
    other.composer.save(second);
    CHECK(file.str() == second.str());
}

void test_completion() {
    User u;
    const auto completions = [&](const std::string& beginning, bool tap) {
        u.type(beginning, tap);
        std::vector<std::string> out;
        for (const nin::Completion& c : u.composer.completions(5, u.now)) out.push_back(c.text);
        u.composer.engine().clear();
        return out;
    };
    const auto position = [](const std::vector<std::string>& all, const char* word) { return std::find(all.begin(), all.end(), word) - all.begin(); };
    for (const bool tap : {false, true}) {
        const auto all = completions("wo", tap);
        CHECK(position(all, "would") < 5 && position(all, "world") < 5 && position(all, "good") == std::ssize(all));
        CHECK(position(all, "would") < position(all, "word"));  // the more common one
        // A word is not completed to itself.
        const auto rest = completions("word", tap);
        CHECK(position(rest, "word") == std::ssize(rest));
    }
    u.type("word");
    u.composer.commit("word", u.now);
    CHECK(position(completions("wo", true), "word") == 0);  // it was used just now
    u.composer.delete_last(u.now);
    CHECK(position(completions("wo", true), "word") == 0);
    CHECK(u.composer.completions(5, u.now).empty());  // nothing is typed

    nin::RecentWords recent;
    for (int i = 0; i < 40; ++i) recent.used("ab" + std::string(1, char('a' + i % 20)) + "de", i);
    CHECK(recent.find("a", 1, 40).size() == nin::RecentWords::kPerStem && recent.find("aba", 1, 40).size() == 1);
    std::stringstream file, again;
    recent.save(file);
    nin::RecentWords other;
    other.load(file);
    other.save(again);
    CHECK(again.str() == file.str() && other.find("ab", 1, 40).size() == nin::RecentWords::kPerStem);
}

void test_capitals() {
    User u(true);
    u.composer.set_text_before("", u.now);
    CHECK(u.best("hello") == "Hello");
    u.composer.commit("Hello", u.now);
    CHECK(u.best("world") == "world");
    u.composer.set_shift(nin::Shift::kNext);
    CHECK(u.composer.suggestions(1, u.now)[0].text == "World");
    u.composer.commit("World", u.now);
    CHECK(u.best("world") == "world");
    u.composer.set_shift(nin::Shift::kLock);
    CHECK(u.composer.suggestions(1, u.now)[0].text == "WORLD");
    u.composer.commit("WORLD", u.now);
    CHECK(u.best("word") == "WORD");
    u.composer.engine().clear();
    u.composer.set_shift(nin::Shift::kNone);
    CHECK(u.best("i", true) == "I");  // short words know their capitals even if they are tapped
    u.composer.commit("I", u.now);
    u.composer.end_sentence('.', u.now);
    CHECK(u.best("world") == "World");
    u.composer.engine().clear();

    // New words: the capital that starts a sentence is not part of them, others are.
    u.type("zorblax", true);
    u.composer.commit("Zorblax", u.now);
    CHECK(u.composer.dictionary().find("zorblax")->flags == 0);
    u.type("kowloon", true);
    u.composer.commit("Kowloon", u.now);
    CHECK(u.best("kowloon") == "Kowloon");
    u.composer.commit("Kowloon", u.now);
    u.type("nasa", true);
    u.composer.commit("NASA", u.now);
    CHECK(u.best("nasa") == "NASA");
    u.composer.commit("NASA", u.now);
    u.type("iphone", true);
    u.composer.commit("iPhone", u.now);
    CHECK(u.best("iphone") == "iPhone");
    u.composer.commit("iPhone", u.now);
    CHECK(u.composer.dictionary().find("IPHONE")->text == "iPhone");
    std::stringstream file;
    u.composer.save(file);
    User other;
    other.composer.load(file);
    other.composer.set_text_before("my ", other.now);
    CHECK(other.best("nasa") == "NASA");
    other.composer.commit("NASA", other.now);
    CHECK(other.best("iphone") == "iPhone");

    // Apostrophes are curly in the text and straight inside.
    std::istringstream list("it's\t230\t0\nin\t120\n");
    nin::Composer composer(nin::make_qwerty(), nin::Dictionary::load(list));
    composer.set_text_before("now ", 5);
    gestures::perform(composer.engine(), gestures::swipe("its", {}));
    CHECK(composer.suggestions(1, 5)[0].text == "it\xe2\x80\x99s");
    composer.commit("it\xe2\x80\x99s", 5);
    CHECK(composer.dictionary().words().size() == 2);

    CHECK(nin::as_word("\xc3\x89t\xc3\xa9").text == "\xc3\xa9t\xc3\xa9" && nin::as_word("\xc3\x89t\xc3\xa9").flags == nin::Word::kFirstCapital);
    CHECK(nin::upper("stra\xc3\x9f" "e \xd1\x91") == "STRA\xc3\x9f" "E \xd0\x81" && nin::lower("\xd0\x81") == "\xd1\x91");
}

const nin::Key& key_of(User& u, char letter) {
    const auto& keys = u.composer.engine().keyboard().keys;
    return *std::find_if(keys.begin(), keys.end(), [&](const nin::Key& k) { return k.letter == letter && k.right - k.left < 60; });
}

void tap(User& u, char key) {
    nin::SwipeEngine& engine = u.composer.engine();
    engine.down(5, key_of(u, key).center, u.now += 0.15);
    for (int i = 0; i < 4; ++i) engine.frame(u.now += 1.0 / 60, 1.0 / 60);
    engine.up(5, key_of(u, key).center, u.now);
}

// Holds a key and lifts the finger from the choice for `letter`; 0 to slide down and away.
bool hold(User& u, char key, char32_t letter) {
    nin::SwipeEngine& engine = u.composer.engine();
    const nin::Key* k = &key_of(u, key);
    u.now += 0.3;
    engine.down(5, k->center, u.now);
    const auto frame = [&] { engine.frame(u.now += 1.0 / 60, 1.0 / 60); };
    for (int i = 0; i < 15; ++i) frame();
    CHECK(!engine.held(5));
    for (int i = 0; i < 10; ++i) frame();
    CHECK(engine.held(5));
    nin::AccentChooser chooser(engine.keyboard(), *k, char32_t(key), nin::accents(char32_t(key)), {}, k->center);
    CHECK(chooser.selected() && chooser.selected()->letter == char32_t(key));
    const auto& all = chooser.choices();
    const auto want = std::find_if(all.begin(), all.end(), [&](const auto& c) { return c.letter == letter; });
    CHECK(!letter || want != all.end());
    const nin::Vec2 by = letter ? nin::Vec2{want->center.x - k->center.x, 3} : nin::Vec2{0, 70};
    for (int i = 1; i <= 12; ++i) {
        chooser.move(k->center + by * (float(i) / 12));
        chooser.frame(1.0 / 60);
        frame();
    }
    if (!chooser.selected()) {
        engine.cancel(5);
        return false;
    }
    CHECK(chooser.selected()->letter == letter);
    return engine.choose(5, chooser.selected()->letter, u.now);
}

void test_accents() {
    CHECK(nin::accents(U'n') == U"\u00f1\u0144" && nin::accents(U'N').empty() && nin::accents(U'q').empty());
    CHECK(nin::accents(U'a', U"\u00e1\u00e9")[0] == U'\u00e1' && nin::accents(U'a', U"\u00e1").size() == nin::accents(U'a').size());
    CHECK(nin::accents(U'a', U"\u00e5\u00e1").starts_with(U"\u00e5\u00e1\u00e4"));
    CHECK(nin::accents(U'a', U"\u1ea3")[0] == U'\u1ea3' && nin::accents(U'a').find(U'\u1ea3') == std::u32string::npos);

    const auto spell = [&](User& u, std::initializer_list<std::pair<char, char32_t>> letters) {
        for (const auto& [key, accent] : letters) {
            const bool typed = accent ? hold(u, key, accent) : (tap(u, key), true);
            CHECK(typed);
        }
        const auto all = u.composer.suggestions(5, u.now);
        return all.empty() ? "" : all[0].text;
    };
    std::istringstream list("ano\t200\na\u00f1o\t150\nesta\t220\nest\u00e1\t150\ncafe\t120\nno\t240\nstra\u00dfe\t150\nstrap\t150\n");
    User es(nin::Dictionary::load(list));
    CHECK(nin::accented_letters(es.composer.dictionary()) == U"\u00df\u00e1\u00f1" && nin::accented_letters(words()).empty());
    CHECK(spell(es, {{'a', 0}, {'n', U'\u00f1'}, {'o', 0}}) == "a\u00f1o");
    es.composer.clear();
    CHECK(spell(es, {{'e', 0}, {'s', 0}, {'t', 0}, {'a', U'\u00e1'}}) == "est\u00e1");
    es.composer.clear();
    // Without the accent, the more common word
    CHECK(spell(es, {{'e', 0}, {'s', 0}, {'t', 0}, {'a', 0}}) == "esta");
    es.composer.clear();
    // A word nobody knows is typed as it is, even next to one that is like it.
    CHECK(spell(es, {{'c', 0}, {'a', 0}, {'f', 0}, {'e', U'\u00e9'}}) == "caf\u00e9");
    es.composer.commit("caf\u00e9", es.now);
    CHECK(es.composer.dictionary().find("caf\u00e9"));
    // The dictionary has a letter of its own for this one.
    CHECK(spell(es, {{'s', 0}, {'t', 0}, {'r', 0}, {'a', 0}, {'s', U'\u00df'}, {'e', 0}}) == "stra\u00dfe");
    es.composer.clear();
    // Capitals, and taking it back
    es.composer.set_shift(nin::Shift::kNext);
    CHECK(spell(es, {{'e', U'\u00e9'}}) == "\u00c9");
    CHECK(es.composer.undo() && es.composer.suggestions(1, es.now).empty());
    // Away from the choices nothing is typed; symbols are left to the caller.
    CHECK(!hold(es, 'e', 0) && es.composer.engine().strokes().empty() && !es.composer.engine().touching());
    es.composer.engine().down(1, key_of(es, 'e').center, es.now);
    CHECK(!es.composer.engine().choose(1, U'3', es.now) && !es.composer.engine().touching() && es.composer.engine().strokes().empty());
    // One finger must not hold a key while another one types.
    es.composer.engine().down(1, key_of(es, 'e').center, es.now);
    es.composer.engine().down(2, key_of(es, 'o').center, es.now);
    for (int i = 0; i < 40; ++i) es.composer.engine().frame(es.now += 1.0 / 60, 1.0 / 60);
    CHECK(!es.composer.engine().held(1) && !es.composer.engine().held(2));
}

void test_ratings() {
    User u;
    const auto rated = [&](const char* w) { const nin::Word* known = u.composer.dictionary().find(w); return known ? int(known->score) : -1; };
    nin::WordLearner& words = u.composer.words();
    const auto best = [](User& u, const char* w, bool tap = false) {
        u.composer.clear();
        return u.best(w, tap);
    };
    words.vote("god", -nin::WordLearner::kVote);
    CHECK(rated("god") == 194 && rated("good") == 225);
    words.favor("rare");
    words.favor("the");
    CHECK(rated("rare") == 191 && rated("the") == 255);
    CHECK(best(u, "rate") == "rate");
    words.exile("rate");
    CHECK(rated("rate") == 0 && best(u, "rate") == "rare");
    words.learn("NASA");
    words.learn("Hello");
    CHECK(best(u, "nasa", true) == "NASA" && best(u, "hello") == "Hello" && rated("hello") == 170);
    words.vote("zorblax", nin::WordLearner::kVote);  // nobody knew it
    CHECK(rated("zorblax") > 127 && !words.pending("zorblax"));
    // Typing does not change what the user said.
    words.corrected("good", "god", u.now);
    u.wait(8);
    CHECK(rated("god") == 194 && rated("good") < 225);
    std::stringstream file;
    u.composer.save(file);
    User later;
    later.composer.load(file);
    CHECK(best(later, "rate") == "rare" && best(later, "hello") == "Hello" && best(later, "nasa", true) == "NASA");
    later.composer.words().corrected("good", "god", later.now);
    later.wait(8);
    CHECK(int(later.composer.dictionary().find("god")->score) == 194);
}

// "be" and "a" are tapped, and a third word starts with something that may be a tap as well.
void test_third_word() {
    std::istringstream list("be\t240\na\t250\nbra\t200\nlittle\t220\nlet\t200\nbeat\t200\n");
    User u(nin::Dictionary::load(list));
    nin::EngineOptions& options = u.composer.engine().options();
    options.breaks.at_pauses = true;
    options.breaks.pause = 0.09f;
    for (const bool settle : {false, true}) {
        options.breaks.settle = settle;
        for (const auto& [key, pause] : {std::pair{'b', 1.0}, {'e', 0.0}, {'a', 0.3}}) u.now += pause, tap(u, key);
        CHECK(u.composer.suggestions(1, u.now)[0].text == "be a");
        const nin::Vec2 l = key_of(u, 'l').center;
        CHECK(!u.composer.first_word_done(l, u.now + 0.05));
        u.now += 0.2;
        CHECK(!u.composer.engine().starts_new_word(l, u.now) && u.composer.first_word_done(l, u.now) == settle);
        if (settle) {
            CHECK(u.composer.suggestions(1, u.now)[0].text == "be");
            u.composer.commit("be", u.now);
            CHECK(u.composer.suggestions(1, u.now)[0].text == "a" && u.composer.engine().strokes().size() == 1);
            CHECK(!u.composer.first_word_done(l, u.now));
        }
        u.composer.clear();
    }
}

void test_choices() {
    User u;
    u.composer.set_text_before("", u.now);
    for (const char* w : {"so", "good", "hello"}) {
        u.type(w, true);
        u.composer.commit(w, u.now);
    }
    u.composer.set_text_before("so go", u.now);  // the cursor went into "good"
    const auto all = u.composer.suggestions_for("good");
    CHECK(!all.empty() && all[0].text == "good");
    CHECK(u.composer.suggestions_for("hello")[0].text == "hello" && u.composer.suggestions_for("day").empty());
    const auto rated = [&](const char* w) { return u.composer.dictionary().find(w)->score; };
    const int good = rated("good"), god = rated("god");
    u.composer.replace("good", "god", u.now);
    CHECK(u.composer.suggestions_for("good").empty() && u.composer.suggestions_for("god")[0].text == "god");
    CHECK(u.composer.suggestions_for("god").size() >= all.size());
    u.wait(8);
    CHECK(rated("good") <= good && rated("god") > god);
    // Counts in the place where it was.
    u.composer.set_text_before("so ", u.now);
    const float corrected = u.score("good", "god") / u.score("good", "good");
    u.composer.set_text_before("no ", u.now);
    CHECK(corrected > u.score("good", "god") / u.score("good", "good"));
}

void test_misreadings() {
    User u;
    u.composer.set_text_before("so ", u.now);
    const auto misread = [&] {
        const std::string out = u.best("rate");
        u.composer.commit(out, u.now);
        u.composer.delete_last(u.now);
        CHECK(u.best("soon", true) == "soon");
        u.composer.commit("soon", u.now);
        u.wait(8);
        return out;
    };
    CHECK(misread() == "rate" && misread() == "rate");
    CHECK(u.best("rate") == "rate");  // that is too common to be doubted, but not this one
    u.composer.clear();
    std::istringstream list("rate\t150\nsoon\t200\nhello\t170\n");
    nin::Composer doubtful(nin::make_qwerty(), nin::Dictionary::load(list), {}, {.auto_capitals = false});
    std::stringstream file;
    u.composer.save(file);
    doubtful.load(file);
    const auto best = [&](double now) {
        doubtful.clear();
        auto events = gestures::swipe("rate", {});
        for (auto& e : events) e.time += now;
        gestures::perform(doubtful.engine(), events);
        return doubtful.suggestions(3, now + 1);
    };
    const auto offered = best(2000);
    CHECK(offered.size() > 1 && offered[0].text == "soon" && offered[1].text == "rate");
    doubtful.commit("rate", 2001);  // so it was meant this time
    doubtful.update(2010);
    CHECK(best(2020)[0].text == "rate");
}

void test_backspace() {
    // The last letter of a word that was tapped wrong
    User u;
    CHECK(u.best("wprld", true) == "world");
    CHECK(!u.composer.suggestions(10, u.now).empty());
    for (int i = 0; i < 4; ++i) CHECK(u.composer.undo());
    CHECK(u.composer.engine().strokes().size() == 1);
    auto rest = gestures::swipe("ptld", {.tap = true});
    for (auto& e : rest) e.time += u.now + 0.3;
    gestures::perform(u.composer.engine(), rest);
    u.now = rest.back().time;
    CHECK(u.composer.suggestions(1, u.now)[0].text == "wptld");  // meant, as it was corrected
    u.composer.commit("wptld", u.now);
    CHECK(!u.composer.undo());
    CHECK(u.best("wprld", true) == "world");
    CHECK(u.composer.undo());
    u.composer.clear();
    CHECK(u.best("wprld", true) == "world");  // a new word
    u.composer.clear();
    // Two fingers at once go together.
    u.type("world");
    CHECK(u.composer.undo() && u.composer.engine().strokes().empty() && !u.composer.undo());

    std::string did;
    nin::BackspaceKey key(100);
    const auto act = [&](nin::BackspaceKey::Action a) {
        did += a == nin::BackspaceKey::Action::kDeleteWord ? 'W' : a == nin::BackspaceKey::Action::kDeleteLetter ? 'L' : 'R';
    };
    const auto drag = [&](nin::Vec2 from, nin::Vec2 to) {
        for (int i = 1; i <= 50; ++i) key.move(nin::lerp(from, to, float(i) / 50), act);
    };
    key.down({500, 500});
    key.move({498, 500}, act);
    key.up(act);
    CHECK(did == "W");
    did.clear();
    key.down({500, 500});
    drag({500, 500}, {340, 500});
    CHECK(did == "LLL");
    drag({340, 500}, {450, 500});
    CHECK(did == "LLLRR" || did == "LLLR");
    did.clear();
    drag({450, 500}, {450, 400});  // up
    drag({450, 400}, {300, 400});
    CHECK(did.find('W') != std::string::npos && did.find('L') == std::string::npos);
    key.up(act);
    did.clear();
    key.down({0, 0});
    std::vector<int> at;
    for (int ms = 0; ms < 2000; ms += 10) {
        const size_t before = did.size();
        key.frame(0.01, act);
        if (did.size() > before) at.push_back(ms);
    }
    key.up(act);
    CHECK(at.size() > 9 && at[0] >= 490 && at[0] < 520 && at[1] - at[0] > at[5] - at[4]);
    CHECK(did.size() == at.size());  // none for lifting
}

void test_cursor() {
    std::string did;
    nin::CursorDrag cursor({500, 500}, 100, 120);
    nin::Vec2 at{500, 500};
    const auto drag = [&](nin::Vec2 by) {
        did.clear();
        for (int i = 0; i < 50; ++i) cursor.move(at = at + by * 0.02f, [&](nin::CursorDrag::Step s) { did += "lrud"[int(s)]; });
        return did;
    };
    CHECK(drag({-110, 0}) == "lllll");
    CHECK(drag({110, 10}).find_first_not_of('r') == std::string::npos && did.size() >= 4);
    CHECK(drag({0, 130}).find_first_not_of('d') == std::string::npos && did.size() == 2);
    CHECK(drag({5, -130}).find('u') != std::string::npos);
}

// Contractions with the apostrophe key right of the l
void test_apostrophes() {
    std::vector<nin::Word> words;
    for (const char* w : {"it's", "its", "la", "a", "well", "we'll", "don't", "dint"}) words.push_back({w, 200, 0});
    const nin::Dictionary dictionary(words);
    const auto swiped = [&](std::string_view word, bool taps) {
        nin::Composer composer(nin::make_qwerty(), dictionary);
        composer.set_text_before("so ", 90);  // no start of a sentence
        double time = 100;
        nin::Vec2 at{}, before{};
        for (size_t i = 0; i < word.size(); ++i) {
            for (const nin::Key& k : composer.engine().keyboard().keys)
                if (k.top >= 54 && k.letter == nin::dictionary_letter(char32_t(word[i]))) at = k.center;  // the last one is no shift key
            if (taps || !i) composer.engine().down(0, at, time);
            else for (int step = 1; step <= 10; ++step) composer.engine().move(0, lerp(before, at, float(step) / 10), time += 0.01);
            before = at;
            time += 0.03;
            if (taps || i + 1 == word.size()) composer.engine().up(0, at, time);
            time += taps ? 0.1 : 0;
        }
        const auto all = composer.suggestions(1, time);
        return all.empty() ? std::string() : nin::straight(all[0].text);
    };
    for (const char* w : {"it's", "don't", "we'll"}) CHECK(swiped(w, true) == w);
    for (const char* w : {"it's", "don't", "its"}) CHECK(swiped(w, false) == w);
    CHECK(swiped("'s", true) == "'s");  // and not "la", a key further
    CHECK(swiped("'re", true) == "'re");

    nin::Spacing spacing;
    CHECK(spacing.word("", "John").insert == "John");
    CHECK(!spacing.space_before_word("John", "\u2019s") && spacing.space_before_word("John", "'cause"));
    CHECK(spacing.word("John", "'s").insert == "'s");
}

void test_spacing() {
    nin::Spacing spacing;
    std::string text;
    double now = 0;
    const auto apply = [&](const nin::Spacing::Edit& e) {
        for (int i = 0; i < e.remove; ++i) text.pop_back();
        text += e.insert;
    };
    // Words in brackets, everything else a key at a time; "_" is a space and "~" a pause.
    const auto type = [&](const char* keys) {
        spacing.reset();
        text.clear();
        for (const char* k = keys; *k; ++k) {
            now += 0.2;
            if (*k == '[') {
                std::string word;
                while (*++k != ']') word += *k;
                apply(spacing.word(text, word));
            } else if (*k == '_') {
                apply(spacing.space(text, now));
            } else if (*k == '~') {
                now += 1;
            } else {
                apply(spacing.character(text, char32_t(*k)));
            }
        }
        return nin::straight(text);
    };
    CHECK(type("[Hello],[you]![How][are][you]?") == "Hello, you! How are you?");
    CHECK(type("[Hello]_,[you]") == "Hello, you");
    CHECK(type("[one]_[two]~_[three]") == "one two three");
    CHECK(type("[one]__[two]") == "one. two");
    CHECK(type("[one]_~_[two]") == "one  two");
    CHECK(type("[one],__[two]") == "one,  two");
    CHECK(type("[pi]3.14[or][so]") == "pi 3.14 or so");
    CHECK(type("[at]10:30,[yes],5") == "at 10:30, yes, 5");
    CHECK(type("[twenty]-[one]") == "twenty-one");
    CHECK(type("[he][said]\"[no]\"[and][left]") == "he said \"no\" and left");
    CHECK(type("[one]([two])[three]") == "one (two) three");
    CHECK(type("[a][b]\n[c]") == "a b\nc");
    CHECK(type("'[tis]") == "'tis" && text.starts_with("\u2018"));
    CHECK(type("[dogs]'[s]") == "dogs's" && !text.starts_with("\u2018"));
    text = "typed elsewhere";
    spacing.reset();
    CHECK(spacing.word(text, "s") == (nin::Spacing::Edit{0, "s"}) && spacing.pending());
}

void test_tokens() {
    using T = std::vector<std::string>;
    CHECK(nin::PhraseHistory::tokens("it's a well-known fact... right?!  yes") == (T{"it's", "a", "well-known", "fact", ".", "right", "?", "yes"}));
    CHECK(nin::PhraseHistory::tokens("") == T{} && nin::PhraseHistory::tokens("...") == T{});
    CHECK(nin::PhraseHistory::tokens("caf\xc3\xa9, no") == (T{"caf\xc3\xa9", "no"}));
}

}  // namespace

int main() {
    test_dictionary();
    test_new_words();
    test_corrections();
    test_phrases();
    test_completion();
    test_capitals();
    test_accents();
    test_ratings();
    test_third_word();
    test_choices();
    test_misreadings();
    test_backspace();
    test_cursor();
    test_spacing();
    test_apostrophes();
    test_tokens();
    printf(failures ? "%d failures\n" : "ok\n", failures);
    return failures != 0;
}
