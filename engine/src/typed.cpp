#include "nin/typed.h"

#include <algorithm>

#include "nin/text.h"
#include "nin/tuning.h"

namespace nin {

TypedText typed_text(std::span<const Stroke> strokes, const KeyboardGeometry& keyboard) {
    TypedText typed;
    // The strokes come in the order they ended; equal times keep it.
    for (const Stroke& s : strokes) {
        typed.slid += s.points.empty() ? 0.0f : s.points.back().arc_index;
        const int key = keyboard.find_key(int(s.up_pos.x), int(s.up_pos.y));
        const bool two_letters = s.points.size() > 2 || (s.points.size() == 2 && s.points[0].next_pair_mult > 0.85f);
        if (key < 0 || (!s.is_simple_tap(keyboard) && two_letters)) return {};
        const int letter = keyboard.keys[size_t(key)].letter;
        if (letter <= 0) return {};
        const int accented = s.points.empty() || s.points.back().keys.empty() ? 0 : s.points.back().keys.back().altness;
        if (accented) append_char(typed.text, char32_t(accented));
        else typed.text += letter == kWildcard ? '\'' : char(letter);
    }
    return typed;
}

float typed_score(const TypedText& typed, bool rated_low, float best) {
    if (typed.text.empty()) return 0;
    if (rated_low) return std::max(best + -0.01f, 0.01f);
    const auto length = float(typed.text.size());
    // Long words may be tapped more carelessly.
    float score = 0.5f * tuning::Moopad_syncPredictedText_2(typed.slid - tuning::Moopad_syncPredictedText_1(length)) * 10.0f;
    if (typed.text.size() == 1) score = score * 0.5f;
    return std::max(score, best + -0.01f);
}

}  // namespace nin
