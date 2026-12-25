#include "nin/search.h"

#include <algorithm>
#include <cmath>

#include "legacy_sort.h"
#include "nin/penalty.h"
#include "nin/tuning.h"
#include "path.h"

namespace nin {
namespace {

enum Mode { kPlain, kAfterApostrophe, kSkipping };

bool less_score(const Path* a, const Path* b) { return a->score < b->score; }
bool more_score(const Path* a, const Path* b) { return b->score < a->score; }

// Identifies the letters of a path.
uint64_t word_id(const TriePath& t) { return uint64_t(t.node_index()) << 32 | uint32_t(t.length()); }

float apostrophe_multiplier(int apostrophes) {
    static constexpr float by_count[] = {1.0f, 0.96f, 0.8f};
    return apostrophes < 3 ? by_count[apostrophes] : 0.6f;
}

}  // namespace

std::string Path::typed() const {
    std::string out;
    for (const Path* p : steps()) out += char(p->step.letter);
    return out;
}

std::vector<const Path*> Path::steps() const {
    std::vector<const Path*> out;
    for (const Path* p = this; p->parent; p = p->parent) out.push_back(p);
    std::reverse(out.begin(), out.end());
    return out;
}

// The dictionary's ways to go on with a letter.
struct Search::Ways {
    bool plain = false, after_apostrophe = false;
    std::vector<char> skipping;

    // Skipping a letter is only allowed for the most promising paths.
    Ways(const Path& p, char letter) {
        plain = p.trie.can_advance(letter);
        const char apostrophe[] = {kWildcard, letter};
        after_apostrophe = p.trie.can_advance(std::string_view(apostrophe, 2));
        if (p.arrival_of_word < 4 && p.arrival_of_length <= 5 && p.letters > 2) p.trie.letters_before(letter, skipping);
    }
    bool any() const { return plain || after_apostrophe || !skipping.empty(); }
};

// A finger's way between two letters against the way between their keys
struct Search::Slide {
    SlideDeltas moved;
    Vec2 between_keys;
    bool history;  // with an earlier letter than the last one
    float weight;
};

struct Search::Arena {
    std::deque<Path> paths;
};

Search::Search(const Timeline& timeline, const Dictionary& dictionary, const KeyboardGeometry& keyboard, SearchOptions options)
    : timeline_(timeline), dictionary_(dictionary), keyboard_(keyboard), options_(std::move(options)), coverage_(timeline), paths_(std::make_unique<Arena>()) {
    // Short words are searched more thoroughly at the start, long ones at the end.
    const float e = tuning::PathSearch_syncStepAllowances(coverage_.predicted_length());
    const int limits[4] = {int(e * 25.0f + (1 - e) * 7.0f), int(e * 45.0f + (1 - e) * 24.0f), int(e * 65.0f + (1 - e) * 35.0f),
                           int(e * 50.0f + (1 - e) * 100.0f)};
    for (int i = 0; i < 3; ++i) stats(i + 1).allowance = std::max(limits[i], 36);
    for (int i = 0; i < 4; ++i) queues_[i].limit = limits[i];
    if (options_.effort >= 0) {
        const float x = options_.effort, rest = (1 - x) * 5.0f;
        queues_[0].limit = 7;
        queues_[1].limit = int(x * 24.0f + rest);
        queues_[2].limit = int(x * 35.0f + rest);
        queues_[3].limit = int(x * 100.0f + (1 - x) * 19.0f);
    }

    Path& p = paths_->paths.emplace_back();
    p.trie = TriePath(dictionary);
    p.time = p.latest_time = p.latest_leave = timeline.start;
    p.latest_start = timeline.start + -double(0.04f);
    p.score = 999999.0f;
    for (int f : {1, 2}) {
        p.finger(f).finger = f;
        p.finger(f).time = p.finger(f).touch_time = timeline.start;
    }
    push(p);
}

Search::~Search() = default;

Path& Search::new_path(const Path& from) {
    Path& p = paths_->paths.emplace_back(from);
    p.arrival_of_word = p.arrival_of_length = 0;
    return p;
}

Search::LengthStats& Search::stats(int length) {
    while (int(stats_.size()) <= length) {
        LengthStats& s = stats_.emplace_back();
        const size_t i = stats_.size() - 1;
        if (i == 1) s.relative_cutoff = 0.1f;
        if (i > 3) s.allowance = 50;
    }
    return stats_[size_t(length)];
}

float Search::cutoff(int letters) { return stats(letters).cutoff; }

void Search::run() {
    while (step()) {}
}

Path* Search::take_next() {
    for (Queue& q : queues_)
        if (q.taken < q.limit && !q.heap.empty()) {
            return legacy_pop(q.heap, less_score);
        }
    return nullptr;
}

bool Search::step() {
    Path* p;
    for (;;) {
        p = take_next();
        if (!p) return false;
        if (p->letters < 2) break;
        Visits& v = visits_[word_id(p->trie)];
        if (v.full) continue;
        if (++v.count >= options_.visit_limit) v.full = true;
        break;
    }
    ++queues_[size_t(std::clamp(p->trie.length(), 1, 4) - 1)].taken;
    followed_.push_back(p);
    if (p->trie.length()) p->arrival_of_word = ++arrivals_[word_id(p->trie)];
    p->arrival_of_length = ++stats(p->letters).arrived;
    if (p->letters) {
        continue_word(*p);
        return true;
    }
    // The gather step made these; the search only marks which keys it has tried.
    for (const Stroke& s : timeline_.strokes) {
        if (s.end_time < p->latest_start) continue;
        start_word(*p, const_cast<Stroke&>(s), const_cast<Stroke&>(s).check_points);
        start_word(*p, const_cast<Stroke&>(s), const_cast<Stroke&>(s).points);
    }
    return true;
}

void Search::push(Path& p) {
    const int length = p.trie.length();
    record_queued(stats(length), p);
    legacy_push(queues_[size_t(std::clamp(length, 1, 4) - 1)].heap, &p, less_score);
}

// Keeps the cutoff at 3/4 of the worst score among the best paths, of which every word may only provide a few.
void Search::record_queued(LengthStats& s, const Path& p) {
    s.best = s.queued++ ? std::max(s.best, p.score) : p.score;
    if (s.cutoff_score < p.least_score) {
        legacy_push(s.best_paths, &p, more_score);
        if (options_.visit_limit <= s.paths_of_word[word_id(p.trie)]++) ++s.excess;
        while (size_t(s.excess + s.allowance) <= s.best_paths.size()) {
            const Path* worst = s.best_paths.front();
            int& count = s.paths_of_word[word_id(worst->trie)];
            if (s.best_paths.size() <= size_t(s.excess + s.allowance) && count <= options_.visit_limit) {
                s.cutoff_score = worst->least_score;
                break;
            }
            if (options_.visit_limit < count) --s.excess;
            --count;
            legacy_pop(s.best_paths, more_score);
        }
    }
    s.cutoff = std::max(s.cutoff_score * 0.75f, s.best * s.relative_cutoff);
}

void Search::add_result(Path& p) {
    if (std::isnan(p.score)) return;
    Path*& best = results_[p.text()];
    if (!best || best->score < p.score) best = &p;
}

std::vector<Candidate> Search::results(size_t most) {
    std::vector<Path*> heap;
    for (auto& [text, p] : results_) {
        // "cant" typed as such beats "can't".
        if (p->apostrophes && results_.count(p->typed())) {
            p->plain_spelling_exists = true;
            score_final(*p);
        }
        legacy_push(heap, p, less_score);
    }
    std::vector<Candidate> out;
    while (!heap.empty() && out.size() < most) {
        const Path* p = legacy_pop(heap, less_score);
        out.push_back({p->text(), p->score, p->skipped_letters, 0});
    }
    return out;
}

// Tries the first letter of a word on the points of a stroke.
void Search::start_word(const Path& p, Stroke& stroke, std::vector<TouchPoint>& points) {
    const auto& finger_stops = timeline_.finger_stops[stroke.finger != 1];
    const int finger_look_ahead = finger_stops.empty() ? 2 : finger_stops.front()->finger_look_ahead;
    const int look_ahead = timeline_.stops.empty() ? 2 : timeline_.stops.front()->look_ahead;
    const double start = p.finger(stroke.finger).time;
    for (const TouchPoint& q : points) {
        if (q.has(kCheckPoint) ? q.has(kFilteredOut) : !q.important) continue;
        if (q.finger_stop_index > finger_look_ahead && double(float(q.time - start)) > 0.14) continue;
        if (q.leave_time < start + -0.07) continue;
        if (q.stop_index > look_ahead - 1 && double(float(q.time - p.latest_time)) > 0.34) continue;
        double time = q.time;
        if (!(q.focus_duration < 0.12f) && time <= start) time = std::min(start, q.leave_time + -0.01);
        for (const KeyHit& k : q.keys)
            if (const Ways ways(p, char(k.letter)); ways.any()) branch(p, q, k, ways, time, time);
    }
}

// Tries the letters that may follow, as prepared by the timeline.
void Search::continue_word(const Path& p) {
    auto stop_of = [](const FingerState& f) -> const TouchPoint& { return f.point->stop ? *f.point->stop : *f.point; };
    const TouchPoint& from = stop_of(p.last(1));
    const FingerState& other_finger = p.finger(p.last_finger == 2 ? 1 : 2);
    // The other finger goes on from its own last stop, unless this one saw something of it before that.
    const auto* others = &from.next_other_finger;
    if (other_finger.used)
        if (const TouchPoint& o = stop_of(other_finger); from.first_next_other < o.first_next_same) others = &o.next_same_finger;

    ++key_stamp_;
    auto mine = from.next_same_finger.begin(), theirs = others->begin();
    while (mine != from.next_same_finger.end() || theirs != others->end()) {
        const bool take_theirs = mine == from.next_same_finger.end() || (theirs != others->end() && mine->score < theirs->score);
        const TouchPoint::NextTarget& next = take_theirs ? *theirs++ : *mine++;
        if (next.key->tried == key_stamp_) continue;
        next.key->tried = key_stamp_;
        const TouchPoint& q = *next.point;
        const FingerState& f = p.finger(q.finger);
        // One place on the way is not good for two different letters.
        if (next.key->letter != f.letter && (&q == f.point || &q == f.previous_point)) continue;
        const Ways ways(p, char(next.key->letter));
        if (!ways.any()) continue;

        const double after_last = 0.01 + f.time;
        double time, touch_time;
        if (q.focus_duration < 0.12f) {
            touch_time = q.settle_time;
            time = std::max(touch_time, after_last);
        } else {
            const double at = 0.01 + q.time;
            touch_time = at > after_last ? at : std::min(after_last, q.leave_time + -0.01);
            time = std::max(at, after_last);
        }
        branch(p, q, *next.key, ways, time, touch_time);
        // The finger may also have rested here for two letters.
        if (q.has(kCheckPoint) || p.step.point == &q || f.point != &q) continue;
        const double leave = std::max(f.time, q.leave_time);
        if (leave > time + 0.04 && double(q.duration) > 0.08) branch(p, q, *next.key, ways, leave, std::max(q.leave_time, 0.01 + q.time));
    }
}

void Search::branch(const Path& p, const TouchPoint& point, const KeyHit& key, const Ways& ways, double time, double touch_time) {
    if (ways.plain) extend(p, point, key, kPlain, 0, time, touch_time);
    if (ways.after_apostrophe) extend(p, point, key, kAfterApostrophe, 0, time, touch_time);
    for (const char c : ways.skipping) extend(p, point, key, kSkipping, c, time, touch_time);
}

// Scales the score by the change of one multiplier; false if the path is not worth following any more.
bool Search::rescore(Path& p, float before, float after, float cutoff) const {
    const float old = p.score;
    p.score = after / before * old;
    p.least_score = std::min(std::min(p.least_score, old), p.score);
    return !(p.score < std::max(cutoff, 2.0f));
}

// Adds a letter to a path, and queues the result if it still looks good.
void Search::extend(const Path& before, const TouchPoint& point, const KeyHit& key, int mode, char skipped, double time, double touch_time) {
    const float cut = cutoff(before.letters + 1);
    const Stroke& stroke = *point.stroke;
    const int stroke_index = int(&stroke - timeline_.strokes.data());

    float start_penalty = 0;
    if (before.letters == 0) {
        if (!point.important) {
            start_penalty = 25;
        } else if (point.stop_index != 0) {
            const double late = std::fabs(point.time - timeline_.first_focus);
            const float x = float(late) / 0.15f;
            start_penalty = point.has(kFirstPoint) && late < double(0.15f) ? x * x * 0.6f : 25.0f;
        }
    }
    float score = before.score - start_penalty;
    if (score < cut) return;

    Path& p = new_path(before);
    auto reject = [&] { paths_->paths.pop_back(); };
    const FingerState& same = before.finger(stroke.finger);
    FingerState& now = p.finger(stroke.finger);
    p.least_score = p.score;
    p.parent = &before;
    p.step = {&point, key.key, key.letter, key.altness, stroke_index, stroke.finger, 0};
    p.last_finger = stroke.finger;

    const char letter = char(key.letter);
    if (letter == ' ') {
        p.ends_with_space = true;
    } else {
        if (mode == kAfterApostrophe) {
            p.trie.advance(kWildcard);
            ++p.apostrophes;
        } else if (mode == kSkipping) {
            p.trie.advance(skipped);
            ++p.skipped_letters;
            ++p.letters;
        }
        p.trie.advance(letter);
        if (mode == kSkipping) {
            p.skip_mult = std::pow(skip_multiplier(p.skipped_letters, coverage_.predicted_length()), 1.7f);
            if (!rescore(p, before.skip_mult, p.skip_mult, cut)) return reject();
        }
    }
    ++p.letters;
    p.stop_index = point.stop_index;
    const bool same_letter = same.letter == key.letter, same_stroke = same.stroke == stroke_index;
    p.repeats_letter = same_letter && same_stroke;

    sync_coverage(p);
    if (!rescore(p, before.coverage_mult, p.coverage_mult, cut)) return reject();

    p.time = time;
    p.latest_time = std::max(p.latest_time, time);
    p.soft_index = std::max(p.soft_index, point.soft_index);
    p.latest_leave = std::max(p.latest_leave, (point.stop ? *point.stop : point).leave_time);

    // Going back in time
    if (touch_time < same.touch_time) p.backtouch_mult *= backtouch_multiplier(touch_time, same.touch_time) * (same_stroke ? 0.2f : 1.0f);
    if (time < p.latest_time) {
        const float e = timeline_.backtravel_exponent;
        p.backtravel_mult *= std::pow(backtravel_multiplier(time, before.time, false), e);
        p.mild_backtravel_mult *= std::pow(mild_backtravel_multiplier(time, before.latest_time), e);
    }
    if (!rescore(p, before.backtouch_mult * before.backtravel_mult, p.backtravel_mult * p.backtouch_mult, cut)) return reject();
    if (!rescore(p, before.mild_backtravel_mult, p.mild_backtravel_mult, cut)) return reject();
    // The original counts this one twice.
    if (!rescore(p, before.backtravel_mult, p.backtravel_mult, cut)) return reject();

    sync_revisits(p, before, point);
    if (!rescore(p, before.revisit_mult, p.revisit_mult, cut)) return reject();

    p.used_altness |= key.altness != 0;
    p.step.flags = uint16_t(same_letter * Step::kSameLetter | point.has(kFirstPoint) * Step::kFirstPoint |
                            point.has(kLastPoint) * Step::kLastPoint | point.important * Step::kImportant);
    now.previous_point = now.point;
    now.point = &point;
    now.key = key.key;
    now.pos = point.smoothed;
    now.used = true;
    now.check_point = point.has(kCheckPoint);
    now.stroke = stroke_index;
    now.stop_index = point.stop_index;
    now.finger_stop_index = point.finger_stop_index;
    now.letter = key.letter;
    now.time = time;
    now.touch_time = touch_time;
    if (before.letters == 0 && !stroke.starts_together) {
        p.late_start_mult *= 0.67f;
        p.step.flags |= Step::kStartedLate;
    }

    mark_visited(p, point, same_letter);
    pass_stops(p, time + double(0.01f), stroke.finger);
    sync_missed(p);
    if (!rescore(p, before.balanced_missed_mult, p.balanced_missed_mult, cut)) return reject();

    score_repeat(p, before, point);
    if (!rescore(p, before.repeat_mult.mean(), p.repeat_mult.mean(), cut)) return reject();

    float slide_penalty = 0;
    if (!score_slides(p, before, point, key, slide_penalty)) return reject();
    p.slide_mult = std::pow(p.slide.mean(), 3.8f);
    if (!rescore(p, before.slide_mult, p.slide_mult, cut)) return reject();

    const TouchPoint& stop = point.important ? point : *point.stop;
    for (const TouchPoint::SlideTarget& t : stop.slide_targets) {
        if (!p.has_visited(t.from->stop_index)) continue;
        for (const Path* q = &p; q->parent; q = q->parent) {
            const Step& s = q->step;
            if (s.point->visited_stop() != t.from->stop_index) continue;
            if (s.letter == key.letter) break;
            const bool from_slides = s.point->has(kCheckPoint);
            const SlideDeltas d = slide_deltas(s.stroke != stroke_index, from_slides, s.point->smoothed, point.has(kCheckPoint),
                                               point.smoothed, point.slide_pos);
            score_slide(p, {d, key.key - s.key, true, t.weight}, slide_penalty);
            break;
        }
    }
    p.slide_history_mult = std::pow(p.slide_history.mean(), 3.6f);
    if (!rescore(p, before.slide_history_mult, p.slide_history_mult, cut)) return reject();

    score -= slide_penalty;
    if (score < cut) return reject();
    if (slide_penalty > 0.1f) p.step.flags |= Step::kPushBack;
    p.latest_start = std::max(p.latest_start, stroke.start_time);
    const double off_time = time < point.time ? point.time - time : point.leave_time < time ? time - point.leave_time : 0;
    const float time_penalty = float(off_time * 45.0);
    if (score - time_penalty < cut) return reject();

    p.penalty_sum += (-time_penalty - slide_penalty) - start_penalty;
    if (!(key.score >= 0)) return reject();
    p.key_score.add(std::pow(key.score / KeyHit::kMaxScore, 0.4f) * 6.0f / 6.0f, 1);
    if (!rescore(p, before.key_score.mean(), p.key_score.mean(), cut)) return reject();

    if (letter != ' ' && p.trie.can_advance()) {
        score_heuristic(p);
        if (p.score < cut) return reject();
        push(p);
    }
    // The word may also end here.
    const auto words = p.trie.words();
    if (words.empty()) return;
    Path* complete = nullptr;
    for (const Word& w : words) {
        Path& f = new_path(complete ? *complete : p);
        if (!complete) pass_stops(f, timeline_.end + 3.0, 0);
        complete = &f;
        f.word = &w;
        score_final(f);
        add_result(f);
    }
}

float Search::skip_multiplier(int skipped, float length) const {
    const float m = tuning::PredPath_multForCharSkip(float(skipped) / length);
    return skipped && timeline_.only_taps ? m * 0.35f : m;
}

void Search::sync_coverage(Path& p) {
    const float c = coverage_.of_node(dictionary_, p.trie.node_index());
    p.coverage_mult = std::pow(c, p.letters < 4 ? 2.7f : 3.7f);
    if (p.letters >= 3 && c / coverage_.best_node() < 0.84f) p.coverage_mult = 0.001f;
}

// Coming back to a point or stop that one of the last four letters used.
void Search::sync_revisits(Path& p, const Path& before, const TouchPoint& point) const {
    int looked = 0;
    for (const Path* q = &before; q->parent && looked < 4; q = q->parent, ++looked) {
        p.point_revisits += q->step.point == &point;
        p.stop_revisits += q->step.point->stop_index == point.stop_index;
    }
    static constexpr float by_point[] = {1.0f, 0.98f, 0.96f, 0.92f, 0.89f}, by_stop[] = {1.0f, 0.94f, 0.9f, 0.86f, 0.84f};
    p.revisit_mult = by_point[std::min(p.point_revisits, 4)];
    if (!timeline_.overlapped_count) p.revisit_mult *= by_stop[std::min(p.stop_revisits, 4)];
    if (timeline_.stops.size() < 3 && p.point_revisits > 0) p.revisit_mult *= 0.78f;
}

void Search::mark_visited(Path& p, const TouchPoint& point, bool same_letter) const {
    const int i = point.visited_stop();
    if (i >= Path::kMaxStops || p.finger(point.finger).next_unvisited > i) return;
    if (same_letter || !p.has_visited(i)) p.step.flags |= Step::kPseudoImportant;
    const TouchPoint& s = *timeline_.stops[size_t(i)];
    // Some neighbouring stops are likely one letter; visiting both counts against the path.
    auto pair = [&](const TouchPoint* neighbour, float mult) {
        if (!neighbour || !(std::fabs(mult + -1.0f) > 0.003f) || !point.important || !p.has_visited(neighbour->stop_index)) return;
        p.neighbour_mult.count += 2;
        p.neighbour_mult.sum = mult + mult + p.neighbour_mult.sum;
    };
    pair(s.in_stroke.next, s.next_pair_mult);
    pair(s.in_stroke.prev, s.prev_pair_mult);
    p.neighbour_mult.count += 1;
    p.neighbour_mult.sum += 1.0f;
    p.visited |= 1ull << i;
}

// Accounts for the stops the fingers have passed without a letter. finger 0: all that are left.
void Search::pass_stops(Path& p, double until, int finger) const {
    // How long the other finger's stops may still get a letter.
    const float patience = tuning::PredPath_getBackwardsVisitationLookback_0(timeline_.chars_per_minute);
    const float later = tuning::PredPath_getBackwardsVisitationLookback_1(timeline_.index_at_time(float(double(float(until)) - timeline_.start)));
    const float lookback = patience * later + (1 - later) * 0.13f;
    for (int i = std::min(p.fingers[0].next_unvisited, p.fingers[1].next_unvisited); i < int(timeline_.stops.size()); ++i) {
        const TouchPoint& s = *timeline_.stops[size_t(i)];
        if (finger && until < s.leave_time) break;
        FingerState& f = p.finger(s.finger);
        if (f.next_unvisited > i) continue;
        if (finger && s.finger != finger && !(s.settle_time <= until - double(lookback))) continue;
        if (!p.has_visited(i)) {
            float w = 1;
            const TouchPoint *next = s.in_stroke.next, *prev = s.in_stroke.prev;
            if (next && p.has_visited(next->stop_index)) w = s.has(kFirstPoint) ? s.letter_weight * s.first_stop_weight : s.letter_weight;
            if (prev && p.has_visited(prev->stop_index)) w *= s.index_weight;
            p.missed_mult *= (1 - w) + w * s.novisit_mult;
        }
        f.next_unvisited = i + 1;
    }
}

void Search::sync_missed(Path& p) const {
    const float fast = tuning::PredPath_syncBalancedNovisitMult_0(timeline_.chars_per_minute);
    const float lengthy = tuning::PredPath_syncBalancedNovisitMult_1(coverage_.predicted_length());
    const float into = tuning::PredPath_syncBalancedNovisitMult_2(float(p.letters));
    p.balanced_missed_mult = std::pow(p.missed_mult, timeline_.backtouch_exponent * (fast * ((1 - into) + lengthy * into)));
}

// The same letter twice in a row by one finger
void Search::score_repeat(Path& p, const Path& before, const TouchPoint& point) const {
    const FingerState& last = before.last(point.finger);
    const FingerState& same = before.finger(point.finger);
    const FingerState& now = p.finger(point.finger);
    float mult = 1;
    int times = 1;
    if (same.letter == now.letter) {
        const float held = (point.important ? point : *point.stop).double_letter, moved = 1 - held;
        if (same.stroke != now.stroke) {
            Vec2 d = same.pos - now.pos;
            d.x /= keyboard_.key_width;
            d.y /= keyboard_.row_height;
            p.step.flags |= Step::kSameLetterOtherStroke;
            mult = d.length() * -0.35f + 1.15f;
            times = 2;
        } else if (options_.explicit_doubles) {
            if (held > 0.01f) {
                p.step.flags |= Step::kLongHold;
                times = int(held + held + 1.0f);
                mult = 2.35f;
            }
        } else {
            const float k = timeline_.only_taps ? 0.36f : 1.0f;
            if (point.has(kLastPoint) && !point.has(kFirstPoint)) {
                p.step.flags |= Step::kSameLetterAtEnd;
                mult = held + moved * (k * 0.85f);
                times = int(held + (moved + moved));
            }
            if (last.finger == point.finger) {
                p.step.flags |= Step::kSameLetterSameStroke;
                mult = (held + moved * (k * 0.65f)) * mult;
                times = int(held + (moved + moved));
            }
            if (held > 0.01f) {
                p.step.flags |= Step::kLongHold;
                mult *= 1.9f;
                times = int(held + held + 1.0f);
            }
            if (point.stop_index == last.stop_index + 1) {
                p.step.flags |= Step::kJustAfterLast;
                mult *= 0.25f;
                times = 2;
            }
        }
    }
    p.repeat_mult.add(mult, times);
}

bool Search::score_slides(Path& p, const Path& before, const TouchPoint& point, const KeyHit& key, float& penalty) const {
    const FingerState& last = before.last(point.finger);
    const FingerState& same = before.finger(point.finger);
    const FingerState& now = p.finger(point.finger);
    auto slide_from = [&](const FingerState& from, float weight) {
        const SlideDeltas d = slide_deltas(from.stroke != now.stroke, from.check_point, from.pos, now.check_point, now.pos, point.slide_pos);
        score_slide(p, {d, key.key - from.key, false, weight}, penalty);
        return !(penalty > 1.0f);
    };
    bool followed = false;
    if (same.letter != now.letter && same.stroke == now.stroke && same.used) {
        // The point lies back towards the last key: the finger never went for this one.
        const Vec2 ahead = key.key - point.smoothed;
        const float length = ahead.length();
        if (length > 8.0f) {
            Vec2 back = same.key - point.smoothed;
            float back_length = back.length();
            if (back_length < 10.0f) {
                back = point.came_from - point.smoothed;
                back_length = 10;
            }
            const float cosine = dot(ahead, back) / (length * back_length);
            if (back_length * 0.85f < length && cosine > 0.7f) return false;
        }
        if (point.important && dot((point.smoothed - same.pos).normalized(), point.direction) < 0.01f) return false;
        followed = last.finger == same.finger;
        if (!slide_from(same, followed ? 2.0f : 1.0f)) return false;
    }
    return !last.used || followed || last.letter == key.letter || slide_from(last, 1.0f);
}

void Search::score_slide(Path& p, const Slide& slide, float& penalty) const {
    const float first = slide.moved.first.length(), second = slide.moved.second.length(), keys = slide.between_keys.length();
    if (keys < 4.0f) return;
    float weight = slide.weight;
    if (slide.history)
        weight = tuning::PredPath_maybeRecordSlideVSPenalty_0(
                     Vec2{slide.moved.first.x / keyboard_.unit, slide.moved.first.y / keyboard_.unit}.length()) * weight;

    const float least = keyboard_.unit * 1.5f;
    const float a = std::max(first, least), b = std::max(second, least), k = std::max(keys, least);
    float ratio = (std::fabs(a - k) <= std::fabs(b - k) ? a : b) / k;
    if (!(ratio < 1)) ratio = std::clamp(2 - ratio, 0.0f, 1.0f);
    float mult = std::pow(ratio, 0.1f);
    if (first < 4.0f) {
        mult *= 0.4f;
    } else {
        float cosine = dot(slide.moved.first, slide.between_keys) / (first * keys);
        const float other = dot(slide.moved.second, slide.between_keys) / (second * keys);
        if (cosine < other) cosine = other;
        if (cosine < 0) {
            if (!slide.history) {
                penalty += weight * 10.0f;
                return;
            }
            mult *= 0.2f;
        } else {
            // Short moves have no clear direction and may be off by more.
            const float units = first / keyboard_.unit;
            const float angle = deg(std::acos(std::min(cosine, 1.0f)));
            const float excess = std::max((angle - tuning::PredPath_maybeRecordSlideVSPenalty_1(units)) * 0.75f, 0.0f);
            const float effective = angle * 0.25f + excess;
            const float c = std::cos(float(double(effective) * kPi / 180.0));
            const float aligned = c < 0 ? -std::pow(-c, 2.3f) : std::pow(c, 2.3f);
            mult *= std::pow(aligned, tuning::PredPath_maybeRecordSlideVSPenalty_2(units));
        }
    }
    (slide.history ? p.slide_history : p.slide).add(mult, weight);
}

// How promising an unfinished path is
void Search::score_heuristic(Path& p) const {
    const float letters = float(p.letters);
    const float base = (coverage_.predicted_length() - letters) * 0.4f + (p.penalty_sum + 10.0f + letters * 2.2f);
    p.score = base;
    if (base > 0)
        p.score *= p.late_start_mult * p.key_score.mean() * p.repeat_mult.mean() * p.backtravel_mult * p.backtouch_mult *
                  p.mild_backtravel_mult * p.balanced_missed_mult * p.slide_mult * p.coverage_mult * p.revisit_mult *
                  p.slide_history_mult * p.skip_mult * apostrophe_multiplier(p.apostrophes);
}

void Search::score_final(Path& p) const {
    p.score = p.penalty_sum + 10.0f;
    const float missed = missed_stops_multiplier(p);
    if (p.score > 0) {
        const float reached = float(std::fabs((p.latest_leave - timeline_.start) + 0.6) / ((timeline_.end - timeline_.start) + 0.6));
        // Capitalized words are more likely tapped.
        const bool capital = timeline_.only_taps && p.word->has(Word::kAllCapitals) && !p.word->has(Word::kLowerCaseToo);
        p.score *= p.late_start_mult * reached * p.key_score.mean() * p.repeat_mult.mean() * p.backtravel_mult *
                  p.backtouch_mult * p.mild_backtravel_mult * missed * p.neighbour_mult.mean() * p.revisit_mult *
                  check_point_multiplier(p) * accent_multiplier(p) * p.slide_mult * p.slide_history_mult * repeat_at_end_multiplier(p) *
                  (capital ? 1.4f : 1.0f) * apostrophe_multiplier(p.apostrophes);
        if (p.skipped_letters) {
            p.skip_mult = skip_multiplier(p.skipped_letters, float(p.letters));
            p.score = p.skip_mult * p.score;
        }
    }
    p.score = word_multiplier(p) * p.score;
}

// The fingers' stops that the word does not explain
float Search::missed_stops_multiplier(const Path& p) const {
    const auto& stops = timeline_.stops;
    const int n = int(stops.size());
    static thread_local std::vector<float> covered;
    covered.assign(stops.size(), 0.0f);
    auto cover = [&](const TouchPoint& s, float by) {
        if (s.stop_index < n) covered[size_t(s.stop_index)] = std::max(covered[size_t(s.stop_index)], by);
    };
    for (const Path* q = &p; q->parent; q = q->parent) {
        const TouchPoint& point = *q->step.point;
        const float c = point.space_coverage;
        const TouchPoint& s = *stops[size_t(point.visited_stop())];
        cover(s, c);
        if (const TouchPoint* next = s.in_stroke.next; next && std::fabs(s.letter_weight + -1.0f) > 0.01f) cover(*next, c * (1 - s.letter_weight));
        if (const TouchPoint* prev = s.in_stroke.prev) {
            if (std::fabs(s.index_weight + -1.0f) > 0.01f) cover(*prev, c * (1 - s.index_weight));
            if (prev->has(kFirstPoint)) cover(*prev, c * (1 - prev->first_stop_weight));
        }
    }
    float sum = 0;
    int count = 0;
    for (const TouchPoint* s : stops) {
        if (s->has(kDoubleSkippable) || !(std::fabs(s->novisit_mult + -1.0f) > 0.001f)) continue;
        const float c = covered[size_t(s->stop_index)];
        sum += c + s->novisit_mult * (1 - c);
        ++count;
    }
    return std::pow(count ? sum / float(count) : 1.0f, 4.2f);
}

// Letters typed in passing, at full speed
float Search::check_point_multiplier(const Path& p) const {
    const auto steps = p.steps();
    if (steps.empty()) return 1;
    float sum = 0;
    for (const Path* q : steps) {
        const TouchPoint& s = *q->step.point;
        sum += s.has(kCheckPoint) && !s.overlapped ? tuning::PredPath_determinePPSCKScoreMult(s.speed) : 1.0f;
    }
    return std::pow(sum / float(steps.size()), 0.4f);
}

// Long-pressed accents have to be in the word.
float Search::accent_multiplier(const Path& p) const {
    if (!p.used_altness) return 1;
    std::vector<int> letters;
    bool accented = false;
    for (size_t i = 0; i < p.word->text.size();) {
        int c = static_cast<unsigned char>(p.word->text[i++]);
        const int more = c >= 0xf0 ? 3 : c >= 0xe0 ? 2 : c >= 0xc0 ? 1 : 0;
        if (more) c &= 0x3f >> more;
        for (int k = 0; k < more && i < p.word->text.size(); ++k) c = c << 6 | (static_cast<unsigned char>(p.word->text[i++]) & 0x3f);
        accented |= c >= 0x80;
        letters.push_back(c);
    }
    if (!accented) return 0.4f;
    const auto steps = p.steps();
    float found = 0;
    int missing = 0;
    for (size_t i = 0; i < steps.size(); ++i) {
        const int accent = steps[i]->step.altness;
        if (!accent) continue;
        const bool here = i < letters.size() && letters[i] == accent, next = i + 1 < letters.size() && letters[i + 1] == accent;
        if (here) found += 1.0f;
        else if (next && steps.size() != letters.size()) found += 0.5f;
        else ++missing;
    }
    return (found * 0.5f + 1.0f) * tuning::PredPath_determineUnicodeCompatibilityScore(float(missing));
}

// A doubled last letter without resting on it; vowels are doubled less often there.
float Search::repeat_at_end_multiplier(const Path& p) const {
    if (options_.explicit_doubles || !p.repeats_letter) return 1;
    const FingerState& last = p.last(1);
    const char c = char(last.letter);
    const float m = c == 'a' || c == 'e' || c == 'i' || c == 'o' || c == 'u' ? 0.56f : 0.86f;
    const float held = (last.point->important ? *last.point : *last.point->stop).double_letter;
    return held + m * (1 - held);
}

float Search::word_multiplier(const Path& p) const {
    const float common = p.word->has(Word::kDisabled) ? 0 : float(p.word->score) / 255.0f;
    if (common < 0.04f) return 0.01f;
    const float score = !p.apostrophes ? common : common * 0.75f * (p.plain_spelling_exists ? 0.5f : 1.0f);
    float mult = (1 - timeline_.word_score_weight) + score * timeline_.word_score_weight;
    if (const auto e = options_.expected_words.find(p.word->text); e != options_.expected_words.end())
        mult = e->second * 1.1f + (1 - e->second) * mult;
    return std::pow(mult, options_.word_score_exponent);
}

}  // namespace nin
