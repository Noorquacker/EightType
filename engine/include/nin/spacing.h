// Spaces around words and punctuation, so that hardly any have to be typed. A space after a word only is inserted when it turns
// out to be needed: what follows may be a comma (Moopad::turnOnTempAutospace, pushSpaceIfTempAutospaceIsOn).
#pragma once
#include <string>
#include <string_view>

namespace nin {

// What is only written right after another word, such as 'll and unlike 'cause.
bool is_ending(std::string_view word);

class Spacing {
public:
    // What to do at the cursor.
    struct Edit {
        int remove = 0;  // characters before the cursor, first
        std::string insert;
        bool operator==(const Edit&) const = default;
    };

    // `before` is the text before the cursor, or the end of it.
    Edit word(std::string_view before, std::string_view word);
    // Whether that will start with a space, to show the word while it is typed.
    bool space_before_word(std::string_view before, std::string_view word) const;
    // The space bar. Twice in a row ends the sentence.
    Edit space(std::string_view before, double now);
    // Punctuation, digits, symbols; not letters.
    Edit character(std::string_view before, char32_t c);
    // The cursor moved, or something was deleted.
    void reset() { pending_ = false, last_space_ = -1e9; }

    // Something else that is like a word was inserted, such as an emoji.
    void expect() { pending_ = true; }

    // Whether a space comes before the next word. To be shown, maybe.
    bool pending() const { return pending_; }

private:
    bool pending_ = false;
    double last_space_ = -1e9;
};

}  // namespace nin
