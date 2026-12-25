// How well the fingers cover the letters of a word, before any path through it is tried. The search uses it to leave
// out whole branches of the dictionary. (The gather*Coverage and check* functions of PathSearch, and
// CompactTrieNode::syncCompat.)
#pragma once
#include <string_view>
#include <unordered_map>
#include <vector>

#include "nin/dictionary.h"
#include "nin/timeline.h"

namespace nin {

// The stops that may be the n-th letter (from 0), by their soft index: 1 in the middle, 0.5 at the ends of the range.
class LetterWindow {
public:
    LetterWindow(const Timeline& timeline, int letter);
    explicit LetterWindow(IndexRange range);
    float weight(float index) const { return range_.from + -0.5f <= index ? weight_(index) : 0.0f; }
    bool is_past(float index) const { return !(index < range_.to + 0.5f); }

private:
    IndexRange range_;
    TimeMap weight_;
};

class WordCoverage {
public:
    WordCoverage() = default;
    explicit WordCoverage(const Timeline& timeline);

    float predicted_length() const { return predicted_length_; }  // +0x144
    // Keys covered anywhere: 1 for the wildcard, 0 if never touched.
    float of_area(int area) const;
    // Keys covered around the n-th letter (from 0).
    const PlanarCoverage& at_letter(int n);
    const PlanarCoverage& at_letter_of_slow_slide(int n);  // one finger only: letters evenly spread along its way
    // Keys covered `letters` (1-3) letters before the end.
    const PlanarCoverage& at_end(int letters) const { return ends_[size_t(letters - 1)]; }
    // Letter `n` (from 1) of a word of between `longest` and `shortest` letters.
    float of_letter(int n, int longest, int shortest, int area) const;
    // How well the word explains every stop of the fingers.
    float of_stops(std::string_view spelling) const;
    // Whether a word may end after `length` letters with the letter of `area` (-1: any).
    float of_ending(int length, int area = -1) const;

    // How promising the words below a node are; 0 if its letters are not covered. Parents have to be asked for first.
    float of_node(const Dictionary& dictionary, uint32_t node);
    size_t node_count() const { return nodes_.size(); }
    float best_node() const { return best_node_; }  // +0x124

private:
    static constexpr int kSlots = 21;
    struct NodeCoverage {
        float score = 1, sum = 0, weight = 0;
    };

    const Timeline* timeline_ = nullptr;
    float predicted_length_ = 0;
    PlanarCoverage anywhere_;                // +0x410
    std::vector<PlanarCoverage> slots_;      // +0x3d0: along the word, whatever its length
    PlanarCoverage ends_[3];                 // +0x438, +0x460, +0x488
    std::vector<PlanarCoverage> letters_, slide_letters_;  // +0x3dc, +0x3e8, filled on demand
    std::unordered_map<uint32_t, NodeCoverage> nodes_;
    float best_node_ = 0;
};

}  // namespace nin
