#include "nin/keys.h"

#include "letters.h"

namespace nin {

char dictionary_letter(char32_t c) {
    if (c >= 'a' && c <= 'z') return char(c);
    if (c >= 'A' && c <= 'Z') return char(c - 'A' + 'a');
    for (const LetterRange& r : kLetterRanges)
        if (c >= r.first && c - r.first < r.letters.size()) return r.letters[c - r.first];
    return kWildcard;
}

Vec2 KeyboardGeometry::clamp(Vec2 p) const {
    if (bottom < top) return p;
    p.y = p.y < float(top) ? float(top) : std::min(p.y, float(bottom));
    for (const Row& row : rows)
        if (row.top <= int(p.y) && int(p.y) < row.bottom) {
            p.x = p.x < float(row.left) ? float(row.left) : std::min(p.x, float(row.right));
            break;
        }
    return p;
}

const Key* KeyboardGeometry::space_bar() const {
    const auto k = std::find_if(keys.begin(), keys.end(), [](const Key& k) { return k.letter == ' '; });
    return k != keys.end() ? &*k : nullptr;
}

int KeyboardGeometry::find_key(int x, int y) const {
    const Vec2 p{float(x), float(std::min(y, height - 1))};
    int best = -1;
    float least = 4999;
    for (size_t i = 0; i < keys.size(); ++i) {
        const Key& k = keys[i];
        if (p.x < float(k.find_left) || p.x > float(k.find_right) || p.y < float(k.top) || p.y > float(k.bottom)) continue;
        if (const float d = distance(p, k.center); d < least) {
            least = d;
            best = int(i);
        }
    }
    return best;
}

Layout make_layout(std::span<const KeyShape> shapes, float width) {
    // The size of the usual letter key
    std::vector<float> widths, heights, tops;
    for (const KeyShape& k : shapes) {
        if (!k.letter || k.letter == ' ') continue;
        widths.push_back(k.right - k.left);
        heights.push_back(k.bottom - k.top);
        tops.push_back(k.top);
    }
    if (widths.empty()) return {};
    std::nth_element(widths.begin(), widths.begin() + std::ptrdiff_t(widths.size() / 2), widths.end());
    std::nth_element(heights.begin(), heights.begin() + std::ptrdiff_t(heights.size() / 2), heights.end());
    std::sort(tops.begin(), tops.end());

    Layout layout;
    const float row = KeyboardGeometry::kRowHeight, key = row;
    // Keys count as square whatever their shape: the engine is tuned for that, and gets more words right.
    const Vec2 scale{key / widths[widths.size() / 2], row / heights[heights.size() / 2]};
    layout.scale = scale;
    layout.origin = {0, tops[0] - row / scale.y};  // there is one more row above the letters
    KeyboardGeometry& g = layout.geometry;
    g.width = int(width * scale.x);
    g.key_width = key;
    g.row_height = row;
    g.unit = std::max(key, row);
    g.hybrid_unit = (key + row) / 2;
    g.screen_scale = 1 / 1.3f;

    int line = 0;
    float x = 0;
    auto add = [&](float left, float right, char32_t letter) -> Key& {
        Key& k = g.keys.emplace_back();
        k.left = k.find_left = int(left);
        k.right = k.find_right = int(right);
        k.top = int(float(line) * row);
        k.bottom = int(float(line + 1) * row);
        k.center = {float(k.left + k.right) / 2, float(k.top + k.bottom) / 2};
        k.letter = k.alt_letter = !letter ? '\0' : letter == ' ' ? ' ' : dictionary_letter(letter);
        if (letter >= 0x80 && k.letter != kWildcard) k.altness = int(letter);
        x = right;
        return k;
    };
    // Swiping up to a number stands for anything that is not a letter. Fingers do not get stuck there.
    for (float at = key; at + key < float(g.width); at += key) {
        Key& k = add(at, at + key, kWildcard);
        k.top = -10;
        k.center.y = 22;
        k.find_right = k.find_left - 1;
    }

    // Rows from the top, keys from the left
    std::vector<KeyShape> keys(shapes.begin(), shapes.end());
    const auto line_of = [&](const KeyShape& k) { return int(std::lround((k.top - layout.origin.y) * scale.y / row)); };
    std::stable_sort(keys.begin(), keys.end(), [&](const KeyShape& a, const KeyShape& b) {
        return line_of(a) != line_of(b) ? line_of(a) < line_of(b) : a.left < b.left;
    });
    constexpr int kOvershoot = 60;
    int first_letters = 0, last_letters = 0;
    for (size_t from = 0, to; from < keys.size(); from = to) {
        line = line_of(keys[from]);
        for (to = from; to < keys.size() && line_of(keys[to]) == line;) ++to;
        const auto is_letter = [](const KeyShape& k) { return k.letter && k.letter != ' '; };
        const auto begin = keys.begin() + std::ptrdiff_t(from), end = keys.begin() + std::ptrdiff_t(to);
        const auto first = std::find_if(begin, end, is_letter);
        if (line < 1) continue;
        if (first != end) {
            if (!first_letters) first_letters = line;
            last_letters = line;
        }
        for (auto k = begin; k != end; ++k) {
            // Swipes miss the outer letters easily. The shift key is as good as the letter next to it.
            const bool shift = first != end && k < first;
            Key& added = add(k->left * scale.x, k->right * scale.x, shift ? first->letter : k->letter);
            if (first == k && k == begin) added.find_left -= kOvershoot;
            if (first == end || k + 1 != end || !is_letter(*k)) continue;
            // Right of the last letter is room for an apostrophe.
            if (float(g.width) - x > key * 0.5f) add(x, x + key * 0.5f, kWildcard);
            else added.find_right += kOvershoot;
        }
    }
    line = std::max(line, last_letters + 1);
    g.height = (line + 1) * int(row);

    // Coverage is measured between the centers of the outer letters.
    for (int i = 0; i <= line; ++i) {
        int left = 0, right = -10;
        for (const Key& k : g.keys)
            if (k.top == int(float(i) * row) && k.letter && k.letter != ' ') {
                if (right < 0) left = int(k.center.x);
                right = int(k.center.x);
            }
        g.rows.push_back({int(float(i) * row), int(float(i + 1) * row), left, right});
    }
    g.top = int(row * (float(first_letters) + 0.5f));
    g.bottom = int(row * (float(last_letters) + 0.5f));
    return layout;
}

KeyboardGeometry make_qwerty(int width) {
    const float key = float(width) / 10, row = KeyboardGeometry::kRowHeight;
    std::vector<KeyShape> keys;
    float x = 0, y = row;
    const auto add = [&](float widths, char32_t letter) {
        keys.push_back({letter, x, y, x + widths * key, y + row});
        x += widths * key;
    };
    for (const char c : std::string_view("qwertyuiop")) add(1, char32_t(c));
    y += row;
    x = float(width) * 21 / 540;
    for (const char c : std::string_view("asdfghjkl")) add(1, char32_t(c));
    y += row;
    x = 0;
    add(1.5f, 0);  // shift
    for (const char c : std::string_view("zxcvbnm")) add(1, char32_t(c));
    add(1.5f, 0);
    y += row;
    x = 0;
    add(1.5f, 0);
    add(1, 0);
    add(5, ' ');
    add(1, 0);
    add(1.5f, 0);
    return make_layout(keys, float(width)).geometry;
}

}  // namespace nin
