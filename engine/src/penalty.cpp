#include "nin/penalty.h"

#include <algorithm>

#include "nin/tuning.h"

namespace nin {

float backtravel_multiplier(double now, double last, bool strict) {
    double back = last - now;
    if (!strict) back -= 0.1;
    return tuning::calculate_backtravel_mult(float(back));
}

float mild_backtravel_multiplier(double now, double last) {
    return tuning::calculate_strict_backtravel_mult(float(last - now));
}

float backtouch_multiplier(double now, double last) { return tuning::calculate_backtouchtravel_mult(float(last - now)); }

float markov_multiplier(float probability) { return tuning::convertMarkovScoreToMultiplier(probability * 10000.0f); }

int trie_check_look_buffer(int length) {
    constexpr int by_length[] = {0, 1, 1, 1, 2, 2, 2, 3, 3, 3};
    return length >= 1 && length <= 10 ? by_length[length - 1] : 4;
}

TrieCheckRange trie_check_range(int count, float fraction, int look_buffer) {
    int i = int(float(count - 1) * fraction);
    if (i >= count) i = count - 1;
    return {std::max(i - look_buffer, 0), std::min(i + look_buffer + 1, count)};
}

SlideDeltas slide_deltas(bool different_touch, bool from_slides, Vec2 from, bool to_slides, Vec2 to, Vec2 to_alt) {
    const Vec2 direct = to - from;
    // The alternative end only counts for an unsliding target, coming from an unsliding letter or another touch.
    if (!to_slides && (!from_slides || different_touch)) return {direct, to_alt - from};
    return {direct, direct};
}

}  // namespace nin
