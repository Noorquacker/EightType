// Completes words. What the fingers did so far is taken for the beginning of one, and swiped as roughly as whole words are
// (PathSearch::gatherAutocomplete, CompactTrieNode::gatherAutoCompletes, AutoCompEnv, ACStem).
#pragma once
#include <deque>
#include <iosfwd>
#include <map>
#include <span>
#include <string>
#include <string_view>
#include <vector>

#include "nin/dictionary.h"
#include "nin/keys.h"
#include "nin/search.h"
#include "nin/timeline.h"

namespace nin {

struct Beginning {
    uint32_t node;     // of the dictionary
    int letters;       // of this node that belong to it
    std::string text;  // as spelled in the dictionary
    float quality;     // how well the fingers cover it: 0.66 to 1
};

// The beginnings of words that the whole gesture may stand for, best first. For short ones, up to four letters or so.
std::vector<Beginning> beginnings(const Timeline& timeline, const Dictionary& dictionary, const KeyboardGeometry& keyboard);
constexpr float kLongBeginning = 4.5f;  // Timeline::last_soft_index from which on the words of a search are better beginnings

struct Completion {
    std::string text;
    float score = 0;  // about 0.3 to 1 for a word used lately, less for others
    bool used = false;
};

// The words used last, for every beginning of up to three letters.
class RecentWords {
public:
    static constexpr size_t kPerStem = 12;

    void used(const std::string& word, double now);
    // The word is deleted again. If it has just been used, that does not count. It is still offered, until another one is
    // deleted: maybe only its ending was wrong.
    void deleted(const std::string& word, double now);
    // Words that begin like this, in the order of their use, and the one deleted last.
    std::vector<Completion> find(std::string_view beginning, float quality, double now) const;

    void save(std::ostream& out) const;
    void load(std::istream& in);

private:
    struct Use {
        std::string word, spelling;
        double time = 0;
    };
    struct Stem {
        std::deque<Use> uses;
        Use deleted{};
    };
    std::map<std::string, Stem, std::less<>> stems_;
};

// `words` are the results of the search for the same gesture, best first. They are not offered again if they came first.
std::vector<Completion> complete(const Timeline& timeline, const Dictionary& dictionary, const KeyboardGeometry& keyboard,
                                 const RecentWords& recent, std::span<const Candidate> words, size_t most, double now);

}  // namespace nin
