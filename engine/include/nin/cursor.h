// Moving the cursor by dragging, from the space bar for example (BackSelHandler).
#pragma once
#include <functional>

#include "nin/geometry.h"

namespace nin {

class CursorDrag {
public:
    enum class Step { kLeft, kRight, kUp, kDown };

    // The size of a letter's key, in the unit of the positions.
    CursorDrag(Vec2 start, float key_width, float key_height) : last_(start), letter_(key_width * 0.2f), line_(key_height * 0.5f) {}

    void move(Vec2 pos, const std::function<void(Step)>& act);

private:
    Vec2 last_, direction_;
    float letter_, line_;    // ways for one step
    float across_ = 0, down_ = 0;  // steps not done yet
};

}  // namespace nin
