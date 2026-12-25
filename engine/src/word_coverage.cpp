#include "nin/word_coverage.h"

#include <algorithm>
#include <cmath>

#include "nin/penalty.h"
#include "nin/tuning.h"

namespace nin {
namespace {

// Soft indexes at which letter n may be: wider for later letters, and at least what the fingers do in 0.25 s.
IndexRange letter_range(const Timeline& t, int letter) {
    const float n = float(letter);
    const float spread = std::min(std::pow(n / 1.5f, 0.9f), float(double(std::pow(n * 0.3f, 0.65f)) + 1.3));
    const float most = std::pow(n * 0.4f, 0.65f);
    const float time = t.time_at_index(n);
    float from = t.index_at_time.extrapolate(time + -0.25f), to = t.index_at_time.extrapolate(time + 0.25f);
    from = std::min(std::min(std::max(from, n - (most + 1.5f)), n - spread), n + -0.1f);
    to = std::max(std::max(std::min(to, n + most + 1.5f), n + spread), n + 0.1f);
    return {from, n, to};
}

// Uncovered letters count for more.
struct CoverageMean {
    float sum = 0, weight = 0;
    void add(float coverage, float penalty = 5.0f, float full = 1.0f) {
        const float w = std::pow(full - coverage, 0.6f) * penalty + 1.0f;
        sum += coverage * w;
        weight += w;
    }
};

constexpr float kLettersPerArc = 1.5873016f;

}  // namespace

LetterWindow::LetterWindow(const Timeline& timeline, int letter) : LetterWindow(letter_range(timeline, letter)) {}

LetterWindow::LetterWindow(IndexRange range) : range_(range) {
    weight_.set(range.from + -0.5f, 0);
    weight_.set(range.from, 0.5f);
    weight_.set(range.at, 1);
    weight_.set(range.to, 0.5f);
    weight_.set(range.to + 0.5f, 0);
}

WordCoverage::WordCoverage(const Timeline& timeline) : timeline_(&timeline), slots_(kSlots) {
    float last[2] = {-1, -1};
    for (const TouchPoint* p : timeline.stops) {
        float& l = last[p->finger != 1];
        l = std::max(l, p->finger_soft_index);
    }
    predicted_length_ = last[0] + last[1] + 2.0f;

    const float length = timeline.last_soft_index;
    for (const TouchPoint* p : timeline.all) {
        for (int i = 0; i < kSlots; ++i) {
            const float narrow = tuning::PathSearch_gatherRoughEstimatedPlanarCoverages_0(float(i) * length / 20.0f);
            const float w = tuning::PathSearch_gatherRoughEstimatedPlanarCoverages_1(
                std::fabs(p->soft_index - float(i) / float(kSlots - 1) * length) * narrow);
            if (w > 0.01f) record_keys(slots_[size_t(i)], *p, w);
        }
        record_keys(anywhere_, *p, 1);
    }

    static constexpr struct {
        const Curve& curve;
        float limit;
    } kEnds[] = {{tuning::PathSearch_gatherEnderPlanarCoverage_2, 1.5f},
                 {tuning::PathSearch_gatherEnderPlanarCoverage_1, 2.3f},
                 {tuning::PathSearch_gatherEnderPlanarCoverage_0, 4.3f}};
    if (timeline.all.empty()) return;
    const TouchPoint& end = *timeline.all.back();
    for (int i = 0; i < 3; ++i)
        for (const TouchPoint* p = &end; p; p = p->in_all.prev) {
            float d = std::fabs(p->soft_distance(end));
            const float g = std::fabs(p->soft_index - end.soft_index);
            if (i != 0 && d > 1.5f) {
                const float far = std::clamp((d + -2.5f) * 0.5f, 0.0f, 1.0f);
                d = g * far + d * (1 - far);
            }
            if (kEnds[i].limit < g && kEnds[i].limit < d) break;
            const float w = kEnds[i].curve(d);
            if (w > 0.01f) record_keys(ends_[i], *p, w);
        }
}

float WordCoverage::of_area(int area) const {
    return area == kWildcardArea ? 1.0f : std::max(anywhere_.coverage(area), 0.0f);
}

const PlanarCoverage& WordCoverage::at_letter(int n) {
    while (int(letters_.size()) <= n) {
        PlanarCoverage& c = letters_.emplace_back();
        if (timeline_->all.empty()) continue;
        const LetterWindow window(*timeline_, int(letters_.size()) - 1);
        for (const TouchPoint* p : timeline_->all) {
            const float d = std::fabs(p->soft_index - timeline_->all.front()->soft_index);
            if (const float w = window.weight(d); w > 0.01f) record_keys(c, *p, w);
            if (window.is_past(d)) break;
        }
    }
    return letters_[size_t(n)];
}

const PlanarCoverage& WordCoverage::at_letter_of_slow_slide(int n) {
    while (int(slide_letters_.size()) <= n) {
        PlanarCoverage& c = slide_letters_.emplace_back();
        if (!timeline_->single_stroke()) continue;
        const IndexRange range = slow_slide_coverage_range(int(slide_letters_.size()) - 1);
        const LetterWindow window({range.from * kLettersPerArc, range.at * kLettersPerArc, range.to * kLettersPerArc});
        for (const TouchPoint* p : timeline_->all) {
            if (const float w = window.weight(p->arc_index); w > 0.01f) record_keys(c, *p, w);
            if (window.is_past(p->arc_index)) break;
        }
    }
    return slide_letters_[size_t(n)];
}

float WordCoverage::of_letter(int n, int longest, int shortest, int area) const {
    if (area == kWildcardArea) return 1;
    const float early = longest > 1 ? float(n - 1) / float(longest - 1) : 0;
    const float late = shortest > 1 ? float(n - 1) / float(shortest - 1) : 1;
    const int last = kSlots - 1;
    const int to = std::clamp(int(early * float(last)), 0, last);
    int i = std::clamp(int(late * float(last)), 0, last);
    const double from = i, span = double(to) - from;
    float best = 0;
    for (int slot;; i = slot + 2) {
        slot = std::min(i, last);
        double length = shortest;
        if (span > 0) length += (double(longest) - length) * ((double(slot) - from) / span);
        // Words shorter than the fingers' way are suspicious, much longer ones too.
        float excess = predicted_length_ - float(length);
        if (excess < -5) excess = -5 - excess;
        const float w = excess > 0 ? std::sqrt(excess) * -0.3f + 1.0f : 1.0f;
        best = std::max(best, w * slots_[size_t(slot)].coverage(area));
        if (slot >= to) return best;
    }
}

float WordCoverage::of_stops(std::string_view spelling) const {
    if (spelling.empty()) return 1;
    const auto& stops = timeline_->stops;
    const int n = int(spelling.size()), buffer = trie_check_look_buffer(n);
    struct Slot {
        float own, best;
    };
    static thread_local std::vector<Slot> slots;
    slots.clear();
    for (const TouchPoint* p : stops) {
        const float last = stops.back()->soft_index;
        const float at = timeline_->end >= double(0.01f) && last != 0 ? p->soft_index / last : 0;
        const TrieCheckRange range = trie_check_range(n, at, buffer);
        float best = 0;
        for (int i = range.from; i < range.to; ++i) best = std::max(best, p->letter_coverage(spelling[size_t(i)]));
        slots.push_back({best, best});
    }
    CoverageMean mean;
    for (size_t i = 0; i < stops.size(); ++i) {
        const TouchPoint& p = *stops[i];
        // A stop that need not be a letter may lean on its neighbour, and the other way round.
        if (p.letter_weight < 0.99f && p.in_stroke.next) {
            Slot& next = slots[size_t(p.in_stroke.next->stop_index)];
            slots[i].best = std::max(slots[i].best, (1 - p.letter_weight) * next.own);
            next.best = std::max(next.best, (1 - p.letter_weight) * slots[i].own);
        }
        mean.add(slots[i].best, 9.0f, 1.02f);
    }
    return std::pow(mean.sum / mean.weight, 0.9f);
}

float WordCoverage::of_ending(int length, int area) const {
    const float w = tuning::PathSearch_checkTrieNodeEnderLengthMult(predicted_length_ - float(length));
    if (area < 0 || area == kWildcardArea) return w;
    return std::min(w, std::sqrt(std::max(at_end(1).coverage(area), 0.0f)));
}

float WordCoverage::of_node(const Dictionary& dictionary, uint32_t index) {
    const auto [slot, added] = nodes_.try_emplace(index);
    if (!added) return slot->second.score;
    const Dictionary::Node& node = dictionary.node(index);
    NodeCoverage c;
    if (index != Dictionary::kRoot)
        if (const auto parent = nodes_.find(node.parent); parent != nodes_.end()) {
            c.sum = parent->second.sum;
            c.weight = parent->second.weight;
        }
    CoverageMean mean{c.sum, c.weight};
    for (int i = 0; i < node.length; ++i) {
        const int area = key_area(node.letters[i]), n = int(node.depth) + i;
        if (area == kWildcardArea) continue;
        float covered = at_letter(n).coverage(area);
        if (timeline_->single_stroke()) covered = std::max(covered, at_letter_of_slow_slide(n).coverage(area));
        mean.add(covered);
    }
    c.sum = mean.sum;
    c.weight = mean.weight;
    if ((c.sum + 2) / (c.weight + 2) < 0.62f) {
        c.score = 0;
    } else if (node.depth) {
        const std::string spelling = dictionary.spelling(index);
        const int length = int(spelling.size());
        c.score = 0;
        if (node.ends_word() && of_ending(length) > 0.56f) {
            const int shortest = node.shortest + int(node.depth);
            CoverageMean word;
            for (int i = 0; i < length; ++i)
                if (const int area = key_area(spelling[size_t(i)]); area != kWildcardArea) word.add(of_letter(i + 1, shortest, shortest, area));
            const float covered = word.sum / word.weight;
            const float common = std::pow(float(node.score) / 255.0f, 0.27027026f);
            c.score = std::min(common * std::pow(covered < 1 ? covered : 1.0f, 0.5f), of_stops(spelling));
        }
        const float ending = of_ending(length, node.length ? key_area(node.letters[node.length - 1]) : -1);
        nodes_[index] = c;
        float best = 0;
        for (const uint32_t child : dictionary.children(node)) best = std::max(best, of_node(dictionary, child));
        if (ending < c.score) c.score = ending;
        c.score = std::max(c.score, best);
        best_node_ = std::max(best_node_, c.score);
    }
    nodes_[index] = c;
    return c.score;
}

}  // namespace nin
