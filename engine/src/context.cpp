#include "nin/context.h"

#include <algorithm>
#include <cmath>
#include <istream>
#include <ostream>
#include <unordered_set>

#include "legacy_sort.h"
#include "nin/tuning.h"

namespace nin {
namespace {

constexpr int kBuiltinWorth = 40;  // observations that a builtin pair counts for

std::string key(std::string_view before, std::string_view word) {
    std::string k(before);
    k += ' ';
    k += word;
    return k;
}

// The history of two words before: "first|second word"
std::string key(std::string_view before_that, std::string_view before, std::string_view word) {
    std::string k(before_that);
    k += '|';
    return k += key(before, word);
}

}  // namespace

CorrectionMemory::Counts CorrectionMemory::counts(const std::string& pair) const {
    Counts c;
    if (const auto it = learned_.find(pair); it != learned_.end()) c = it->second;
    if (const auto it = builtin_.find(pair); it != builtin_.end()) {
        const float weight = tuning::LangEnv_getBuiltinChainValue(float(c.corrected + c.meant));
        const int meant = int(std::clamp(it->second * 0.5f, 0.0f, 1.0f) * float(kBuiltinWorth));
        c.meant += int(weight * float(meant));
        c.corrected += int(weight * float(kBuiltinWorth - meant));
    }
    return c;
}

float CorrectionMemory::factor(std::string_view before_that, std::string_view before, std::string_view word) const {
    float sum = 0;
    int found = 0;
    const auto consider = [&](Counts c) {
        const int total = c.meant + c.corrected;
        if (total <= 0) return;
        const float share = float(c.meant) / float(total) + -0.5f, sure = float(total) / 3.0f;
        const float weight = sure > 1 ? 0.25f : sure * 0.25f;  // three observations are enough
        sum = sum + (weight * (share + share) + 1.0f);
        ++found;
    };
    consider(counts(key(before, word)));
    if (!before_that.empty()) consider(counts(key(before_that, before, word)));
    return found ? sum / float(found) : 1.0f;
}

void CorrectionMemory::reinforce(std::string_view before, std::string_view word, int amount) { add(key(before, word), amount); }

void CorrectionMemory::reinforce(std::string_view before_that, std::string_view before, std::string_view word, int amount) {
    add(key(before_that, before, word), amount);
}

void CorrectionMemory::add(const std::string& pair, int amount) {
    Counts& c = learned_[pair];
    (amount > 0 ? c.meant : c.corrected) += std::abs(amount);
    if (c.meant + c.corrected > 16) {
        // Old habits fade.
        c.meant = int(float(c.meant) * 0.666f);
        c.corrected = int(float(c.corrected) * 0.666f);
    }
}

void CorrectionMemory::set_builtin(std::string_view before, std::string_view word, float rating) {
    builtin_[key(before, word)] = rating;
}

void CorrectionMemory::save(std::ostream& out) const {
    for (const auto& [pair, c] : learned_) out << pair << '\t' << c.meant << '\t' << c.corrected << '\n';
    out << '\n';
}

void CorrectionMemory::load(std::istream& in) {
    learned_.clear();
    for (std::string line; std::getline(in, line) && !line.empty();) {
        const size_t tab = line.find('\t'), second = line.find('\t', tab + 1);
        if (tab == std::string::npos || second == std::string::npos) continue;
        learned_[line.substr(0, tab)] = {std::atoi(line.c_str() + tab + 1), std::atoi(line.c_str() + second + 1)};
    }
}

std::vector<std::string> PhraseHistory::tokens(std::string_view text) {
    std::vector<std::string> out;
    bool open = false;
    for (const char c : text) {
        const bool inside = static_cast<unsigned char>(c) >= 0x80 || std::isalnum(static_cast<unsigned char>(c)) || c == '\'' || c == '-';
        if (inside) {
            if (!open) out.emplace_back();
            out.back() += c;
        } else if (c == '.' || c == '?' || c == '!') {
            // Several in a row are one end.
            if (!out.empty() && !ends_sentence(out.back())) out.emplace_back(1, c);
        }
        open = inside;
    }
    return out;
}

uint32_t PhraseHistory::id(std::string_view word) const {
    const auto it = ids_.find(std::string(word));
    return it == ids_.end() ? 0 : it->second;
}

void PhraseHistory::add(std::string_view token) {
    if (token.empty()) return;
    const auto [it, added] = ids_.try_emplace(std::string(token), uint32_t(words_.size()));
    if (added) {
        words_.emplace_back(token);
        positions_.emplace_back();
    }
    auto& positions = positions_[it->second];
    positions.push_back(size());
    if (positions.size() > kPositions) positions.pop_front();
    tokens_.push_back(it->second);
    if (tokens_.size() > kCapacity) {
        tokens_.pop_front();
        ++first_;
    }
}

void PhraseHistory::save(std::ostream& out) const {
    for (const uint32_t t : tokens_) out << words_[t] << '\n';
    out << '\n';
}

void PhraseHistory::load(std::istream& in) {
    *this = {};
    for (std::string line; std::getline(in, line) && !line.empty();) add(line);
}

Expectations::Expectations(const PhraseHistory& history, std::span<const std::string> before, bool whole) {
    if (before.size() > kContext) {
        before = before.last(kContext);
        whole = false;
    }
    const size_t first = history.first_, end = history.size();
    const auto token = [&](size_t position) -> const std::string& { return history.words_[history.tokens_[position - first]]; };

    // How many words the sentence has so far, if that is known.
    const auto last_end = std::find_if(before.rbegin(), before.rend(), [](const std::string& t) { return PhraseHistory::ends_sentence(t); });
    const size_t since_end = size_t(last_end - before.rbegin());
    const bool known_start = whole || last_end != before.rend();

    // Every word before the cursor tells its latest positions. Rare ones find phrases that are longer ago.
    std::vector<size_t> places;
    for (size_t back = 0; back < before.size(); ++back) {
        const uint32_t id = history.id(before[before.size() - 1 - back]);
        if (!id) break;
        const auto& positions = history.positions_[id];
        for (auto p = positions.rbegin(); p != positions.rend(); ++p) places.push_back(*p + back);
    }
    std::unordered_set<size_t> seen;
    for (const size_t at : places) {
        if (at < first || at + 1 >= end || !seen.insert(at).second) continue;
        size_t same = 0, start = 0;
        bool found_start = false;
        while (same < before.size() && at - first >= same && token(at - same) == before[before.size() - 1 - same]) {
            if (!found_start && PhraseHistory::ends_sentence(token(at - same))) {
                start = same;
                found_start = true;
            }
            ++same;
        }
        if (!same) continue;
        // Without an end among the words that are the same, it may follow later.
        for (size_t i = same; !found_start && at - first >= i; ++i) {
            if (PhraseHistory::ends_sentence(token(at - i))) {
                start = i;
                found_start = true;
            }
            if (i + 1 >= before.size()) break;
        }

        Phrase phrase;
        size_t characters = 0;
        for (size_t i = at + 1; i < end && i < at + 7; ++i) {
            const std::string& next = token(i);
            if (PhraseHistory::ends_sentence(next)) {
                if (next != ".") phrase.words.push_back(next);
                break;
            }
            if (i == at + 1 && same > 1) {
                static constexpr float kConfidence[] = {0.5f, 1, 2, 3, 5, 8};
                confidence_[next] += kConfidence[std::min<size_t>(same, 7) - 2];
            }
            characters += size_t(std::count_if(next.begin(), next.end(), [](char c) { return (c & 0xc0) != 0x80; }));
            if (characters > 30) break;
            phrase.words.push_back(next);
        }
        if (phrase.words.empty() || PhraseHistory::ends_sentence(phrase.words[0])) continue;
        phrase.score = float(same) + float(int(at) - int(end)) / 200000.0f;
        if (found_start && known_start && start == since_end) phrase.score += 0.5f;
        all_.push_back(std::move(phrase));
    }
    legacy_sort(all_.begin(), all_.end(), [](const Phrase& a, const Phrase& b) { return a.score > b.score; });
}

float Expectations::factor(std::string_view word, std::string_view second) const {
    float sum = 0;
    for (const Phrase& p : all_) {
        if (p.words[0] != word) continue;
        const float square = p.score * p.score;
        sum = sum + square;
        if (!second.empty() && p.words.size() > 1 && p.words[1] == second) sum = sum + (square + square);
    }
    return tuning::SuggestionsColl_calculateChainPredScore(sum);
}

std::map<std::string, float> Expectations::words() const {
    std::map<std::string, float> out;
    for (const auto& [word, confidence] : confidence_) out[word] = tuning::PathSearch_resetEx(confidence);
    return out;
}

std::vector<Expectations::Phrase> Expectations::phrases() const {
    std::vector<const Phrase*> longest;
    for (const Phrase& p : all_) longest.push_back(&p);
    std::stable_sort(longest.begin(), longest.end(), [](const Phrase* a, const Phrase* b) {
        return a->words.size() != b->words.size() ? a->words.size() > b->words.size() : a->score > b->score;
    });
    std::vector<Phrase> out;
    for (const Phrase* p : longest) {
        const auto extended = std::find_if(out.begin(), out.end(), [&](const Phrase& o) {
            return std::equal(p->words.begin(), p->words.end(), o.words.begin(), o.words.begin() + std::ptrdiff_t(p->words.size()));
        });
        if (extended == out.end()) out.push_back(*p);
        else extended->score = std::max(extended->score, p->score);
    }
    std::stable_sort(out.begin(), out.end(), [](const Phrase& a, const Phrase& b) { return a.score > b.score; });
    return out;
}

}  // namespace nin
