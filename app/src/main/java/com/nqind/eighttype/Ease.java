package com.nqind.eighttype;

/** Goes to its target smoothly, but not at once. */
final class Ease {
    float value, target;
    private float middle;

    void jump(float to) {
        value = middle = target = to;
    }

    /** Goes on from where another one is. */
    void start(Ease other, float by) {
        value = other.value + by;
        middle = other.middle + by;
        target = value;
    }

    /** @param part of the way in a sixtieth of a second */
    void step(float part, float frames) {
        float left = (float) Math.pow(1 - part, frames);
        middle = target + (middle - target) * left;
        value = middle + (value - middle) * left;
        if (Math.abs(value - target) < 0.05f && Math.abs(middle - target) < 0.05f) jump(target);
    }

    boolean rests() {
        return value == target;
    }
}
