// The whole thing: touches in, words out.
//
//     nin::SwipeEngine engine(nin::make_qwerty(), dictionary);
//     engine.down(id, position, time);   // then move(), and frame() for every frame on the screen
//     engine.up(id, position, time);
//     if (!engine.touching()) word = engine.candidates(1);
//     engine.clear();                    // before the next word
#pragma once
#include <map>
#include <optional>
#include <span>
#include <vector>

#include "nin/chaser.h"
#include "nin/completion.h"
#include "nin/dictionary.h"
#include "nin/keys.h"
#include "nin/sampler.h"
#include "nin/search.h"
#include "nin/timeline.h"

namespace nin {

// Two words in one go, without the space bar in between or with a tap that missed it.
struct WordBreakOptions {
    // A tap close above the space bar, between two other strokes, may be meant for it (Moopad +0xb44).
    bool at_space_taps = true;
    // A pause between strokes may be a space. The original calls this autospace and has it off by default (Moopad +0x7fd8).
    bool at_pauses = false;
    float pause = 0.25f;  // seconds (Moopad +0x7f9c)
    // A complete word stays open for so many seconds more, unless another one starts.
    float stay = 7;
    // When a third word starts, the first of two is settled, as the user saw it. The original goes on with all three, although it
    // can only tell two apart. It also joins a swipe to letters that were tapped slowly.
    bool settle = true;
    // Who taps this many letters at an even pace is slow, not at the end of the word. An undo() counts for two (Moopad +0x7fa0).
    int slow_strokes = 4;
};

struct EngineOptions {
    TimelineOptions timeline{};
    SearchOptions search{.visit_limit = 3, .effort = 1};
    WordBreakOptions breaks{};
};

class SwipeEngine {
public:
    // The dictionary has to outlive the engine.
    SwipeEngine(KeyboardGeometry keyboard, const Dictionary& dictionary, EngineOptions options = {});
    SwipeEngine(const SwipeEngine&) = delete;
    SwipeEngine& operator=(const SwipeEngine&) = delete;

    // Positions in pixels, times in seconds. `id` tells the fingers apart.
    void down(int id, Vec2 pos, double time);
    void move(int id, Vec2 pos, double time);
    void up(int id, Vec2 pos, double time);
    void cancel(int id) { touches_.erase(id); }
    // A long press, to be asked on every frame: the only finger rests where it touched down.
    bool held(int id, double seconds = 0.34f) const;
    // The finger is lifted after a long press for exactly this letter, a plain or an accented one in lower case. It goes on
    // with the word, for which accents count then. False, and nothing typed, for what is no letter.
    bool choose(int id, char32_t letter, double time);
    void frame(double time, double elapsed);

    bool touching() const { return !touches_.empty(); }
    bool touching(int id) const { return touches_.contains(id); }
    // What the fingers did since the last clear(), without the ones that are still down.
    const std::vector<Stroke>& strokes() const { return strokes_; }
    void clear() {
        next_word_.clear();
        next_word();
    }
    // The word is done. What started_new_word() found stays.
    void next_word();
    // Takes back the last strokes, all those that overlap. False if there are none.
    bool undo();
    // How often that happened in this word (Moopad +0x2affc).
    int undone() const { return undone_; }

    // The words the strokes may stand for, best first. The text may be two words.
    std::vector<Candidate> candidates(size_t most);
    // The same for the first `count` strokes, in the order they ended.
    std::vector<Candidate> candidates(size_t most, size_t count);
    // Longer words that begin with what the strokes may stand for, best first. The ones used lately come before others.
    std::vector<Completion> completions(const RecentWords& recent, size_t most, double now);
    // How many of the strokes to take. When the last ones turn a good word into nonsense, it is better to leave them out.
    size_t sensible_strokes();

    // With at_pauses: whether a touch at `time` starts another word. If so, take the candidates and clear() before down().
    bool starts_new_word(Vec2 pos, double time) const;
    // With at_pauses, after up(): whether the last stroke belongs to another word after all, as it is a swipe after a pause and
    // not one more tap. If so, it is not among the strokes until next_word(): take the candidates before that.
    bool started_new_word();
    // With at_pauses: how long after a stroke another one starts a new word, in seconds. Negative while letters are tapped slowly.
    float pause_needed() const;
    // Whether that much time passed for swipes, whatever the last strokes were.
    bool paused(Vec2 pos, double time) const { return expected_pause() <= pause_before(pos, time); }
    // Puts the strokes from `second_from` on aside until next_word(), and leaves the first `first` ones.
    void split(size_t first, size_t second_from);
    // With at_pauses: whether the word is complete because nothing happened for long enough. To be asked on every frame.
    bool finished_by_pause(double time) const;

    const KeyboardGeometry& keyboard() const { return keyboard_; }
    // For another layout or size. Drops what the fingers did.
    void set_keyboard(KeyboardGeometry keyboard) {
        touches_.clear();
        clear();
        keyboard_ = std::move(keyboard);
    }
    EngineOptions& options() { return options_; }

    // For replaying recordings
    void start(int id, double time);
    StrokeSampler& touch(int id) { return touches_.at(id); }
    const StrokeSampler& touch(int id) const { return touches_.at(id); }
    void release(int id, double time);

private:
    struct Pause;

    void add(Stroke stroke);
    std::vector<Candidate> search(const Timeline& timeline, const SearchOptions& options, size_t most) const;
    std::vector<Candidate> search_part(std::span<const Stroke> strokes, size_t most) const;
    void add_two_words(std::vector<Candidate>& words, size_t first_until, size_t second_from, float factor) const;
    // The strokes before the last group of overlapping ones, among the first `count`.
    size_t without_last(size_t count) const;
    int space_tap(const Timeline& t) const;
    int possessive(const Timeline& t) const;
    Pause longest_pause() const;
    bool steady_taps() const;
    bool only_taps() const;
    float pause_before(Vec2 pos, double time) const;
    bool pecking() const;
    std::vector<const Stroke*> by_start() const;
    bool together(const Stroke& a, const Stroke& b) const;
    float expected_pause() const { return options_.breaks.pause * impatience_.value; }
    float expected_pause(Vec2 from, Vec2 to, int points) const;

    KeyboardGeometry keyboard_;
    const Dictionary& dictionary_;
    EngineOptions options_;
    std::map<int, StrokeSampler> touches_;
    std::vector<Stroke> strokes_;  // by the time they end
    std::vector<Stroke> next_word_;
    int undone_ = 0;
    std::vector<std::optional<float>> best_scores_;  // for the first so many strokes, as far as they were needed
    Chaser<float> impatience_;  // a word split at a short pause makes shorter ones expected for a while (AutospaceModule +0x330)
};

}  // namespace nin
