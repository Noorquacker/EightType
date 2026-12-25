// The engine with everything around it that learns: suggestions for the word being typed, in its context.
//
//     nin::Composer composer(nin::make_qwerty(), nin::Dictionary::load(list));
//     composer.load(file);
//     composer.set_text_before("see you ", now);           // when the cursor went elsewhere
//     composer.engine().down(...), move, up, frame         // as they come
//     for (auto& s : composer.suggestions(5, now)) ...     // best first
//     composer.commit(composer.suggestions(1, now)[0].text, now);
//
// The original spreads this over Moopad::syncPredictedText, performNeoMarkov and maybeReinforce*, and LangEnv.
// Times are in seconds, from one clock that goes on between sessions. The engine's touches have to use it too.
#pragma once
#include <iosfwd>
#include <optional>
#include <string>
#include <vector>

#include "nin/context.h"
#include "nin/engine.h"
#include "nin/learning.h"
#include "nin/text.h"

namespace nin {

struct Suggestion {
    std::string text;      // as it is to be written; may be two words
    float score = 0;
    bool literal = false;  // the letters that were tapped
    int first_word = 0, second_word = 0;  // of two words: how many strokes the first has, and where the second starts
};

struct ComposerOptions {
    float corrections_weight = 1;  // how much earlier corrections count (Moopad +0x96ec)
    float phrases_weight = 1;      // the same for phrases typed before (+0x96e8)
    bool auto_capitals = true;     // at the start of sentences
    bool curly_quotes = true;      // He’ll
};

class Composer {
public:
    Composer(KeyboardGeometry keyboard, Dictionary dictionary, EngineOptions engine = {}, ComposerOptions options = {});
    Composer(const Composer&) = delete;
    Composer& operator=(const Composer&) = delete;

    SwipeEngine& engine() { return engine_; }
    const Dictionary& dictionary() const { return dictionary_; }
    CorrectionMemory& corrections() { return corrections_; }
    ComposerOptions& options() { return options_; }

    // The text in front of the cursor, one paragraph at most. Not needed after commit() and delete_last().
    void set_text_before(std::string_view text, double now);

    // With pauses, before a touch that does not start a new word: whether it is the third one, as suggestions() already begins with
    // two. If so, only the strokes of the first are left until it is committed; take the suggestions again before and after that.
    bool first_word_done(Vec2 pos, double time);

    // What the user says about a word, whatever its case. See WordLearner.
    WordLearner& words() { return learner_; }

    // Capital letters for the word being typed. The user's choice lasts until the next commit(), or on with kLock.
    Shift shift() const { return shift_ ? *shift_ : options_.auto_capitals && sentence_start_ ? Shift::kNext : Shift::kNone; }
    void set_shift(Shift s) { shift_ = s; }

    std::vector<Suggestion> suggestions(size_t most, double now);
    // Longer words that begin with what was typed, best first.
    std::vector<Completion> completions(size_t most, double now);
    // Phrases that may come next, before anything is typed.
    std::vector<Expectations::Phrase> next_phrases() const;

    // The user goes on with a suggestion, or with any other text. Clears the engine.
    void commit(const std::string& text, double now);
    void end_sentence(char mark, double now);
    // Takes back the last strokes of the word being typed; false if there is none. Who corrects letters means them, so tapped
    // text comes first from then on, and context does not count.
    bool undo();
    // Forgets the word being typed.
    void clear() { engine_.clear(); }
    // The word committed last is deleted again.
    void delete_last(double now);
    // Another suggestion is chosen for the word committed last.
    void replace_last(const std::string& text, double now);
    const std::vector<Suggestion>& last_suggestions() const { return last_.suggestions; }
    // For a word further back that the cursor is put on: what else it could have been. The word itself comes first; nothing if
    // it was not typed here lately (MoopadReplaceableHistory).
    std::vector<Suggestion> suggestions_for(std::string_view written) const;
    // One of these is chosen. The text around does not change.
    void replace(const std::string& from, const std::string& to, double now);

    // To be called now and then, a frame will do: carries out what was learned a few seconds ago.
    void update(double now);

    void save(std::ostream& out) const;
    void load(std::istream& in);

private:
    struct Committed {
        std::vector<std::string> tokens;
        std::vector<Suggestion> suggestions;  // the chosen one first
        double time = 0;
        std::vector<std::string> before;  // tokens, the last one first
    };
    struct Correction {
        std::string before_that, before, from, to;
        double time;
    };
    static constexpr size_t kChoices = 100;

    std::string display(std::string_view text, Shift shift) const;
    std::vector<std::string> words_before() const;
    float context_factor(const std::string& text, const std::vector<std::string>& before, float pause, float phrases) const;
    void correct(const std::string& from, const std::string& to, const std::vector<std::string>& before, double now);
    std::vector<Committed>::const_iterator choice(std::string_view written) const;
    void learn(const std::string& text, const std::vector<Suggestion>& offered, double now);
    void settle();
    void expect();

    ComposerOptions options_;
    Dictionary dictionary_;
    SwipeEngine engine_;
    WordLearner learner_;
    CorrectionMemory corrections_;
    PhraseHistory history_;
    RecentWords recent_;
    Misreadings misreadings_;
    Expectations expected_;

    std::vector<std::string> before_;  // tokens of the paragraph up to the last word
    bool whole_ = true;                // it starts with the first of them
    Committed last_;                   // can still be changed
    std::vector<Committed> choices_;   // for the words before it, without tokens
    double last_time_ = -1e9;
    bool sentence_start_ = true;
    std::optional<Shift> shift_;
    std::optional<Committed> deleted_;
    std::vector<Correction> waiting_;
};

}  // namespace nin
