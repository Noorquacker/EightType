// Checks that need nothing of the original: swiped words come out right.
#include <cstdio>
#include <sstream>

#include "gestures.h"

static int failures = 0;
#define CHECK(condition) \
    if (!(condition)) printf("%s:%d: %s\n", __FILE__, __LINE__, #condition), ++failures

static std::string best(nin::SwipeEngine& engine, const std::string& word, gestures::Style style) {
    gestures::perform(engine, gestures::swipe(word, style));
    CHECK(!engine.touching());
    const auto candidates = engine.candidates(1);
    engine.clear();
    return candidates.empty() ? "" : candidates[0].text;
}

int main() {
    std::istringstream list(
        "the\t255\nthere\t240\nthree\t210\nthey\t235\nthen\t225\nhello\t170\nhelp\t200\nhell\t150\nheld\t160\nworld\t215\n"
        "word\t210\nwould\t235\nkeyboard\t150\nswipe\t120\nstop\t190\nshop\t180\nstep\t185\npeople\t230\npurple\t140\n"
        "good\t225\ngod\t120\ngoods\t150\nletter\t190\nlater\t200\nbetter\t215\nbutter\t160\nquick\t170\nbrown\t165\nfox\t140\n"
        "jumps\t120\nover\t225\nlazy\t130\ndog\t180\nit's\t220\nits\t225\ncan't\t215\na\t250\ni\t255\n\nbroken line\n");
    const nin::Dictionary dictionary = nin::Dictionary::load(list);
    CHECK(dictionary.words().size() == 38);
    nin::SwipeEngine engine(nin::make_qwerty(), dictionary);
    CHECK(engine.candidates(5).empty());

    for (const char* word : {"the", "hello", "world", "keyboard", "stop", "letter", "good", "quick", "brown", "purple"})
        for (const gestures::Style& style : {gestures::Style{.two_fingers = false}, gestures::Style{}, gestures::Style{.letter_time = 0.07}, gestures::Style{.tap = true}}) {
            const std::string got = best(engine, word, style);
            if (got != word) printf("%s with %s%s: got \"%s\"\n", word, style.two_fingers ? "two fingers" : "one finger", style.tap ? ", tapped" : "", got.c_str()), ++failures;
        }
    // Apostrophes need not be swiped.
    CHECK(best(engine, "cant", {}) == "can't");

    // Two words, with a tap that misses the space bar or with a pause
    const auto pair = [&](double pause, bool tap) {
        auto events = gestures::swipe("good", {});
        const double end = events.back().time;
        if (tap) for (gestures::Event e : gestures::tap({540, 640}, end + 0.08)) events.push_back(e);
        for (gestures::Event e : gestures::swipe("word", {.seed = 2})) e.time += end + pause, events.push_back(e);
        gestures::perform(engine, events);
        const auto candidates = engine.candidates(1);
        engine.clear();
        return candidates.empty() ? "" : candidates[0].text;
    };
    CHECK(pair(0.2, true) == "good word");
    CHECK(pair(0.35, false) != "good word");
    engine.options().breaks.at_pauses = true;
    CHECK(pair(0.35, false) == "good word");
    CHECK(best(engine, "good", {.letter_time = 0.3, .tap = true}) == "good");  // an even pace is no pause
    CHECK(!engine.starts_new_word({27, 81}, 5) && !engine.finished_by_pause(60));  // no word yet
    gestures::perform(engine, gestures::swipe("good", {}));
    CHECK(!engine.starts_new_word({27, 81}, 0.6) && engine.starts_new_word({27, 81}, 3));
    CHECK(!engine.finished_by_pause(1) && engine.finished_by_pause(60));
    engine.clear();
    // After a tap it takes a swipe, or a longer pause.
    engine.options().breaks.pause = 0.09f;
    double now = 0;
    const auto stroke = [&](nin::Vec2 from, nin::Vec2 to) {
        engine.down(1, from, now);
        for (int i = 1; i <= 9; ++i) {
            engine.move(1, nin::lerp(from, to, float(i) / 9), now);
            engine.frame(now += 1.0 / 60, 1.0 / 60);
        }
        engine.up(1, to, now);
        now += 0.2;
        return engine.started_new_word();
    };
    CHECK(!stroke({405, 81}, {405, 81}) && !engine.starts_new_word({48, 135}, now) && engine.starts_new_word({48, 135}, now + 0.3));
    CHECK(!stroke({48, 135}, {48, 135}) && engine.strokes().size() == 2);
    CHECK(stroke({48, 135}, {432, 189}) && engine.strokes().size() == 2);
    engine.next_word();
    CHECK(engine.strokes().size() == 1 && !engine.started_new_word() && engine.starts_new_word({48, 135}, now));
    engine.clear();
    CHECK(engine.strokes().empty());
    // Who taps slowly and evenly is not interrupted.
    for (int i = 0; i < 4; ++i, now += 0.5) {
        CHECK(engine.starts_new_word({48, 135}, now) == (i == 1 || i == 2));
        stroke({48, 135}, {48, 135});
    }
    CHECK(!engine.starts_new_word({48, 135}, now) && !engine.finished_by_pause(now + 60));
    engine.options().breaks.pause = 0.25f;
    engine.clear();
    engine.options().breaks.at_pauses = false;

    // A touch that goes on is not part of the word yet, a cancelled one never is.
    engine.down(1, {27, 81}, 0);
    CHECK(engine.touching() && engine.strokes().empty());
    engine.cancel(1);
    CHECK(!engine.touching() && engine.candidates(1).empty());
    engine.up(1, {27, 81}, 0.1);  // nobody is there
    CHECK(engine.strokes().empty());

    // Learning
    nin::Dictionary changing = dictionary;
    CHECK(changing.set_score("shop", 255));
    CHECK(!changing.set_score("shoppe", 255));

    // Without words
    nin::Dictionary own;
    CHECK(!own.find("shop"));
    nin::SwipeEngine blank(nin::make_qwerty(), own);
    CHECK(best(blank, "shop", {}).empty());
    own.add({"shop", 200});
    CHECK(best(blank, "shop", {}) == "shop");

    printf(failures ? "%d failures\n" : "ok\n", failures);
    return failures != 0;
}
