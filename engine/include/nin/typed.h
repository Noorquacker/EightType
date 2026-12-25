// The letters that were tapped, taken literally: a word nobody taught the keyboard can only be typed this way.
#pragma once
#include <span>
#include <string>

#include "nin/keys.h"
#include "nin/timeline.h"

namespace nin {

struct TypedText {
    std::string text;  // empty if a stroke slides over several keys
    float slid = 0;    // units the fingers moved while touching
};

// (mootouchlist_getExplicitResult)
TypedText typed_text(std::span<const Stroke> strokes, const KeyboardGeometry& keyboard);

// The score it competes with against the words of a search (Moopad::syncPredictedText). Up to 5, or `best`, the score of the
// best word, minus a bit: it is always among the first two. A known word that is rated low should not win by being tapped.
float typed_score(const TypedText& typed, bool rated_low, float best);
constexpr float kSurelyTyped = 999;  // if the last strokes make no sense otherwise (SwipeEngine::sensible_strokes)

}  // namespace nin
