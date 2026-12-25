// What fits the words before: pairs that proved right or wrong, and phrases the user typed earlier.
// All words are in lower case.
#pragma once
#include <cstdint>
#include <deque>
#include <iosfwd>
#include <map>
#include <span>
#include <string>
#include <string_view>
#include <unordered_map>
#include <vector>

namespace nin {

// Counts how often a word was meant and how often it was corrected, by the word or the two words before it
// (LangEnv::calculateMarkovScoring, CoreccionMarkov).
class CorrectionMemory {
public:
    // From 0.75 for a word that is always corrected here to 1.25 for one that others are corrected to.
    float factor(std::string_view before_that, std::string_view before, std::string_view word) const;
    // `amount` above 0: the word was meant; below: it was not.
    void reinforce(std::string_view before, std::string_view word, int amount);
    void reinforce(std::string_view before_that, std::string_view before, std::string_view word, int amount);
    // A pair that is known in advance to be common (up to 2) or rare (down to 0). Own experience replaces it soon.
    void set_builtin(std::string_view before, std::string_view word, float rating);

    void save(std::ostream& out) const;  // without the builtin ones
    void load(std::istream& in);

private:
    struct Counts {
        int meant = 0, corrected = 0;
    };
    Counts counts(const std::string& pair) const;
    void add(const std::string& pair, int amount);

    std::map<std::string, Counts, std::less<>> learned_;  // "before word", or "before that|before word"
    std::unordered_map<std::string, float> builtin_;
};

// The text the user typed, to find out how phrases went on (ChainEnv).
class PhraseHistory {
public:
    static constexpr size_t kCapacity = 200000, kPositions = 20;

    // Splits text into words, and . ? ! for ends of sentences.
    static std::vector<std::string> tokens(std::string_view text);
    static bool ends_sentence(std::string_view token) { return token == "." || token == "?" || token == "!"; }

    void add(std::string_view token);
    size_t size() const { return first_ + tokens_.size(); }

    void save(std::ostream& out) const;
    void load(std::istream& in);

private:
    friend class Expectations;
    uint32_t id(std::string_view word) const;  // 0 if it never occurred

    std::unordered_map<std::string, uint32_t> ids_;
    std::vector<std::string> words_{""};
    std::vector<std::deque<size_t>> positions_{{}};  // of each word, latest last
    std::deque<uint32_t> tokens_;
    size_t first_ = 0;  // position of the first one that is still there
};

// What may come after some words (SuggestionsColl, ChainNextWordRanker).
class Expectations {
public:
    struct Phrase {
        std::vector<std::string> words;
        float score;  // the number of words before that were the same, and a bit for recent ones
    };

    static constexpr size_t kContext = 7;  // tokens before the cursor that matter

    Expectations() = default;
    // `before` holds the tokens in front of the cursor. `whole` tells that they reach back to the start of a paragraph.
    Expectations(const PhraseHistory& history, std::span<const std::string> before, bool whole);

    // From 1 up to 2.7, for a word and the one after it if two are typed at once.
    float factor(std::string_view word, std::string_view second = {}) const;
    // Weights from 0 to 1 for SearchOptions::expected_words. Needs at least two words before that are the same.
    std::map<std::string, float> words() const;
    // To be offered before anything is typed, best first. None is the beginning of another one.
    std::vector<Phrase> phrases() const;

private:
    std::vector<Phrase> all_;
    std::map<std::string, float, std::less<>> confidence_;
};

}  // namespace nin
