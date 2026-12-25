#include "nin/learning.h"

#include <algorithm>
#include <istream>
#include <ostream>
#include <sstream>

#include "nin/text.h"

namespace nin {
namespace {

constexpr double kDay = 86400;
constexpr double kEraseAfter = 20;    // a word nobody uses any more
constexpr double kBalanceAfter = 7;   // time to think again after a correction
constexpr float kBalance = 0.025f, kPick = 0.12f;
constexpr uint8_t kNewScore = 127;    // half as common as the most common words

float share(uint8_t score) { return float(score) / 255.0f; }

}  // namespace

int WordLearner::Pending::points() const {
    int sum = 0;
    for (const bool sure : uses) sum += sure ? 3 : 1;
    return sum;
}

double WordLearner::Pending::expiry() const {
    const int p = points();
    const int days = p < 1 ? 0 : p < 4 ? 7 : p == 4 ? 14 : p == 5 ? 21 : p == 6 ? 30 : 40;
    return last_use + days * kDay;
}

// (WordLearningModule::wordIsValidForLearning)
bool WordLearner::can_learn(std::string_view word) {
    if (word.empty()) return false;
    bool joined = false;
    for (const char c : word) {
        if (static_cast<unsigned char>(c) >= 0x80 || std::isalpha(static_cast<unsigned char>(c))) continue;
        if (joined || (c != '\'' && c != '-')) return false;
        joined = true;
    }
    return true;
}

uint8_t WordLearner::shifted(uint8_t score, float by) {
    if (by < 0.001f && share(score) < 0.02f) return score;
    return uint8_t(std::clamp(share(score) + by, 0.25f, 1.0f) * 255.0f);
}

std::string WordLearner::key(std::string_view text) const {
    const Word* w = dictionary_.find(text);
    return w ? w->text : as_word(text).text;
}

int WordLearner::points(std::string_view word) const {
    const auto it = pending_.find(key(word));
    return it == pending_.end() ? 0 : it->second.points();
}

void WordLearner::used(std::string_view word, bool sure, double now) {
    const std::string text = key(word);
    if (!can_learn(text) || (dictionary_.find(text) && !pending(text))) return;
    if (!pending(text)) {
        Word added = as_word(word);
        added.score = kNewScore;
        dictionary_.add(std::move(added));
    }
    Pending& p = pending_[text];
    p.uses.push_back(sure);
    p.last_use = now;
    if (p.points() >= kPointsToLearn) {
        pending_.erase(text);
        changed_[text] = kNewScore;
    }
    // Makes room. The word with the least time left goes.
    while (pending_.size() > kMostPending)
        erase(std::min_element(pending_.begin(), pending_.end(), [](const auto& a, const auto& b) { return a.second.expiry() < b.second.expiry(); })->first);
}

void WordLearner::deleted(std::string_view word, double now) {
    const std::string text = key(word);
    picked_.erase(text);
    const auto it = pending_.find(text);
    if (it == pending_.end()) return;
    Pending& p = it->second;
    if (!p.uses.empty()) p.uses.pop_back();
    if (p.uses.empty()) p.erase_at = now + kEraseAfter;
}

// Going back and forth between two words comes to nothing (LangEnv::addDelayedWordBalancer).
void WordLearner::weigh(const std::string& word, int direction, double now) {
    Balance& b = balances_[word];
    b.direction += direction;
    b.since = now;
    if (!b.direction) balances_.erase(word);
}

void WordLearner::corrected(std::string_view from, std::string_view to, double now) {
    const std::string a = key(from), b = key(to);
    if (a == b) return;
    weigh(a, -1, now);
    weigh(b, 1, now);
}

void WordLearner::picked(std::string_view word, double now) {
    const std::string text = key(word);
    const Word* w = dictionary_.find(text);
    if (w && share(w->score) < 0.5f && !pending(text)) picked_.try_emplace(text, now);
}

void WordLearner::rate(const std::string& word, uint8_t score) {
    dictionary_.set_score(word, score);
    changed_[word] = score;
}

void WordLearner::shift(const std::string& word, float by) {
    if (const auto p = pending_.find(word); p != pending_.end()) {
        if (by < 0 && !p->second.uses.empty()) p->second.uses.pop_back();
        return;
    }
    const Word* w = dictionary_.find(word);
    if (!w || locked_.count(word)) return;
    rate(word, shifted(w->score, by));
}

// (Moopad::imbueFixWordsVR, LangEnv::markMinimumScoreForWord, unlearnWord)
void WordLearner::lock(const std::string& word) {
    balances_.erase(word);
    picked_.erase(word);
    locked_.insert(word);
}

void WordLearner::vote(std::string_view word, float by) {
    const std::string text = key(word);
    if (pending(text) || !dictionary_.find(text)) learn(word);
    rate(text, shifted(dictionary_.find(text)->score, by));
    lock(text);
}

void WordLearner::favor(std::string_view word) {
    constexpr uint8_t kCommon = 191;  // 0.75
    const std::string text = key(word);
    if (pending(text) || !dictionary_.find(text)) learn(word);
    rate(text, std::max(dictionary_.find(text)->score, kCommon));
    lock(text);
}

void WordLearner::exile(std::string_view word) {
    const std::string text = key(word);
    if (pending(text)) erase(text);
    if (!dictionary_.find(text)) return;
    rate(text, 0);
    lock(text);
}

std::vector<WordLearner::Entry> WordLearner::changed() const {
    std::map<std::string, Entry> found;
    for (const auto& [text, score] : changed_)
        if (const Word* w = dictionary_.find(text)) found[text] = {*w, 0, locked_.count(text) != 0};
    for (const auto& [text, p] : pending_)
        if (const Word* w = dictionary_.find(text); w && !p.uses.empty()) found[text] = {*w, p.points(), false};
    std::vector<Entry> out;
    for (auto& [text, entry] : found) out.push_back(std::move(entry));
    return out;
}

// (Moopad::launchDictAdderMenu)
void WordLearner::learn(std::string_view written) {
    Word word = as_word(written);
    const Word* known = dictionary_.find(word.text);
    word.score = std::max(known ? known->score : uint8_t(0), kNewScore);
    pending_.erase(word.text);
    changed_[word.text] = word.score;
    lock(word.text);
    dictionary_.add(std::move(word));
}

void WordLearner::erase(const std::string& word) {
    const std::string text = word;  // may be the key that goes
    dictionary_.remove(text);
    pending_.erase(text);
}

bool WordLearner::update(double now) {
    bool changed = false;
    for (auto it = balances_.begin(); it != balances_.end();) {
        if (!(it->second.since + kBalanceAfter < now)) {
            ++it;
            continue;
        }
        shift(it->first, it->second.direction > 0 ? kBalance : -kBalance);
        it = balances_.erase(it);
        changed = true;
    }
    for (auto it = picked_.begin(); it != picked_.end();) {
        if (!(it->second + kBalanceAfter < now)) {
            ++it;
            continue;
        }
        shift(it->first, kPick);
        it = picked_.erase(it);
        changed = true;
    }
    std::vector<std::string> unused;
    for (const auto& [word, p] : pending_)
        if (p.uses.empty() && p.erase_at < now) unused.push_back(word);
    for (const std::string& word : unused) erase(word);
    return changed || !unused.empty();
}

void WordLearner::save(std::ostream& out) const {
    const auto flags = [&](const std::string& word) {
        const Word* w = dictionary_.find(word);
        return w ? w->flags : 0u;
    };
    for (const auto& [word, score] : changed_) out << word << '\t' << int(score) << '\t' << flags(word) << (locked_.count(word) ? "\tlocked\n" : "\n");
    out << '\n';
    out.precision(17);
    for (const auto& [word, p] : pending_) {
        if (p.uses.empty()) continue;
        out << word << '\t' << p.last_use << '\t' << flags(word) << '\t';
        for (const bool sure : p.uses) out << (sure ? '3' : '1');
        out << '\n';
    }
    out << '\n';
}

void WordLearner::load(std::istream& in) {
    const auto restore = [&](const std::string& word, uint8_t score, uint32_t flags) {
        if (!dictionary_.set_score(word, score)) dictionary_.add({.text = word, .score = score, .flags = flags});
    };
    std::string word;
    uint32_t flags = 0;
    for (std::string line; std::getline(in, line) && !line.empty();) {
        std::istringstream fields(line);
        int score = 0;
        if (!std::getline(fields, word, '\t') || !(fields >> score >> flags)) continue;
        changed_[word] = uint8_t(std::clamp(score, 0, 255));
        // How it is written may have changed as well.
        dictionary_.add({.text = word, .score = changed_[word], .flags = flags});
        if (std::string locked; fields >> locked) locked_.insert(word);
    }
    for (std::string line; std::getline(in, line) && !line.empty();) {
        std::istringstream fields(line);
        std::string uses;
        Pending p;
        if (!std::getline(fields, word, '\t') || !(fields >> p.last_use >> flags >> uses)) continue;
        for (const char c : uses) p.uses.push_back(c == '3');
        restore(word, kNewScore, flags);
        pending_[word] = std::move(p);
    }
}

void Misreadings::corrected(const std::string& from, const std::string& to, double now) {
    const auto length = [](const std::string& s) { return float(std::count_if(s.begin(), s.end(), [](char c) { return (c & 0xc0) != 0x80; })); };
    const float a = length(from), b = length(to), ratio = a / b;
    // Much shorter or longer ones are other words, not misread ones.
    if (a > 1.1f && b > 1.1f && ratio > 0.66f && ratio < 1.4f && from != to) waiting_.push_back({from, to, now + kBalanceAfter});
}

void Misreadings::deleted(const std::string& word) {
    std::erase_if(waiting_, [&](const Waiting& w) { return w.to == word; });
}

void Misreadings::update(double now) {
    std::erase_if(waiting_, [&](const Waiting& w) {
        if (now < w.until) return false;
        replacements_.erase(w.to);
        if (!w.from.empty()) {
            auto& all = replacements_[w.from];
            all.push_back(w.to);
            if (all.size() > kRemembered) all.erase(all.begin());
        }
        return true;
    });
}

std::vector<std::string> Misreadings::meant_by(const std::string& word) const {
    std::vector<std::string> best;
    const auto it = replacements_.find(word);
    if (it == replacements_.end()) return best;
    std::map<std::string, int> counts;
    for (const std::string& r : it->second) ++counts[r];
    int most = 2;
    for (const auto& [replacement, count] : counts) {
        if (count < most) continue;
        if (count > most) best.clear();
        most = count;
        best.push_back(replacement);
    }
    return best;
}

void Misreadings::save(std::ostream& out) const {
    for (const auto& [word, all] : replacements_) {
        out << word;
        for (const std::string& r : all) out << '\t' << r;
        out << '\n';
    }
    out << '\n';
}

void Misreadings::load(std::istream& in) {
    replacements_.clear();
    for (std::string line; std::getline(in, line) && !line.empty();) {
        std::istringstream fields(line);
        std::string word, replacement;
        std::getline(fields, word, '\t');
        while (std::getline(fields, replacement, '\t')) replacements_[word].push_back(replacement);
    }
}

}  // namespace nin
