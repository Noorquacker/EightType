// One way to read the fingers' movements as (the beginning of) a word: PredPath in the original.
#pragma once
#include <cstdint>
#include <string>
#include <vector>

#include "nin/dictionary.h"
#include "nin/search.h"
#include "nin/timeline.h"
#include "nin/word_coverage.h"

namespace nin {

// A letter of a path (PredHistory).
struct Step {
    enum Flag : uint16_t {
        kSameLetter = 1,
        kFirstPoint = 2,
        kLastPoint = 4,
        kImportant = 8,
        kPseudoImportant = 0x10,
        kPushBack = 0x20,
        kSameLetterOtherStroke = 0x40,
        kSameLetterAtEnd = 0x80,
        kSameLetterSameStroke = 0x100,
        kJustAfterLast = 0x400,
        kLongHold = 0x800,
        kStartedLate = 0x1000,
    };

    const TouchPoint* point = nullptr;
    Vec2 key;
    int letter = 0, altness = 0;
    int stroke = -1, finger = 0;
    uint16_t flags = 0;
};

// Where a path last used a finger (FingerPathData).
struct FingerState {
    Vec2 key;
    Vec2 pos;
    bool used = false, check_point = false;
    int finger = 0;
    int stroke = -1, stop_index = -1, finger_stop_index = 0;
    int letter = 0;
    int next_unvisited = 0;  // +0x28: stops before this one are accounted for
    double time = 0, touch_time = 0;
    const TouchPoint *point = nullptr, *previous_point = nullptr;
};

struct Path {
    static constexpr int kMaxStops = 64;

    const Path* parent = nullptr;  // the path without the last step
    Step step;
    TriePath trie;
    FingerState fingers[2];
    int last_finger = 0;  // +0x174

    int letters = 0;            // +0x2a: typed, the space bar included
    int skipped_letters = 0;    // +0x2c
    int apostrophes = 0;        // +0x34: put in without being typed
    int point_revisits = 0, stop_revisits = 0;  // +0x2d, +0x2e
    int stop_index = 0;         // +0x36
    bool used_altness = false, ends_with_space = false, repeats_letter = false;  // bits of +0x2f
    bool plain_spelling_exists = false;
    float soft_index = 0;       // +0x38
    double time = 0, latest_time = 0;  // +0x40, +0x48
    double latest_leave = 0;    // +0x50
    double latest_start = 0;    // +0x58
    float penalty_sum = 0;      // +0x68: negative
    float score = 0, least_score = 0;  // +0x74, +0x70
    float late_start_mult = 1;  // +0x78
    RunningMean repeat_mult, key_score;      // +0x7c, +0x84
    RunningMean neighbour_mult;              // +0x8c
    float missed_mult = 1, balanced_missed_mult = 1;  // +0x98, +0x9c: for stops passed without a letter
    float backtravel_mult = 1, backtouch_mult = 1, mild_backtravel_mult = 1;  // +0xb0, +0xb4, +0xb8
    float coverage_mult = 1;    // +0xd0
    float revisit_mult = 1;     // +0xd4
    WeightedMean slide, slide_history;       // +0xd8, +0xe4
    float slide_mult = 1, slide_history_mult = 1;  // +0xe0, +0xec
    float skip_mult = 1;        // +0x144
    uint64_t visited = 0;       // +0xf0: stops
    const Word* word = nullptr;

    // Set when the search takes the path up
    int arrival_of_word = 0, arrival_of_length = 0;  // +0x114, +0x118

    FingerState& finger(int f) { return fingers[f == 2]; }
    const FingerState& finger(int f) const { return fingers[f == 2]; }
    const FingerState& last(int otherwise) const { return finger(last_finger ? last_finger : otherwise); }
    bool has_visited(int stop) const { return stop < kMaxStops && visited >> stop & 1; }

    std::string text() const { return word ? word->text : trie.spelling(); }
    // The typed letters, without what was put in.
    std::string typed() const;
    std::vector<const Path*> steps() const;  // oldest first
};

}  // namespace nin
