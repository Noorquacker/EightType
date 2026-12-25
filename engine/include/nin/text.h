// Letter case, and what else turns a word of the dictionary into text (TrieWord::spliceCaps, Moopad::syncAutocapsOnTextboxSel).
#pragma once
#include <string>
#include <string_view>

#include "nin/dictionary.h"

namespace nin {

// Reads a character of UTF-8 text and moves `at` behind it.
char32_t read_char(std::string_view text, size_t& at);
void append_char(std::string& text, char32_t c);

// Latin (but not the letters of only African languages), Greek and Cyrillic.
char32_t to_upper(char32_t c);
char32_t to_lower(char32_t c);
std::string upper(std::string_view text);
std::string lower(std::string_view text);
// ’ for ', which is what the original writes unless told otherwise, and back.
std::string curly(std::string_view text);
std::string straight(std::string_view text);
// For comparisons: in lower case and with straight quotes.
std::string standard(std::string_view text);

enum class Shift {
    kNone,
    kNext,  // the next letter is a capital
    kLock,
};

// The word as it is written: "London", "NATO", or whatever its flags say.
std::string written(const Word& word, Shift shift);
// The reverse, for new words: moves capitals from the text to the flags if they follow one of these patterns.
Word as_word(std::string_view text);

// Whether a sentence starts after this text, so that the next word gets a capital.
bool starts_sentence(std::string_view text_before);

}  // namespace nin
