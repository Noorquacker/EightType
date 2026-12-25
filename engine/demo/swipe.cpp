// Swipes words with simulated fingers and shows what the engine makes of them.
//
//     swipe words.tsv hello keyboard       the best five candidates of each word
//     swipe words.tsv --random 1000        how many of 1000 random words come out right, and how long that takes
//
// words.tsv: app/src/main/assets/words.tsv, or see Dictionary::load.
#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <random>

#include "gestures.h"
#include "nin/engine.h"

using Clock = std::chrono::steady_clock;

static double ms_since(Clock::time_point t) { return std::chrono::duration<double, std::milli>(Clock::now() - t).count(); }

int main(int argc, char** argv) {
    if (argc < 3) {
        fprintf(stderr, "usage: %s <words.tsv> <word>... | --random <count>\n", argv[0]);
        return 2;
    }
    std::ifstream file(argv[1]);
    const auto loading = Clock::now();
    const nin::Dictionary dictionary = nin::Dictionary::load(file);
    if (dictionary.words().empty()) {
        fprintf(stderr, "%s: no words\n", argv[1]);
        return 1;
    }
    printf("%zu words, %zu nodes, loaded in %.0f ms\n", dictionary.words().size(), dictionary.node_count(), ms_since(loading));
    nin::SwipeEngine engine(nin::make_qwerty(), dictionary);

    if (strcmp(argv[2], "--random") != 0) {
        for (int i = 2; i < argc; ++i) {
            gestures::perform(engine, gestures::swipe(argv[i], {}));
            const auto start = Clock::now();
            const auto candidates = engine.candidates(5);
            printf("%s (%.2f ms):", argv[i], ms_since(start));
            for (const auto& c : candidates) printf("  %s %.2f", c.text.c_str(), double(c.score));
            printf("\n");
            engine.clear();
        }
        return 0;
    }

    std::vector<std::string> words;
    std::mt19937 rng(1);
    for (const int count = argc > 3 ? atoi(argv[3]) : 1000; int(words.size()) < count;) {
        const std::string& w = dictionary.words()[rng() % dictionary.words().size()].text;
        if (std::all_of(w.begin(), w.end(), [](char c) { return c >= 'a' && c <= 'z'; })) words.push_back(w);
    }
    const struct {
        const char* name;
        gestures::Style style;
    } styles[] = {{"one finger", {.two_fingers = false}}, {"two fingers", {}}, {"two fingers, fast", {.letter_time = 0.07}}, {"taps", {.tap = true}}};
    for (auto [name, style] : styles) {
        int first = 0, among_three = 0;
        std::vector<double> times;
        double sampling = 0;
        for (size_t i = 0; i < words.size(); ++i) {
            style.seed = unsigned(i + 1);
            const auto events = gestures::swipe(words[i], style);
            auto start = Clock::now();
            gestures::perform(engine, events);
            sampling += ms_since(start);
            start = Clock::now();
            const auto candidates = engine.candidates(3);
            times.push_back(ms_since(start));
            engine.clear();
            first += !candidates.empty() && candidates[0].text == words[i];
            among_three += std::any_of(candidates.begin(), candidates.end(), [&](const auto& c) { return c.text == words[i]; });
        }
        std::sort(times.begin(), times.end());
        const auto percent = [&](int n) { return 100.0 * n / double(words.size()); };
        printf("%-18s first %5.1f %%  in three %5.1f %%  search median %.2f ms, 99th percentile %.2f ms  touches %.2f ms per word\n",
               name, percent(first), percent(among_three), times[times.size() / 2], times[times.size() * 99 / 100], sampling / double(words.size()));
    }
}
