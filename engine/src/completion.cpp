#include "nin/completion.h"

#include <algorithm>
#include <cmath>
#include <istream>
#include <ostream>
#include <set>

#include "legacy_sort.h"
#include "nin/coverage.h"
#include "nin/tuning.h"
#include "nin/word_coverage.h"

namespace nin {
namespace {

// Directions in which the fingers came to a stop, from this and the other finger (gatherDirectionalCoverageForTouchPoint).
DirectionalCoverage directions_to(const Timeline& t, const TouchPoint& p, const KeyboardGeometry& keyboard) {
    DirectionalCoverage c;
    for (const TouchPoint* from : t.stops) {
        if (from == &p) continue;
        float weight;
        if (from->finger == p.finger) {
            const float letters = p.finger_soft_index - from->finger_soft_index;
            if (!(letters < 2.5f && -0.1f < letters)) continue;
            weight = tuning::PathSearch_gatherDirectionalCoverageForTouchPoint_1(letters);
        } else {
            const float letters = p.soft_index - from->soft_index;
            if (!(letters < 2.5f && -1.0f < letters)) continue;
            weight = tuning::PathSearch_gatherDirectionalCoverageForTouchPoint_2(letters) *
                     tuning::PathSearch_gatherDirectionalCoverageForTouchPoint_3(float(p.time - from->time));
        }
        if (!(0.01f < weight)) continue;
        const float width = tuning::PathSearch_gatherDirectionalCoverageForTouchPoint_0(keyboard.unit_distance(p.smoothed, from->smoothed));
        c.record(p.smoothed - from->smoothed, width, weight);
    }
    return c;
}

class BeginningFinder {
public:
    BeginningFinder(const Timeline& timeline, const Dictionary& dictionary, const KeyboardGeometry& keyboard)
        : timeline_(timeline), dictionary_(dictionary), keyboard_(keyboard), keys_(timeline) {
        for (const TouchPoint* p : timeline.stops) stops_.push_back(directions_to(timeline, *p, keyboard));
    }

    std::vector<Beginning> find() {
        visit(Dictionary::kRoot, 0, 0);
        legacy_sort(found_.begin(), found_.end(), [](const Beginning& a, const Beginning& b) { return a.quality > b.quality; });
        return std::move(found_);
    }

private:
    // Directions in which the n-th letter may be reached.
    const DirectionalCoverage& directions(int n) {
        while (int(directions_.size()) <= n) {
            DirectionalCoverage& c = directions_.emplace_back();
            if (timeline_.all.empty()) continue;
            const LetterWindow window(timeline_, int(directions_.size()) - 1);
            for (size_t i = 0; i < timeline_.stops.size(); ++i) {
                const float d = std::fabs(timeline_.stops[i]->soft_index - timeline_.all.front()->soft_index);
                if (const float w = window.weight(d); w > 0.01f) c.record(stops_[i], w);
                if (window.is_past(d)) break;
            }
        }
        return directions_[size_t(n)];
    }

    float direction_coverage(char from, char to, int n) {
        float best = -1;
        for (const Key& a : keyboard_.keys) {
            if (a.letter != from) continue;
            for (const Key& b : keyboard_.keys)
                if (b.letter == to) best = std::max(best, std::max(directions(n).coverage(b.center - a.center), 0.0f));
        }
        return best < 0 ? 1.0f : best;
    }

    void visit(uint32_t index, float sum, float weight) {
        const Dictionary::Node& node = dictionary_.node(index);
        for (int i = 0; i < node.length; ++i) {
            const int n = int(node.depth) + i;
            const float left = (timeline_.last_soft_index + 1.0f) - float(n);  // letters the fingers still have
            const float share = std::min(left, 1.0f);
            if (share < 0.01f) return;
            const char letter = node.letters[i];
            if (letter == kWildcard) return;  // nobody swipes an apostrophe, but it may be in the rest of the word
            float covered = keys_.at_letter(n).coverage(key_area(letter));
            const Dictionary::Node& parent = dictionary_.node(node.parent);
            const char before = i ? node.letters[i - 1] : index != Dictionary::kRoot && parent.length ? parent.letters[parent.length - 1] : 0;
            if (before) {
                const float direction = direction_coverage(before, letter, n);
                if (direction < 0.2f) return;
                covered = covered * direction;
            }
            if (left > 0.99f && covered < (n == 0 ? 0.67f : n == 1 ? 0.5f : 0.4f)) return;
            weight += share;
            sum += covered;
            if (sum / weight < 0.66f) return;
            if (left < 1.5f)
                if (const auto letters = float(int(weight)); letters > 0.01f)
                    found_.push_back({index, i + 1, dictionary_.spelling(index).substr(0, size_t(n) + 1), sum / letters});
            if (left < 1.02f) return;
        }
        for (const uint32_t child : dictionary_.children(node)) visit(child, sum, weight);
    }

    const Timeline& timeline_;
    const Dictionary& dictionary_;
    const KeyboardGeometry& keyboard_;
    WordCoverage keys_;
    std::vector<DirectionalCoverage> stops_, directions_;
    std::vector<Beginning> found_;
};

}  // namespace

std::vector<Beginning> beginnings(const Timeline& timeline, const Dictionary& dictionary, const KeyboardGeometry& keyboard) {
    return BeginningFinder(timeline, dictionary, keyboard).find();
}

void RecentWords::used(const std::string& word, double now) {
    const std::string spelling = Dictionary::spell(word);
    if (spelling.size() <= 3) return;  // nothing to complete
    for (size_t n = 1; n <= 3; ++n) {
        auto& uses = stems_[spelling.substr(0, n)].uses;
        std::erase_if(uses, [&](const Use& u) { return u.word == word; });
        uses.push_back({word, spelling, now});
        if (uses.size() > kPerStem) uses.pop_front();
    }
}

void RecentWords::deleted(const std::string& word, double now) {
    const std::string spelling = Dictionary::spell(word);
    if (spelling.size() <= 3) return;
    for (size_t n = 1; n <= 3; ++n)
        if (const auto stem = stems_.find(spelling.substr(0, n)); stem != stems_.end())
            std::erase_if(stem->second.uses, [&](const Use& u) {
                if (u.word != word || !(now - u.time < 5)) return false;
                stem->second.deleted = u;
                return true;
            });
}

std::vector<Completion> RecentWords::find(std::string_view beginning, float quality, double now) const {
    std::vector<Completion> out;
    const auto stem = stems_.find(beginning.substr(0, 3));
    if (stem == stems_.end()) return out;
    const auto consider = [&](const Use& u) {
        if (!u.word.empty() && std::string_view(u.spelling).starts_with(beginning))
            out.push_back({u.word, tuning::ACCollectage_collect(float(std::fabs(now - u.time))) * quality, true});
    };
    for (const Use& u : stem->second.uses) consider(u);
    consider(stem->second.deleted);
    return out;
}

void RecentWords::save(std::ostream& out) const {
    out.precision(17);
    // Longer stems remember words that are longer ago.
    std::set<std::pair<double, std::string>> all;
    for (const auto& [beginning, stem] : stems_)
        for (const Use& u : stem.uses) all.insert({u.time, u.word});
    for (const auto& [time, word] : all) out << word << '\t' << time << '\n';
    out << '\n';
}

void RecentWords::load(std::istream& in) {
    stems_.clear();
    for (std::string line; std::getline(in, line) && !line.empty();)
        if (const size_t tab = line.find('\t'); tab != std::string::npos) used(line.substr(0, tab), std::atof(line.c_str() + tab + 1));
}

std::vector<Completion> complete(const Timeline& timeline, const Dictionary& dictionary, const KeyboardGeometry& keyboard,
                                 const RecentWords& recent, std::span<const Candidate> words, size_t most, double now) {
    std::vector<Completion> out;
    const auto collect = [&](std::string_view beginning, float quality, uint32_t node, size_t node_letters) {
        for (Completion& c : recent.find(beginning, quality, now)) out.push_back(std::move(c));
        // Other words count for less, by how common they are.
        const auto below = [&](auto& self, uint32_t index, bool whole) -> void {
            const Dictionary::Node& n = dictionary.node(index);
            if (whole)
                for (const Word& w : dictionary.words(n))
                    if (!w.has(Word::kDisabled)) out.push_back({w.text, 0.4f * quality * (float(w.score) / 255.0f) * quality, false});
            for (const uint32_t c : dictionary.children(n)) self(self, c, true);
        };
        below(below, node, node_letters < dictionary.node(node).length);
    };
    if (timeline.last_soft_index < kLongBeginning) {
        constexpr size_t kMostBeginnings = 21;
        const auto found = beginnings(timeline, dictionary, keyboard);
        for (size_t i = 0; i < found.size() && i < kMostBeginnings; ++i)
            collect(found[i].text, found[i].quality, found[i].node, size_t(found[i].letters));
    } else {
        for (const Candidate& c : words) {
            if (c.second_word || !(words[0].score * 0.76f < c.score)) continue;
            const std::string spelling = Dictionary::spell(c.text);
            TriePath path(dictionary);
            if (std::all_of(spelling.begin(), spelling.end(), [&](char l) { return path.advance(l); }))
                collect(spelling, 1, path.node_index(), size_t(path.length()) - path.node().depth);
        }
    }
    std::stable_sort(out.begin(), out.end(), [](const Completion& a, const Completion& b) { return a.score > b.score; });
    std::vector<Completion> best;
    for (Completion& c : out) {
        if (best.size() == most) break;
        const bool known = (!words.empty() && words[0].text == c.text) ||
                           std::any_of(best.begin(), best.end(), [&](const Completion& b) { return b.text == c.text; });
        if (!known) best.push_back(std::move(c));
    }
    return best;
}

}  // namespace nin
