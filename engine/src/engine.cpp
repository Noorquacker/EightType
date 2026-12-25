#include "nin/engine.h"

#include <algorithm>
#include <cmath>
#include <iterator>
#include <utility>

#include "legacy_sort.h"
#include "nin/tuning.h"

namespace nin {
namespace {

void skip(TouchPoint& p) {
    p.flags |= kDoubleSkippable;
    sync_importance(p);
}

// Thumbs that meet push each other aside. Such a move at the start of a stroke, away from where the other finger just was,
// is not a letter.
template <class Points>
bool skip_pushed_start(Stroke& s, const Points& other, float unit) {
    if (s.points.size() < 2 || !s.points[0].has(kDetachable) || other.empty()) return false;
    TouchPoint& first = s.points[0];
    const Vec2 push = (first.smoothed - s.points[1].smoothed).normalized();
    for (const TouchPoint& p : other) {
        const Vec2 d = p.smoothed - first.smoothed;
        const double since = first.time - p.time;
        if (d.length() < unit * 3.0f && since < 0.15 && since > 0.02 && double(dot(push, d.normalized())) > 0.64) {
            skip(first);
            return true;
        }
    }
    const TouchPoint& last = other.back();
    const float since = float(first.time - last.settle_time);
    if (!(double(dot((last.smoothed - first.smoothed).normalized(), push)) > 0.965 && since >= 0 && double(since) < 0.1)) return false;
    skip(first);
    return true;
}

// The same at the end of a stroke, towards the place the other finger touches next.
bool skip_pulled_end(Stroke& s, const Stroke& next) {
    if (s.points.size() < 2 || next.points.empty()) return false;
    TouchPoint& last = s.points.back();
    if (!last.has(kDetachable) || last.has(kDoubleSkippable)) return false;
    const Vec2 ahead = next.points[0].rest - last.smoothed, way = last.smoothed - s.points[s.points.size() - 2].smoothed;
    const double since = next.start_time - s.end_time;
    if (!(std::fabs(deg(angle_between(way, ahead))) <= 45 && since >= 0 && since <= double(0.24f))) return false;
    skip(last);
    return true;
}

}  // namespace

struct SwipeEngine::Pause {
    float duration = -1;
    int before = -1;        // stroke
    float likelihood = 0;   // of being a space; how much two words count compared to one
};

SwipeEngine::SwipeEngine(KeyboardGeometry keyboard, const Dictionary& dictionary, EngineOptions options)
    : keyboard_(std::move(keyboard)), dictionary_(dictionary), options_(std::move(options)) {
    impatience_.reset(1);
}

void SwipeEngine::start(int id, double time) {
    touches_.erase(id);
    touches_.emplace(std::piecewise_construct, std::forward_as_tuple(id), std::forward_as_tuple(keyboard_, time));
}

void SwipeEngine::down(int id, Vec2 pos, double time) {
    start(id, time);
    move(id, pos, time);
}

void SwipeEngine::move(int id, Vec2 pos, double time) {
    if (const auto t = touches_.find(id); t != touches_.end()) t->second.move(pos, time);
}

void SwipeEngine::frame(double time, double elapsed) {
    for (auto& [id, t] : touches_) t.frame(time, elapsed);
    impatience_.chase(0.01f, float(elapsed * 60.0), 0.004f);
}

void SwipeEngine::up(int id, Vec2 pos, double time) {
    const auto t = touches_.find(id);
    if (t == touches_.end()) return;
    t->second.record(pos, time);
    release(id, time);
}

void SwipeEngine::release(int id, double time) {
    const auto t = touches_.find(id);
    Stroke s = t->second.release(time);
    touches_.erase(t);
    add(std::move(s));
}

bool SwipeEngine::held(int id, double seconds) const {
    const auto t = touches_.find(id);
    return t != touches_.end() && touches_.size() == 1 && t->second.rested(seconds);
}

// The original ends the word before an accent, which spoils both of its halves (AltChooser::handleRelease, Moopad::hardAdd). Its
// search does know accents, from layouts that have keys for them.
bool SwipeEngine::choose(int id, char32_t letter, double time) {
    const auto t = touches_.find(id);
    if (t == touches_.end()) return false;
    const Vec2 at = t->second.down_pos();
    touches_.erase(t);
    const int found = keyboard_.find_key(int(at.x), int(at.y));
    if (found < 0 || dictionary_letter(letter) == kWildcard) return false;
    const Key& key = keyboard_.keys[size_t(found)];
    if (!key.letter || key.letter == ' ' || key.letter == kWildcard) return false;

    // For the search it is a tap in the middle of the key. How long it took says nothing about double letters.
    constexpr double kTap = 0.08, kFrame = 1.0 / 60;
    const double start = time - kTap;
    StrokeSampler tap(keyboard_, start);
    tap.move(key.center, start);
    for (double after = kFrame; after < kTap; after += kFrame) tap.frame(start + after, kFrame);
    Stroke s = tap.lift(key.center, time);
    for (auto* points : {&s.points, &s.check_points})
        for (TouchPoint& p : *points) {
            std::erase_if(p.keys, [&](const KeyHit& k) { return k.letter != key.letter; });
            for (KeyHit& k : p.keys) {
                k.letter = dictionary_letter(letter);  // another one than the key's for æ, œ and ß
                k.altness = letter < 0x80 ? 0 : int(letter);
            }
        }
    add(std::move(s));
    return true;
}

void SwipeEngine::add(Stroke s) {
    s.order = int(strokes_.size());
    bool pushed = false;
    for (const auto& [other, touch] : touches_)
        if (!pushed) pushed = touch.with_points([&](const auto& points) { return skip_pushed_start(s, points, keyboard_.unit); });
    for (const Stroke& other : strokes_)
        if (!pushed) pushed = skip_pushed_start(s, other.points, keyboard_.unit);
    for (Stroke& other : strokes_)
        if (skip_pulled_end(other, s)) {
            best_scores_.clear();
            break;
        }
    strokes_.push_back(std::move(s));
}

namespace {

// Below this score of the best word, other explanations are considered.
constexpr float kDoubtful = 7.4f;
// A tap for the space bar that missed it costs the words this much.
constexpr float kSpaceTapFactor = 0.55f;

}  // namespace

std::vector<Candidate> SwipeEngine::search(const Timeline& timeline, const SearchOptions& options, size_t most) const {
    Search search(timeline, dictionary_, keyboard_, options);
    search.run();
    return search.results(most);
}

// A part of the strokes as a word of its own.
std::vector<Candidate> SwipeEngine::search_part(std::span<const Stroke> strokes, size_t most) const {
    if (strokes.empty()) return {};
    Timeline t;
    t.gather({strokes.begin(), strokes.end()}, keyboard_, options_.timeline);
    // The original runs these with the general limits, as it resets the ones it has just set.
    SearchOptions options = options_.search;
    options.visit_limit = 4;
    options.effort = -1;
    return search(t, options, most);
}

std::vector<Candidate> SwipeEngine::candidates(size_t most, size_t count) {
    if (count >= strokes_.size()) return candidates(most);
    std::vector<Stroke> all = strokes_;
    strokes_.resize(count);
    std::vector<Candidate> words = candidates(most);
    strokes_ = std::move(all);
    return words;
}

std::vector<Completion> SwipeEngine::completions(const RecentWords& recent, size_t most, double now) {
    if (strokes_.empty()) return {};
    Timeline t;
    t.gather(strokes_, keyboard_, options_.timeline);
    return complete(t, dictionary_, keyboard_, recent, candidates(9), most, now);
}

size_t SwipeEngine::without_last(size_t count) const {
    double start = 1e300;
    while (count > 0) {
        start = std::min(start, strokes_[--count].start_time);
        if (std::all_of(strokes_.begin(), strokes_.begin() + std::ptrdiff_t(count), [&](const Stroke& s) { return s.end_time <= start; })) break;
    }
    return count;
}

bool SwipeEngine::undo() {
    if (strokes_.empty()) return false;
    strokes_.resize(without_last(strokes_.size()));
    best_scores_.resize(strokes_.size() + 1);
    undone_ = strokes_.empty() ? 0 : undone_ + 1;
    return true;
}

void SwipeEngine::next_word() {
    strokes_.clear();
    best_scores_.clear();
    undone_ = 0;
    for (Stroke& s : std::exchange(next_word_, {})) add(std::move(s));
}

void SwipeEngine::split(size_t first, size_t second_from) {
    next_word_.assign(std::make_move_iterator(strokes_.begin() + std::ptrdiff_t(second_from)), std::make_move_iterator(strokes_.end()));
    strokes_.resize(first);
    best_scores_.clear();
}

// (MooMergeBuffer::getSweepChoice)
size_t SwipeEngine::sensible_strokes() {
    best_scores_.resize(strokes_.size() + 1);
    const auto best = [&](size_t count) {
        std::optional<float>& score = best_scores_[count];
        if (!score) {
            const std::vector<Candidate> words = candidates(1, count);
            score = words.empty() ? 0.0f : words[0].score;
        }
        return *score;
    };
    size_t count = strokes_.size(), fewer = without_last(count);
    if (!fewer) return count;
    float score = best(count);
    constexpr float kSurelyFine = 4;  // more than a fifth of any score
    for (; fewer && score < kSurelyFine; fewer = without_last(count)) {
        const float before = best(fewer);
        if (0.5f < score && before * 0.2f < score) break;
        score = before;
        count = fewer;
    }
    return count;
}

// (MooMergeBuffer::update)
std::vector<Candidate> SwipeEngine::candidates(size_t most) {
    if (strokes_.empty()) return {};
    Timeline t;
    t.gather(strokes_, keyboard_, options_.timeline);
    std::vector<Candidate> words = search(t, options_.search, std::max(most, size_t(7)));
    const bool doubtful = words.empty() || words[0].score < kDoubtful;
    bool tried = false;
    if (options_.breaks.at_space_taps && doubtful && !t.only_taps)
        if (const int tap = space_tap(t); tap >= 0) {
            add_two_words(words, size_t(tap), size_t(tap) + 1, kSpaceTapFactor);
            tried = true;
        }
    if (options_.breaks.at_pauses && !tried && !(t.only_taps && steady_taps()))
        if (const Pause p = longest_pause(); p.likelihood > 0.36f) {
            add_two_words(words, size_t(p.before), size_t(p.before), p.likelihood);
            if (!words.empty() && words[0].second_word) {
                const float shorter = p.duration / options_.breaks.pause * 0.85f;
                impatience_.value = std::min(impatience_.value, shorter);
                impatience_.middle = std::min(impatience_.middle, shorter);
            }
            tried = true;
        }
    if (doubtful && !tried)
        if (const int s = possessive(t); s > 0) {
            const auto end = search_part(std::span(strokes_).subspan(size_t(s)), 1);
            if (!end.empty() && end[0].text == "'s") add_two_words(words, size_t(s), size_t(s), kSpaceTapFactor);
        }
    if (words.size() > most) words.resize(most);
    return words;
}

// Reads the strokes as two words (PathResult::mergeFromSpaceSplitters).
void SwipeEngine::add_two_words(std::vector<Candidate>& words, size_t first_until, size_t second_from, float factor) const {
    const std::span<const Stroke> all(strokes_);
    const auto first = search_part(all.first(first_until), 1), second = search_part(all.subspan(second_from), 3);
    if (first.empty()) return;
    for (const Candidate& c : second)
        words.push_back({first[0].text + (c.text == "'s" ? "" : " ") + c.text, (first[0].score + c.score) * 0.5f * factor,
                         first[0].skipped_letters + c.skipped_letters, int(second_from), int(first_until)});
    legacy_sort(words.begin(), words.end(), [](const Candidate& a, const Candidate& b) { return b.score < a.score; });
}

// The stroke that may have been meant for the space bar, or -1: a tap right above it, lower than what is around it.
int SwipeEngine::space_tap(const Timeline& t) const {
    const Key* space = keyboard_.space_bar();
    if (!space) return -1;
    const float from = float(int(double(space->top) + double(keyboard_.row_height) * double(-0.74f)));
    const float lower = keyboard_.row_height * 0.23f;
    const auto& strokes = t.strokes;
    for (size_t i = 1; i + 1 < strokes.size(); ++i) {
        const Stroke& tap = strokes[i];
        if (!tap.is_simple_tap(keyboard_) || !(from < tap.down_pos.y)) continue;
        const float y = tap.lowest_y();
        float before = 0;
        for (size_t j = 0; j < i; ++j) before = std::max(before, strokes[j].lowest_y());
        bool alone = lower + before < y;
        for (size_t j = 0; alone && j < strokes.size(); ++j) {
            const Stroke& s = strokes[j];
            if (j == i) continue;
            if (j > i) alone = (s.down_pos.x - tap.down_pos.x) / keyboard_.key_width < 1.4f ? lower + s.lowest_y() < y : s.lowest_y() < y;
            if (s.overlaps(tap) && (s.encloses(tap) || tap.encloses(s))) alone = false;
        }
        if (alone) return int(i);
    }
    return -1;
}

// The stroke that starts an 's at the end, or -1.
int SwipeEngine::possessive(const Timeline& t) const {
    if (t.stops.size() < 4) return -1;
    const TouchPoint &apostrophe = *t.stops[t.stops.size() - 2], &s = *t.stops.back();
    if (!s.probably('s', 3) || !apostrophe.probably(kWildcard, 3) || !apostrophe.has(kFirstPoint)) return -1;
    return int(apostrophe.stroke - t.strokes.data());
}

// Short ways between two taps take time as well, which is not a pause.
float SwipeEngine::expected_pause(Vec2 from, Vec2 to, int points) const {
    const float units = keyboard_.unit_distance(from, to);
    float part = tuning::AutospaceModule_calculateTimingReductionBetweenTouches(units);
    if (units < 0.45f && points == 1) part += 0.05f;
    return part * options_.breaks.pause * 4.0f;
}

std::vector<const Stroke*> SwipeEngine::by_start() const {
    std::vector<const Stroke*> out;
    for (const Stroke& s : strokes_) out.push_back(&s);
    std::stable_sort(out.begin(), out.end(), [](const Stroke* a, const Stroke* b) { return a->start_time < b->start_time; });
    return out;
}

// Whether two strokes overlap, directly or with others in between.
bool SwipeEngine::together(const Stroke& a, const Stroke& b) const {
    double end = -1;
    const Stroke &first = a.start_time < b.start_time ? a : b, &second = &first == &a ? b : a;
    for (const Stroke* s : by_start()) {
        if (s == &first) end = s->end_time;
        else if (end >= 0 && s->start_time < end) end = std::max(end, s->end_time);
        else if (end >= 0) return false;
        if (s == &second) return true;
    }
    return false;
}

// Letters tapped at an even pace come from somebody who types slowly. A pause that breaks the pace later does not count.
bool SwipeEngine::steady_taps() const {
    const std::vector<const Stroke*> strokes = by_start();
    bool even = true;
    for (size_t n = 3; n <= strokes.size(); ++n) {
        float interval = 0;
        for (size_t i = 1; i < n; ++i) interval = float(double(interval) + (strokes[i]->start_time - strokes[i - 1]->start_time));
        interval /= float(n - 1);
        even = true;
        for (size_t i = 1; i < n; ++i) {
            const float d = float(strokes[i]->start_time - strokes[i - 1]->start_time);
            if (float(double(interval) * 1.2) < d || d < interval * 0.8f) even = false;
        }
        if (even && (n >= 4 || interval > 0.2f)) return true;
    }
    return even;
}

// (PathSearch::getStatsForTimedAutospace, AutospaceModule::syncAutospaceStatsPostSearch)
SwipeEngine::Pause SwipeEngine::longest_pause() const {
    Pause longest;
    float usual = 0;
    std::vector<std::pair<int, float>> pauses;
    const std::vector<const Stroke*> strokes = by_start();
    const Stroke* second_word = nullptr;
    double end = strokes[0]->end_time;
    Vec2 at = strokes[0]->up_pos;
    for (size_t i = 1; i < strokes.size(); ++i) {
        const Stroke& s = *strokes[i];
        if (!(s.start_time <= end + 0.01)) {
            const float duration = float(s.start_time - end);
            if (options_.breaks.pause < duration)
                for (auto& [stroke, d] : pauses) d = 0.01f;
            pauses.push_back({int(&s - strokes_.data()), duration});
            if (longest.duration < duration || options_.breaks.pause < duration) {
                int points = 0;
                for (size_t k = i; k < strokes.size(); ++k) points += int(strokes[k]->points.size());
                longest.duration = duration;
                second_word = &s;
                usual = expected_pause(s.down_pos, at, points);
            }
            end = s.end_time;
            at = s.up_pos;
        } else if (end < s.end_time) {
            end = s.end_time;
            at = s.up_pos;
        }
    }
    if (!second_word) return longest;
    // The strokes are in the order they ended. The second word starts at the first one that is together with the one after
    // the pause; if that is another one, the pause counts as one of the others below, as in the original.
    longest.before = 0;
    while (longest.before < int(strokes_.size()) && &strokes_[size_t(longest.before)] != second_word &&
           !together(strokes_[size_t(longest.before)], *second_word))
        ++longest.before;
    if (!(longest.duration > 0.04f)) return longest;
    const auto others = std::count_if(pauses.begin(), pauses.end(), [&](const auto& p) {
        return p.first != longest.before && p.second / longest.duration > 0.7f;
    });
    // Who pauses like that all the time does not mean anything by it.
    const float relative = (longest.duration - usual) / expected_pause();
    if (others == 0) longest.likelihood = tuning::AutospaceModule_syncAutospaceStatsPostSearch_1(relative);
    if (others == 1) longest.likelihood = tuning::AutospaceModule_syncAutospaceStatsPostSearch_0(relative);
    return longest;
}

namespace {

// After this long, a pause ends the word whatever the strokes look like.
float longest_wait(float pause) { return std::max(std::min(pause + 0.25f, 0.67f), pause); }

}  // namespace

bool SwipeEngine::only_taps() const {
    return std::all_of(strokes_.begin(), strokes_.end(), [&](const Stroke& s) { return s.is_simple_tap(keyboard_); });
}

// Since the last stroke, without the time it takes to get there.
float SwipeEngine::pause_before(Vec2 pos, double time) const {
    const auto last = std::max_element(strokes_.begin(), strokes_.end(), [](const Stroke& a, const Stroke& b) { return a.end_time < b.end_time; });
    return float(time - last->end_time) - expected_pause(last->up_pos, pos, 1);
}

// Whether the pauses between the letters are those of somebody who types slowly (AutospaceModule +0x3a4).
bool SwipeEngine::pecking() const {
    if (!only_taps() || !steady_taps()) return false;
    if (int(strokes_.size()) + 2 * undone_ >= options_.breaks.slow_strokes) return true;
    constexpr double kSlow = 0.2;
    return strokes_.size() == 3 && by_start().back()->start_time - by_start().front()->start_time > 2 * kSlow;
}

// (AutospaceModule::newPressShouldAutomerge, automergeAllowanceCheck)
bool SwipeEngine::starts_new_word(Vec2 pos, double time) const {
    if (!options_.breaks.at_pauses || strokes_.empty() || !touches_.empty() || pecking()) return false;
    const int key = keyboard_.find_key(int(pos.x), int(pos.y));
    if (key < 0 || !keyboard_.keys[size_t(key)].letter || keyboard_.keys[size_t(key)].letter == ' ') return false;
    const float pause = pause_before(pos, time);
    if (longest_wait(expected_pause()) < pause) return true;
    return expected_pause() <= pause && !only_taps();
}

// (AutospaceModule::newTouchShouldAutomerge)
bool SwipeEngine::started_new_word() {
    if (!options_.breaks.at_pauses || strokes_.size() < 2 || strokes_.back().is_simple_tap(keyboard_)) return false;
    Stroke last = std::move(strokes_.back());
    strokes_.pop_back();
    const auto before = std::max_element(strokes_.begin(), strokes_.end(), [](const Stroke& a, const Stroke& b) { return a.end_time < b.end_time; });
    double start = last.start_time;
    for (const auto& [id, touch] : touches_) start = std::min(start, touch.start_time());
    const float pause = float(start - before->end_time) - expected_pause(before->up_pos, last.down_pos, int(last.points.size()));
    if ((!options_.breaks.settle && pecking()) || !(expected_pause() <= pause)) {
        strokes_.push_back(std::move(last));
        return false;
    }
    best_scores_.clear();
    next_word_.push_back(std::move(last));
    return true;
}

float SwipeEngine::pause_needed() const {
    return pecking() ? -1.0f : only_taps() ? longest_wait(expected_pause()) : expected_pause();
}

// (AutospaceModule::updateAutospaceTimedMerge)
bool SwipeEngine::finished_by_pause(double time) const {
    if (!options_.breaks.at_pauses || strokes_.empty() || !touches_.empty() || pecking()) return false;
    if (only_taps() && int(strokes_.size()) + 2 * undone_ >= options_.breaks.slow_strokes) return false;
    double end = strokes_[0].end_time;
    for (const Stroke& s : strokes_) end = std::max(end, s.end_time);
    return double(longest_wait(expected_pause()) + options_.breaks.stay) < time - end + -0.14;
}

}  // namespace nin
