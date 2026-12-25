#include "nin/backspace.h"

#include <cmath>

namespace nin {

void BackspaceKey::down(Vec2 pos) {
    down_ = true;
    dragged_ = acted_ = whole_words_ = false;
    last_ = start_ = pos;
    direction_ = {};
    way_ = climb_ = 0;
    held_ = 0;
    repeats_ = 0;
}

void BackspaceKey::move(Vec2 pos, const Act& act) {
    if (!down_) return;
    const Vec2 d = pos - last_;
    last_ = pos;
    dragged_ |= distance(pos, start_) > half_key_ * 0.5f;  // so held no longer
    direction_ = direction_ * 0.7f + d * 0.3f;
    way_ -= d.x / half_key_;
    if (std::fabs(direction_.x) < std::fabs(direction_.y)) {
        way_ *= 0.8f;  // going up is not going left
        climb_ += -d.y / half_key_ * 2.7f;
    } else {
        climb_ *= 0.7f;
    }
    if (std::fabs(climb_) > 1) {
        whole_words_ = climb_ > 0;
        climb_ = 0;
    }
    for (; way_ < -1; way_ += 1) act(Action::kRestore);
    for (; way_ > 1; way_ -= 1) {
        act(whole_words_ ? Action::kDeleteWord : Action::kDeleteLetter);
        acted_ = true;
    }
}

void BackspaceKey::up(const Act& act) {
    if (down_ && !acted_ && !dragged_) act(Action::kDeleteWord);
    down_ = false;
}

void BackspaceKey::frame(double elapsed, const Act& act) {
    if (!down_ || dragged_) return;
    held_ += elapsed * 2 * (repeats_ == 0 ? 1 : repeats_ < 3 ? 2 : 4);
    if (held_ <= 1) return;
    held_ -= 1;
    ++repeats_;
    act(Action::kDeleteWord);
    acted_ = true;
}

}  // namespace nin
