#include "gestures.h"

#include <algorithm>
#include <cstring>
#include <random>

namespace gestures {
using nin::Vec2;

constexpr float kTopBar = 219.5f;  // pixels above the keyboard

Vec2 key_center(char letter) {
    static const struct {
        const char* letters;
        float x, y;
    } rows[] = {{"qwertyuiop", 54, 381.5f}, {"asdfghjkl", 95, 490}, {"zxcvbnm", 216, 599}};
    for (const auto& row : rows)
        if (const char* k = strchr(row.letters, letter)) return {row.x + 108 * float(k - row.letters), row.y};
    if (letter == '&') return {1041, 490};  // the apostrophe right of the l
    return {540, 706};  // space bar
}

std::vector<Event> swipe(const std::string& word, const Style& style) {
    std::mt19937 rng(style.seed);
    std::normal_distribution<float> gauss;
    auto jitter = [&](float amount) { return Vec2{gauss(rng) * amount, gauss(rng) * amount}; };
    struct Stop {
        double time;
        Vec2 pos;
    };
    // Each finger visits its letters at the times they are due, and is down from its first to its last one.
    std::vector<Stop> strokes[2];
    std::vector<Event> out;
    for (size_t i = 0; i < word.size(); ++i) {
        const int hand = style.two_fingers && !strchr("qwertasdfgzxcvb", word[i]);
        strokes[hand].push_back({double(i) * style.letter_time, key_center(word[i]) + jitter(style.noise)});
    }
    for (int f = 0; f < 2; ++f) {
        const auto& stops = strokes[f];
        for (size_t first = 0; first < stops.size();) {
            const size_t last = style.tap ? first : stops.size() - 1;
            const double begin = stops[first].time, end = stops[last].time + style.dwell + 0.02;
            size_t leg = first;
            for (double t = begin; t < end; t += 1.0 / 120) {
                while (leg < last && t >= stops[leg + 1].time) ++leg;
                Vec2 p = stops[leg].pos;
                if (leg < last) {
                    const double from = stops[leg].time + style.dwell, to = stops[leg + 1].time;
                    const float u = float(std::clamp((t - from) / (to - from), 0.0, 1.0));
                    p = nin::lerp(p, stops[leg + 1].pos, u * u * u * (10 - 15 * u + 6 * u * u));
                }
                out.push_back({t, f, t == begin ? 0 : 1, p + jitter(style.noise / 4)});
            }
            out.push_back({end, f, 2, stops[last].pos});
            first = last + 1;
        }
    }
    std::stable_sort(out.begin(), out.end(), [](const Event& a, const Event& b) { return a.time < b.time; });
    return out;
}

std::vector<Event> tap(Vec2 pos, double time) {
    return {{time, 0, 0, pos}, {time + 0.015, 0, 1, pos + Vec2{1, 0}}, {time + 0.04, 0, 2, pos + Vec2{1, 1}}};
}

void perform(nin::SwipeEngine& engine, const std::vector<Event>& events) {
    const float scale = nin::KeyboardGeometry::kRowHeight / 108;  // half a pixel
    constexpr double kFrame = 1.0 / 60;
    const Vec2 origin{0, kTopBar};
    double next_frame = kFrame;
    for (const Event& e : events) {
        for (; next_frame <= e.time; next_frame += kFrame) engine.frame(next_frame, kFrame);
        const Vec2 at = (e.pos - origin) * scale;
        if (e.action == 0) engine.down(e.finger, at, e.time);
        else if (e.action == 1) engine.move(e.finger, at, e.time);
        else engine.up(e.finger, at, e.time);
    }
}

}  // namespace gestures
