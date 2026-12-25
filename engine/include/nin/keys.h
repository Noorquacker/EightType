// Letters as the dictionary and the coverage tables see them, and where the keys are.
#pragma once
#include <algorithm>
#include <span>
#include <vector>

#include "nin/geometry.h"

namespace nin {

// Coverage area of a dictionary letter: a-z are 0-25, '!'..'(' 26-33, 'A'..'Z' (other alphabets) 34-59.
inline int key_area(int letter) {
    if (letter >= 'a' && letter <= 'z') return letter - 'a';
    if (letter >= '!' && letter <= '(') return letter - 7;
    if (letter >= 'A' && letter <= 'Z') return letter - 0x1f;
    return letter + 0xc;
}

// '&' stands for everything a swipe cannot spell: apostrophes, digits, punctuation.
inline constexpr char kWildcard = '&';
inline constexpr int kWildcardArea = 0x1f;
// How the dictionary spells a character.
char dictionary_letter(char32_t c);
inline bool coverable(int area) { return area >= 0 && area < 0x40 && area != kWildcardArea; }

struct Key {
    Vec2 center;                        // (Mookey +0xd4c)
    int left = 0, right = 0;            // a finger on the key stays on it up to here (+0xca0, +0xca4)
    int find_left = 0, find_right = 0;  // the same for a finger that comes from elsewhere (+0xca8, +0xcac)
    int top = 0, bottom = 0;            // (+0xcb0, +0xcb4)
    char letter = 0;      // as the dictionary spells it; ' ' for the space bar, 0 if it is not for swiping
    char alt_letter = 0;  // a second one, such as an apostrophe on the l key; the same as `letter` if there is none
    int altness = 0;      // unicode of an accented letter that has a key of its own
};

struct KeyboardGeometry {
    static constexpr float kRowHeight = 54;

    struct Row {
        int top, bottom, left, right;
    };
    float unit = 1;         // key size used for coverage (Moopad +0x1f4a8)
    float hybrid_unit = 1;  // (Moopad +0x1f4ac)
    float key_width = 1, row_height = 1;  // (Moopad +0x1f4a4, +0x1f4a0)
    int top = 0, bottom = 0;
    std::vector<Row> rows;
    std::vector<Key> keys;
    int width = 0;              // Moopad +0x1f490
    int height = 0;             // points below count as on the lowest row (MooBoard +0x44)
    float screen_scale = 1;     // pixels per point (RoenGL +0x13c)
    float x_forgiveness = 1.3f;  // Moopad +0x1f49c

    float unit_distance(Vec2 a, Vec2 b) const { return scaled(b - a, unit); }
    float hybrid_distance(Vec2 a, Vec2 b) const { return scaled(b - a, hybrid_unit); }
    const Key* space_bar() const;
    // The key at a place, by its index in `keys`; -1 for none.
    int find_key(int x, int y) const;
    // Pulls a point that overshot the letters back onto the nearest row.
    Vec2 clamp(Vec2 p) const;

private:
    static float scaled(Vec2 d, float unit) { return Vec2{d.x / unit, d.y / unit}.length(); }
};

// The original's English layout (without the number row's symbols and the bar above it). The engine's tuning has absolute
// distances and speeds in it, for rows that are 54 units high: scale touches so that they fit, the original's unit is half
// a pixel of a 1080 pixels wide screen. Letters are at y = 81, 135 and 189, the space bar at 243.
KeyboardGeometry make_qwerty(int width = 540);

// Any other layout, from where its keys are on the screen. Rows have to be of the same height.
struct KeyShape {
    char32_t letter;  // ' ' for the space bar, 0 for keys that have nothing to do with words
    float left, top, right, bottom;
};
struct Layout {
    KeyboardGeometry geometry;
    Vec2 scale{1, 1};
    Vec2 origin;  // on the screen
    // Touches have to go through this.
    Vec2 from_screen(Vec2 p) const { return {(p.x - origin.x) * scale.x, (p.y - origin.y) * scale.y}; }
    Vec2 to_screen(Vec2 p) const { return {p.x / scale.x + origin.x, p.y / scale.y + origin.y}; }
};
Layout make_layout(std::span<const KeyShape> keys, float width);

}  // namespace nin
