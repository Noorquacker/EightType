// Synthetic swipes over the default QWERTY layout, in pixels of the harness's 1080x760 keyboard.
#pragma once
#include <string>
#include <vector>

#include "nin/engine.h"
#include "nin/geometry.h"

namespace gestures {

struct Event {
    double time;          // seconds from the start of the gesture
    int finger, action;   // 0 down, 1 move, 2 up
    nin::Vec2 pos;
};

struct Style {
    bool two_fingers = true;
    double letter_time = 0.11;  // between letters
    double dwell = 0.02;        // part of it spent resting on a key
    float noise = 6;            // pixels, per key and per sample (a quarter)
    unsigned seed = 1;
    bool tap = false;           // lift after every letter
};

nin::Vec2 key_center(char letter);
std::vector<Event> swipe(const std::string& word, const Style& style);
std::vector<Event> tap(nin::Vec2 pos, double time);
// Lets the engine have the touches, with 60 frames per second in between.
void perform(nin::SwipeEngine& engine, const std::vector<Event>& events);

}  // namespace gestures
