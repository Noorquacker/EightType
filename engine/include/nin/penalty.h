// Multipliers applied to a candidate when the time order of its letters disagrees with the touches.
#pragma once
#include "nin/geometry.h"

namespace nin {

// The candidate steps back in time from `last` to `now` (seconds). Unless `strict`, 0.1 s are free.
float backtravel_multiplier(double now, double last, bool strict);
float mild_backtravel_multiplier(double now, double last);  // calculate_strict_backtravel_mult
// The touch itself started before the previous letter's touch.
float backtouch_multiplier(double now, double last);

float markov_multiplier(float probability);

// Number of points around a letter the trie coverage check looks at, by word length.
int trie_check_look_buffer(int length);
struct TrieCheckRange {
    int from, to;
};
TrieCheckRange trie_check_range(int count, float fraction, int look_buffer);

// Finger movement between two consecutive letters, to compare with the vector between their keys.
struct SlideDeltas {
    Vec2 first, second;
};
SlideDeltas slide_deltas(bool different_touch, bool from_slides, Vec2 from, bool to_slides, Vec2 to, Vec2 to_alt);

}  // namespace nin
