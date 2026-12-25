#include "nin/cursor.h"

#include <cmath>

namespace nin {

void CursorDrag::move(Vec2 pos, const std::function<void(Step)>& act) {
    const Vec2 d = pos - last_;
    last_ = pos;
    direction_ = direction_ * 0.7f + d * 0.3f;
    // One direction at a time; what is left of the other one fades.
    if (std::fabs(direction_.x) > std::fabs(direction_.y)) {
        across_ += d.x / letter_;
        down_ *= 0.97f;
    } else {
        down_ += d.y / line_;
        across_ *= 0.97f;
    }
    for (; across_ < -1; across_ += 1) act(Step::kLeft);
    for (; across_ > 1; across_ -= 1) act(Step::kRight);
    for (; down_ < -1; down_ += 1) act(Step::kUp);
    for (; down_ > 1; down_ -= 1) act(Step::kDown);
}

}  // namespace nin
