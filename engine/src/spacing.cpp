#include "nin/spacing.h"

#include <algorithm>

#include "nin/text.h"

namespace nin {
namespace {

constexpr double kDoubleSpace = 0.4;  // seconds
constexpr char32_t kOpeningQuote = 0x201c, kClosingQuote = 0x201d, kOpeningSingleQuote = 0x2018, kApostrophe = 0x2019;

// 0 at the start of the text
char32_t last_char(std::string_view text) {
    if (text.empty()) return 0;
    size_t at = text.size() - 1;
    while (at > 0 && (text[at] & 0xc0) == 0x80) --at;
    return read_char(text, at);
}

bool is_space(char32_t c) { return c == ' ' || (c >= '\t' && c <= '\r') || c == 0xa0; }
bool is_digit(char32_t c) { return c >= '0' && c <= '9'; }
bool is_letter(char32_t c) { return (c | 32) - 'a' < 26 || (c >= 0xc0 && !(c >= 0x2000 && c < 0x2c00) && c < 0xd800); }
bool one_of(std::u32string_view all, char32_t c) { return all.find(c) != std::u32string_view::npos; }

std::string text_of(char32_t c) {
    std::string out;
    append_char(out, c);
    return out;
}

// Whether the last double quote has no partner yet.
bool in_quotes(std::string_view before) {
    bool open = false;
    for (size_t at = 0; at < before.size();) {
        const char32_t c = read_char(before, at);
        if (c == kOpeningQuote) open = true;
        else if (c == kClosingQuote || c == '\n') open = false;
        else if (c == '"') open = !open;
    }
    return open;
}

}  // namespace

bool is_ending(std::string_view word) {
    const std::string w = straight(word);
    return w == "'s" || w == "'d" || w == "'m" || w == "'t" || w == "'ll" || w == "'re" || w == "'ve";
}

bool Spacing::space_before_word(std::string_view before, std::string_view word) const {
    const char32_t last = last_char(before);
    return !is_ending(word) && pending_ && last && !is_space(last) && !one_of(U"'-\u2018\u2019", last);
}

Spacing::Edit Spacing::word(std::string_view before, std::string_view word) {
    const bool space = space_before_word(before, word);
    reset();
    pending_ = true;
    return {0, (space ? " " : "") + std::string(word)};
}

Spacing::Edit Spacing::space(std::string_view before, double now) {
    if (last_char(before) == ' ' && now - last_space_ < kDoubleSpace) {
        const char32_t mark = last_char(before.substr(0, before.size() - 1));
        reset();
        if (mark && !is_space(mark) && !one_of(U"!,-.:;?", mark)) return {1, ". "};
        return {0, " "};
    }
    pending_ = false;
    last_space_ = now;
    return {0, " "};
}

Spacing::Edit Spacing::character(std::string_view before, char32_t c) {
    const char32_t last = last_char(before);
    const bool pending = pending_ && last && !is_space(last);
    const std::string space = pending ? " " : "";
    const bool after_own_space = last == ' ' && last_space_ > -1e9;
    reset();
    if (one_of(U"!,.?", c)) {
        // The space typed after a word is not wanted before these.
        pending_ = true;
        return {after_own_space ? 1 : 0, text_of(c)};
    }
    if (is_digit(c)) {
        pending_ = true;
        // 3.14 and 10:30, but "yes, 5"
        const bool inside = one_of(U",.:", last) && is_digit(last_char(before.substr(0, before.size() - 1)));
        return {0, (is_letter(last) || (pending && !inside && !is_digit(last) && !one_of(U"'-\u2018\u2019", last)) ? " " : "") + text_of(c)};
    }
    if (c == '"') {
        if (in_quotes(before)) {
            pending_ = true;
            return {0, text_of(kClosingQuote)};
        }
        return {0, space + text_of(kOpeningQuote)};
    }
    if (c == '\'') return {0, text_of(!last || is_space(last) ? kOpeningSingleQuote : kApostrophe)};
    if (one_of(U"([{&", c)) {
        pending_ = c == '&';
        return {0, space + text_of(c)};
    }
    if (one_of(U")]};:%", c)) pending_ = true;
    return {0, text_of(c)};
}

}  // namespace nin
