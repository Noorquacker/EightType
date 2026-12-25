// A value that follows a target smoothly (ChasingFloat, Chasing<T>).
#pragma once
#include <algorithm>
#include <cmath>

namespace nin {

// It follows through a second value, so it starts slowly as well.
template <class T>
struct Chaser {
    T value{}, middle{}, target{};

    void reset(T v) { value = middle = target = v; }
    void step(float still) {  // the part of the distance that remains
        value = value + (middle - value) * (1 - still);
        middle = middle + (target - middle) * (1 - still);
    }
    // Per step (a frame, mostly) it covers `fraction` of the distance.
    void chase(float fraction, float steps) { step(std::pow(1 - fraction, steps)); }
    void chase(float fraction, float steps, float most_per_step) {
        const float moving = 1 - std::pow(1 - fraction, steps), most = steps * most_per_step;
        const T m = middle;
        value = std::clamp(moving * (m - value), -most, most) + value;
        middle = std::clamp(moving * (target - m), -most, most) + m;
    }
};

}  // namespace nin
