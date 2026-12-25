#include "nin/accents.h"

#include <algorithm>
#include <cstdlib>
#include <map>

#include "nin/text.h"

namespace nin {
namespace {

struct Accents {
    char32_t letter;
    std::u32string_view others;
    size_t common;  // so many of them are offered unless asked for all
};

// (AltChooser::getAccentKeysRaw, getDefaultAccentKeys)
constexpr Accents kAccents[] = {
    {U'!', U"¡", 1},
    {U'"', U"”“„»«", 5},
    {U'$', U"¢¥₩", 3},
    {U'%', U"‰‱", 2},
    {U'&', U"§", 1},
    {U'\'', U"’‘`", 3},
    {U'-', U"–—―•", 4},
    {U'.', U"…", 1},
    {U'/', U"\\", 1},
    {U'0', U"°⁰", 2},
    {U'1', U"¹", 1},
    {U'2', U"²", 1},
    {U'3', U"³", 1},
    {U'4', U"⁴", 1},
    {U'5', U"⁵", 1},
    {U'6', U"⁶", 1},
    {U'7', U"⁷", 1},
    {U'8', U"⁸", 1},
    {U'9', U"⁹", 1},
    {U'?', U"¿", 1},
    {U'a', U"äàáâæãåăāảạấầẩẫậắằẳẵặ", 9},
    {U'c', U"çćĉ", 3},
    {U'e', U"éèêëęėēẻẽẹếềểễệ", 7},
    {U'g', U"ğ", 1},
    {U'i', U"ıîïìíỉị", 5},
    {U'l', U"ł", 1},
    {U'n', U"ñń", 2},
    {U'o', U"òóôõöøœōŏőỏọốồổỗộớờởỡợ", 10},
    {U's', U"ßș", 2},
    {U't', U"ț", 1},
    {U'u', U"ùúûüūủụứừửữự", 5},
    {U'y', U"ÿỳỷỹỵ", 1},
};

// The free columns around the ones that are taken.
struct Row {
    int left = 0, right = 0;

    // Next to the key first, then on both sides in turn, as long as there is room.
    int add(int most_left, int most_right) {
        if (!left && !right) {
            left = -1;
            right = 1;
            return 0;
        }
        const bool to_right = right <= -left ? right < most_right : left - 1 < most_left;
        return to_right ? right++ : left--;
    }
};

}  // namespace

std::u32string accents(char32_t c, std::u32string_view first, bool all) {
    const auto found = std::find_if(std::begin(kAccents), std::end(kAccents), [&](const Accents& a) { return a.letter == c; });
    if (found == std::end(kAccents)) return {};
    std::u32string out(all ? found->others : found->others.substr(0, found->common));
    if (!all)
        for (const char32_t rare : found->others.substr(found->common))
            if (first.find(rare) != first.npos) out += rare;
    std::stable_sort(out.begin(), out.end(), [&](char32_t a, char32_t b) { return first.find(a) < first.find(b); });
    return out;
}

std::u32string accented_letters(const Dictionary& words) {
    std::map<char32_t, int> used;
    for (const Word& w : words.words())
        for (size_t at = 0; at < w.text.size();)
            if (const char32_t c = to_lower(read_char(w.text, at)); c >= 0x80) used[c] += w.score;
    std::u32string out;
    for (const auto& [c, times] : used) out += c;
    std::stable_sort(out.begin(), out.end(), [&](char32_t a, char32_t b) { return used[a] > used[b]; });
    return out;
}

// (AltChooser::fillAuxKeys)
std::u32string_view top_row_symbols(int column) {
    constexpr std::u32string_view kSymbols[] = {U"1[(", U"2@", U"3#", U"4\\/", U"5%", U"6^", U"7&*", U"8-", U"9+", U"0])"};
    return column >= 0 && column < 10 ? kSymbols[column] : std::u32string_view{};
}

// (AltChooser::spawnFromMootouch, fillAccentKeys, addAltKey, syncPos)
AccentChooser::AccentChooser(const KeyboardGeometry& keyboard, const Key& key, char32_t letter, std::u32string_view accents, std::u32string_view symbols, Vec2 finger)
    : key_(key.center), finger_(finger), key_width_(keyboard.key_width), row_height_(keyboard.row_height), x_(finger.x) {
    const int width = int(key_width_), most_left = -(key.left / width) - 1, most_right = (keyboard.width - key.right) / width + 1;
    std::map<int, Row> rows;
    const auto add = [&](char32_t c, int row) {
        const int column = rows[row].add(most_left, most_right);
        const Vec2 center{key_.x + float(column) * key_width_, key_.y + float(row - 1) * row_height_};
        choices_.push_back({c, column, row, center, center.x - key_width_ * 0.5f, center.x + key_width_ * 0.5f});
    };
    for (const char32_t c : symbols) add(c, -1);
    add(letter, 0);
    // Many of them get a second row.
    for (size_t i = 0; i < accents.size(); ++i) add(accents[i], accents.size() > 10 && i >= 7);
    std::sort(choices_.begin(), choices_.end(), [](const Choice& a, const Choice& b) { return a.column != b.column ? a.column < b.column : a.row < b.row; });
    select(finger);
}

void AccentChooser::frame(double elapsed) {
    const auto frames = float(elapsed * 60.0);
    direction_.step(std::pow(0.6f, frames));
    direction_.target = direction_.target * std::pow(0.76f, frames);
}

// (AltChooser::syncClosest)
void AccentChooser::move(Vec2 finger) {
    direction_.target = direction_.target + (finger - finger_);
    finger_ = finger;
    select(finger);
}

void AccentChooser::select(Vec2 finger) {
    const Vec2 direction = direction_.value;
    if (key_width_ * 2.6f < std::fabs(x_ - finger.x) || std::fabs(direction.y) * 1.5f < std::fabs(direction.x)) x_ = finger.x;
    const Vec2 at{x_, finger.y - row_height_};  // the choices are above the finger
    selected_ = -1;
    if (key_.y < at.y) return;
    float nearest = 0;
    for (size_t i = 0; i < choices_.size(); ++i) {
        const Choice& c = choices_[i];
        const float d = distance(at, Vec2{std::clamp(at.x, c.left, c.right), c.center.y});
        if (selected_ >= 0 && !(d < nearest)) continue;
        selected_ = int(i);
        nearest = d;
    }
}

}  // namespace nin
