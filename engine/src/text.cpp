#include "nin/text.h"

#include <utility>

namespace nin {
namespace {

// Letters whose capital is `distance` before them, or right before them if every other one is a capital.
struct CaseRange {
    char32_t first, last;  // lower case
    int distance;          // 0: alternating
};
constexpr CaseRange kCaseRanges[] = {
    {0x61, 0x7a, 32},    {0xe0, 0xf6, 32},    {0xf8, 0xfe, 32},    {0xff, 0xff, -121},  {0x101, 0x12f, 0},   {0x133, 0x137, 0},
    {0x13a, 0x148, 0},   {0x14b, 0x177, 0},   {0x17a, 0x17e, 0},   {0x1ce, 0x1dc, 0},   {0x1dd, 0x1dd, 79},  {0x1df, 0x1ef, 0},   {0x201, 0x21f, 0},
    {0x223, 0x233, 0},   {0x3ac, 0x3ac, 38},  {0x3ad, 0x3af, 37},  {0x3b1, 0x3c1, 32},  {0x3c3, 0x3cb, 32},  {0x3cc, 0x3cc, 64},
    {0x3cd, 0x3ce, 63},  {0x430, 0x44f, 32},  {0x450, 0x45f, 80},  {0x461, 0x481, 0},   {0x48b, 0x4bf, 0},   {0x4c2, 0x4ce, 0},
    {0x4d1, 0x52f, 0},   {0x1e01, 0x1e95, 0}, {0x1ea1, 0x1eff, 0},
};

template <class F>
std::string map_chars(std::string_view text, F f) {
    std::string out;
    out.reserve(text.size());
    for (size_t at = 0; at < text.size();) append_char(out, f(read_char(text, at)));
    return out;
}

std::string with_first_capital(std::string_view text) {
    bool first = true;
    return map_chars(text, [&](char32_t c) { return std::exchange(first, false) ? to_upper(c) : c; });
}

}  // namespace

char32_t read_char(std::string_view text, size_t& at) {
    char32_t c = static_cast<unsigned char>(text[at++]);
    const int more = c >= 0xf0 ? 3 : c >= 0xe0 ? 2 : c >= 0xc0 ? 1 : 0;
    if (more) c &= 0x3fu >> more;
    for (int k = 0; k < more && at < text.size(); ++k) c = c << 6 | (static_cast<unsigned char>(text[at++]) & 0x3f);
    return c;
}

void append_char(std::string& text, char32_t c) {
    if (c < 0x80) {
        text += char(c);
        return;
    }
    const int more = c < 0x800 ? 1 : c < 0x10000 ? 2 : 3;
    text += char((0xff00u >> (more + 1) & 0xffu) | c >> (6 * more));
    for (int k = more; k--;) text += char(0x80 | (c >> (6 * k) & 0x3f));
}

char32_t to_upper(char32_t c) {
    if (c == 0x131) return 'I';
    if (c == 0x3c2) return 0x3a3;
    for (const CaseRange& r : kCaseRanges) {
        if (c < r.first || r.last < c) continue;
        if (r.distance) return char32_t(int(c) - r.distance);
        return (c - r.first) % 2 ? c : c - 1;
    }
    return c;
}

char32_t to_lower(char32_t c) {
    if (c == 0x130) return 'i';
    for (const CaseRange& r : kCaseRanges) {
        if (r.distance) {
            const auto l = char32_t(int(c) + r.distance);
            if (r.first <= l && l <= r.last) return l;
        } else if (r.first <= c + 1 && c < r.last && (c + 1 - r.first) % 2 == 0) {
            return c + 1;
        }
    }
    return c;
}

std::string upper(std::string_view text) { return map_chars(text, to_upper); }
std::string lower(std::string_view text) { return map_chars(text, to_lower); }

std::string curly(std::string_view text) {
    return map_chars(text, [](char32_t c) { return c == '\'' ? char32_t(0x2019) : c; });
}

std::string straight(std::string_view text) {
    return map_chars(text, [](char32_t c) { return c == 0x2018 || c == 0x2019 ? U'\'' : c == 0x201c || c == 0x201d ? U'"' : c; });
}

std::string standard(std::string_view text) { return lower(straight(text)); }

std::string written(const Word& word, Shift shift) {
    const bool all = word.has(Word::kAllCapitals), first = word.has(Word::kFirstCapital), lower_too = word.has(Word::kLowerCaseToo);
    if (shift == Shift::kLock || (all && !first && !lower_too)) return upper(word.text);
    if ((first && !lower_too) || shift == Shift::kNext) return with_first_capital(word.text);
    return word.text;
}

Word as_word(std::string_view text) {
    Word w;
    w.text = lower(text);
    size_t rest = 0;
    if (text.empty() || w.text == text) return w;
    read_char(text, rest);
    if (upper(text) == text && rest < text.size()) w.flags = Word::kAllCapitals;
    else if (with_first_capital(w.text) == text) w.flags = Word::kFirstCapital;
    else w.text = text;  // iPhone
    return w;
}

bool starts_sentence(std::string_view before) {
    while (!before.empty() && (before.back() == ' ' || before.back() == '\t')) before.remove_suffix(1);
    return before.empty() || std::string_view("\n\r.!?").find(before.back()) != std::string_view::npos;
}

}  // namespace nin
