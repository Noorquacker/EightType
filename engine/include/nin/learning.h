// Learns words, and how common they are, from what the user types, keeps and corrects
// (WordLearningModule, LangEnv::shiftWordScoring, Moopad::maybeStartUpvoting).
//
// All times are in seconds and have to come from a clock that goes on between sessions, as unused words are dropped by age.
#pragma once
#include <iosfwd>
#include <map>
#include <set>
#include <string>
#include <string_view>
#include <vector>

#include "nin/dictionary.h"

namespace nin {

class WordLearner {
public:
    static constexpr int kPointsToLearn = 9;
    static constexpr size_t kMostPending = 260;

    // Changes the dictionary, which has to outlive the learner.
    explicit WordLearner(Dictionary& dictionary) : dictionary_(dictionary) {}

    // Letters, with an apostrophe or hyphen between them.
    static bool can_learn(std::string_view word);
    // The score of a word after it proved more or less common than thought. Words with (almost) none are switched off.
    static uint8_t shifted(uint8_t score, float by);

    // Words may have any case here. New ones are learned with their capitals.
    // The user typed the word and went on. An unknown one is on probation: it can be swiped from now on, and stays if it is
    // used more often. `sure`: it was chosen or tapped on purpose, which counts three times as much.
    void used(std::string_view word, bool sure, double now);
    // The word was deleted again. Takes back what is still waiting, too.
    void deleted(std::string_view word, double now);
    // The user replaced a word by another suggestion, or deleted it and typed another one instead.
    void corrected(std::string_view from, std::string_view to, double now);
    // The user picked the word although others were rated higher. If it stays, it was rated too low.
    void picked(std::string_view word, double now);
    // Whether what the user picked is new to the keyboard, on probation or not.
    bool pending(std::string_view word) const { return pending_.count(key(word)) != 0; }
    int points(std::string_view word) const;

    // What the user says about a word. It is known then, and its score does not change by itself any more (lockWordScore).
    static constexpr float kVote = 0.1f;  // the original has another one of twice as much
    void vote(std::string_view word, float by);
    void favor(std::string_view word);  // it becomes one of the common words
    void exile(std::string_view word);  // never to be suggested again
    // The words that are not as they were in the word list: rated, learned, or on probation. In alphabetical order.
    struct Entry {
        Word word;
        int points = 0;       // on the way to kPointsToLearn, 0 if it is known for good
        bool locked = false;  // the user said something about it
    };
    std::vector<Entry> changed() const;
    // Learns the word for good, to be written like this: "word", "Word" or "WORD".
    void learn(std::string_view written);

    // Carries out what has waited for long enough to be meant. To be called now and then; true if the dictionary changed.
    bool update(double now);

    // Words learned, on probation, and changed scores.
    void save(std::ostream& out) const;
    void load(std::istream& in);

private:
    struct Pending {
        std::vector<bool> uses;  // whether each was sure
        double last_use = 0;
        double erase_at = 0;  // if there are no uses left
        int points() const;
        double expiry() const;
    };
    struct Balance {
        int direction = 0;
        double since = 0;
    };

    void shift(const std::string& word, float by);
    void lock(const std::string& word);
    void rate(const std::string& word, uint8_t score);
    void weigh(const std::string& word, int direction, double now);
    void erase(const std::string& word);
    std::string key(std::string_view text) const;  // how the dictionary has it

    Dictionary& dictionary_;
    std::map<std::string, Pending> pending_;
    std::map<std::string, Balance> balances_;
    std::map<std::string, double> picked_;
    std::map<std::string, uint8_t> changed_;  // to be saved
    std::set<std::string> locked_;
};

// Words that come out when another one is meant, again and again, although the two are not alike (WildGuesser). For
// words in standard().
class Misreadings {
public:
    // The user deleted `from` and typed `to`, which had not been among the suggestions.
    void corrected(const std::string& from, const std::string& to, double now);
    // The word was meant, so it does not stand for others any more.
    void used(const std::string& word, double now) { waiting_.push_back({"", word, now + 1}); }
    void deleted(const std::string& word);
    void update(double now);
    // What to offer if this word comes out: what it was replaced with most often, twice at least.
    std::vector<std::string> meant_by(const std::string& word) const;

    void save(std::ostream& out) const;
    void load(std::istream& in);

private:
    static constexpr size_t kRemembered = 10;
    struct Waiting {
        std::string from, to;
        double until;
    };
    std::map<std::string, std::vector<std::string>> replacements_;  // latest last
    std::vector<Waiting> waiting_;
};

}  // namespace nin
