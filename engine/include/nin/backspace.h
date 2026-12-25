// The backspace key as a gesture (BackspaceTouchHandler):
// - a tap deletes a word, or takes back the last strokes of the one being typed
// - holding it deletes word after word, faster and faster
// - dragging to the left deletes letters, for each half of a key's width; to the right brings them back
// - dragging up as well makes these whole words, down again letters
#pragma once
#include <functional>

#include "nin/geometry.h"

namespace nin {

class BackspaceKey {
public:
    enum class Action { kDeleteWord, kDeleteLetter, kRestore };

    // Called for every step
    using Act = std::function<void(Action)>;

    // `key_width` in the unit of the positions.
    explicit BackspaceKey(float key_width) : half_key_(key_width * 0.5f) {}

    void down(Vec2 pos);
    void move(Vec2 pos, const Act& act);
    void up(const Act& act);
    void cancel() { down_ = false; }
    void frame(double elapsed, const Act& act);  // seconds

private:
    float half_key_;
    bool down_ = false, dragged_ = false, acted_ = false, whole_words_ = false;
    Vec2 last_, start_, direction_;
    float way_ = 0;    // half keys to the left that are not used up
    float climb_ = 0;  // recent movement upwards
    double held_ = 0;
    int repeats_ = 0;
};

}  // namespace nin
