// Finds the words a gesture may stand for: a beam search through the dictionary along the timeline (PathSearch).
#pragma once
#include <deque>
#include <map>
#include <memory>
#include <string>
#include <unordered_map>
#include <vector>

#include "nin/dictionary.h"
#include "nin/timeline.h"
#include "nin/word_coverage.h"

namespace nin {

struct Path;

struct SearchOptions {
    // How many paths with the same spelling are followed (Moopad +0x333f0).
    int visit_limit = 4;
    // 0 to 1: how much work to put in (Moopad +0x12ac). Negative: decide by the length of the word.
    float effort = -1;
    float word_score_exponent = 1;  // Moopad +0x96e4
    // Letters are only doubled by resting on the key (Moopad +0x7fa4).
    bool explicit_doubles = false;
    // Words the context makes likely, 0 to 1 (PathSearch +0x39c).
    std::map<std::string, float> expected_words = {};
};

struct Candidate {
    std::string text;
    float score = 0;
    int skipped_letters = 0;
    int second_word = 0;  // the stroke the second word starts with, if the text is two words
    int first_word = 0;   // how many strokes the first one has: all before, but for a tap that was meant for the space bar
};

class Search {
public:
    Search(const Timeline& timeline, const Dictionary& dictionary, const KeyboardGeometry& keyboard, SearchOptions options = {});
    ~Search();
    Search(const Search&) = delete;
    Search& operator=(const Search&) = delete;

    void run();
    bool step();  // follows one path; false when there is nothing left worth following
    std::vector<Candidate> results(size_t most);

    WordCoverage& coverage() { return coverage_; }
    int steps() const { return int(followed_.size()); }
    const std::vector<const Path*>& followed() const { return followed_; }  // every path taken up, in order
    float cutoff(int letters);  // paths of this length with a lower score are dropped

private:
    // Paths wait in one queue for each of the first lengths, and one for the rest.
    struct Queue {
        int limit = 0, taken = 0;
        std::vector<Path*> heap;
    };
    // Scores seen among the paths of one length (StepScoreStats).
    struct LengthStats {
        int allowance = 36;
        float relative_cutoff = 0.25f;
        float best = 0, cutoff_score = 0, cutoff = 0;
        int queued = 0, arrived = 0;
        int excess = 0;  // paths that do not count because their word has too many
        std::vector<const Path*> best_paths;
        std::unordered_map<uint64_t, int> paths_of_word;
    };
    struct Ways;

    Path& new_path(const Path& from);
    LengthStats& stats(int length);
    Path* take_next();
    void push(Path& p);
    void record_queued(LengthStats& s, const Path& p);
    void add_result(Path& p);

    void start_word(const Path& p, Stroke& stroke, std::vector<TouchPoint>& points);
    void continue_word(const Path& p);
    void branch(const Path& p, const TouchPoint& point, const KeyHit& key, const Ways& ways, double time, double touch_time);
    void extend(const Path& p, const TouchPoint& point, const KeyHit& key, int mode, char skipped, double time, double touch_time);

    bool rescore(Path& p, float before, float after, float cutoff) const;
    float skip_multiplier(int skipped, float length) const;
    void sync_coverage(Path& p);
    void sync_revisits(Path& p, const Path& before, const TouchPoint& point) const;
    void mark_visited(Path& p, const TouchPoint& point, bool same_letter) const;
    void pass_stops(Path& p, double until, int finger) const;
    void sync_missed(Path& p) const;
    void score_repeat(Path& p, const Path& before, const TouchPoint& point) const;
    bool score_slides(Path& p, const Path& before, const TouchPoint& point, const KeyHit& key, float& penalty) const;
    struct Slide;
    void score_slide(Path& p, const Slide& slide, float& penalty) const;
    void score_heuristic(Path& p) const;
    void score_final(Path& p) const;
    float missed_stops_multiplier(const Path& p) const;
    float check_point_multiplier(const Path& p) const;
    float accent_multiplier(const Path& p) const;
    float repeat_at_end_multiplier(const Path& p) const;
    float word_multiplier(const Path& p) const;

    const Timeline& timeline_;
    const Dictionary& dictionary_;
    const KeyboardGeometry& keyboard_;
    const SearchOptions options_;
    WordCoverage coverage_;

    struct Arena;  // all paths of the search; they point to each other
    std::unique_ptr<Arena> paths_;
    Queue queues_[4];
    std::deque<LengthStats> stats_;
    struct Visits {
        bool full = false;
        int count = 0;
    };
    std::unordered_map<uint64_t, Visits> visits_;
    std::unordered_map<uint64_t, int> arrivals_;
    std::map<std::string, Path*> results_;
    std::vector<const Path*> followed_;
    unsigned key_stamp_ = 0;
};

}  // namespace nin
