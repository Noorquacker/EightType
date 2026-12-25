// Long press: the accents and symbols behind a key, and choosing one by sliding there (AltChooser).
//
//     if (engine.held(id)) chooser.emplace(engine.keyboard(), key, U'e', nin::accents(U'e'), U"3#", finger);
//     chooser->move(finger), chooser->frame(elapsed);              // the finger slides on
//     if (auto c = chooser->selected()) engine.choose(id, c->letter, now);  // it is lifted
#pragma once
#include <string>
#include <string_view>
#include <vector>

#include "nin/chaser.h"
#include "nin/dictionary.h"
#include "nin/keys.h"

namespace nin {

// What else a lower case letter, a digit or a punctuation mark may stand for, in the order it is offered.
// `first`: the ones to put before the others, in this order. The original has the same order for all languages.
// `all`: also the ones that are switched off at first, which are those of Vietnamese.
std::u32string accents(char32_t c, std::u32string_view first = {}, bool all = false);
// The accented letters in the words of a dictionary, the ones that are used most first.
std::u32string accented_letters(const Dictionary& words);
// The digit and the symbols above a letter of the top row; `column` from 0 to 9.
std::u32string_view top_row_symbols(int column);

class AccentChooser {
public:
    struct Choice {
        char32_t letter;
        int column, row;  // from the key; rows go down, the finger's own choices are in 0
        Vec2 center;
        float left, right;
    };

    // The key's own letter is the one the finger starts on. Symbols are in the row above the accents.
    AccentChooser(const KeyboardGeometry& keyboard, const Key& key, char32_t letter, std::u32string_view accents, std::u32string_view symbols, Vec2 finger);

    void move(Vec2 finger);
    void frame(double elapsed);

    const std::vector<Choice>& choices() const { return choices_; }
    // Null when the finger went down, away from them.
    const Choice* selected() const { return selected_ < 0 ? nullptr : &choices_[size_t(selected_)]; }

private:
    void select(Vec2 finger);

    std::vector<Choice> choices_;
    Vec2 key_, finger_;
    float key_width_, row_height_;
    float x_;  // stays while the finger moves up or down
    Chaser<Vec2> direction_;
    int selected_ = -1;
};

}  // namespace nin
