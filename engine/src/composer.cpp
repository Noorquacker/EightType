#include "nin/composer.h"

#include <algorithm>
#include <cmath>
#include <istream>
#include <ostream>

#include "nin/spacing.h"
#include "nin/tuning.h"
#include "nin/typed.h"

namespace nin {
namespace {

constexpr double kRethink = 7;       // a correction may be taken back for so long
constexpr double kRetype = 13;       // a word typed instead of a deleted one is a correction for so long
constexpr float kOutOfContext = 4;   // after such a pause the words before do not matter

bool same_word(std::string_view a, std::string_view b) { return standard(a) == standard(b); }

void put_first(std::vector<Suggestion>& all, const std::string& text) {
    const auto chosen = std::find_if(all.begin(), all.end(), [&](const Suggestion& s) { return same_word(s.text, text); });
    if (chosen == all.end()) all.insert(all.begin(), {text, 0, false});
    else std::rotate(all.begin(), chosen, chosen + 1);
}

// Who hesitates on the way through a word means it, and context counts less.
float eagerness(const std::vector<Stroke>& strokes) {
    bool lingered = false;
    int slow_downs = 0;
    for (const Stroke& s : strokes)
        for (const TouchPoint& p : s.points) {
            if (p.flags & (kFirstPoint | kLastPoint)) continue;
            lingered |= p.dwell > 0.11f;
            slow_downs += p.has(kPaceChange) && p.turn_angle < 30;
        }
    const float eager = lingered ? 0.5f : 1.0f;
    return slow_downs ? eager * tuning::Moopad_performNeoMarkov_0(float(slow_downs)) : eager;
}

}  // namespace

Composer::Composer(KeyboardGeometry keyboard, Dictionary dictionary, EngineOptions engine, ComposerOptions options)
    : options_(options), dictionary_(std::move(dictionary)), engine_(std::move(keyboard), dictionary_, engine), learner_(dictionary_) {}

void Composer::set_text_before(std::string_view text, double now) {
    settle();
    sentence_start_ = starts_sentence(text);
    shift_.reset();
    const size_t line = text.rfind('\n');
    whole_ = line != std::string_view::npos || text.size() < 50;
    if (line != std::string_view::npos) text.remove_prefix(line + 1);
    before_ = PhraseHistory::tokens(standard(text));
    last_time_ = now;
    deleted_.reset();
    expect();
}

void Composer::expect() {
    std::vector<std::string> before = before_;
    before.insert(before.end(), last_.tokens.begin(), last_.tokens.end());
    expected_ = Expectations(history_, before, whole_);
    engine_.options().search.expected_words = expected_.words();
}

// The last word will not be changed any more.
void Composer::settle() {
    if (!last_.tokens.empty()) {
        if (choices_.size() == kChoices) choices_.erase(choices_.begin());
        choices_.push_back({{}, std::move(last_.suggestions), last_.time, std::move(last_.before)});
    }
    for (std::string& t : last_.tokens) {
        history_.add(t);
        before_.push_back(std::move(t));
    }
    last_ = {};
}

// The words of this sentence, the last one first.
std::vector<std::string> Composer::words_before() const {
    std::vector<std::string> out;
    for (const auto* tokens : {&last_.tokens, &before_})
        for (auto t = tokens->rbegin(); t != tokens->rend() && out.size() < 2; ++t) {
            if (PhraseHistory::ends_sentence(*t)) return out;
            out.push_back(*t);
        }
    return out;
}

// The words of the dictionary with the capitals they need.
std::string Composer::display(std::string_view text, Shift shift) const {
    std::string out;
    for (size_t from = 0; from < text.size();) {
        const size_t space = std::min(text.find(' ', from), text.size());
        const std::string_view word = text.substr(from, space - from);
        const nin::Word* known = dictionary_.find(word);
        if (from) out += ' ';
        out += written(known ? *known : nin::Word{std::string(word)}, from && shift == Shift::kNext ? Shift::kNone : shift);
        from = space + 1;
    }
    return options_.curly_quotes ? curly(out) : out;
}

std::vector<Completion> Composer::completions(size_t most, double now) {
    std::vector<Completion> out = engine_.completions(recent_, most, now);
    for (Completion& c : out) c.text = display(c.text, shift());
    return out;
}

std::vector<Expectations::Phrase> Composer::next_phrases() const {
    std::vector<Expectations::Phrase> out = expected_.phrases();
    for (Expectations::Phrase& p : out)
        for (std::string& w : p.words) w = display(w, &w == &p.words[0] ? shift() : Shift::kNone);
    return out;
}

float Composer::context_factor(const std::string& text, const std::vector<std::string>& before, float haste, float strength) const {
    std::string word(text), second, before_that = before.size() > 1 ? before[1] : "", previous = before.empty() ? "" : before[0];
    // Of two words the second one follows the first.
    if (const size_t space = word.find(' '); space != std::string::npos) {
        second = word.substr(space + 1);
        word.resize(space);
        before_that = previous;
        previous = word;
    }
    float pair = 1, phrase = 1;
    if (!previous.empty()) pair = std::pow(corrections_.factor(before_that, previous, second.empty() ? word : second), haste);
    if (!before.empty()) phrase = expected_.factor(word, second);
    return std::pow(pair, strength * options_.corrections_weight * 0.6f) * std::pow(phrase, strength * options_.phrases_weight * 0.34f);
}

bool Composer::first_word_done(Vec2 pos, double time) {
    const WordBreakOptions& breaks = engine_.options().breaks;
    if (!breaks.at_pauses || !breaks.settle || engine_.touching() || engine_.strokes().size() < 2) return false;
    if (!engine_.paused(pos, time)) return false;
    const std::vector<Suggestion> best = suggestions(1, time);
    if (best.empty() || !best[0].second_word || best[0].text.find(' ') == std::string::npos) return false;
    engine_.split(size_t(best[0].first_word), size_t(best[0].second_word));
    return true;
}

bool Composer::undo() {
    return engine_.undo();
}

std::vector<Suggestion> Composer::suggestions(size_t most, double now) {
    std::vector<Suggestion> out;
    const size_t count = engine_.sensible_strokes();
    for (Candidate& c : engine_.candidates(std::max<size_t>(most, 10), count)) out.push_back({std::move(c.text), c.score, false, c.first_word, c.second_word});
    // An ending that was tapped after a pause is one, whatever words look like it.
    for (Suggestion& s : out) {
        if (!s.second_word) continue;
        const TypedText second = typed_text(std::span(engine_.strokes()).subspan(size_t(s.second_word)), engine_.keyboard());
        if (const size_t space = s.text.find(' '); space != std::string::npos && is_ending(second.text)) s.text = s.text.substr(0, space) + second.text;
    }
    for (size_t i = 0; i < out.size(); ++i)
        out.erase(std::remove_if(out.begin() + std::ptrdiff_t(i) + 1, out.end(), [&](const Suggestion& s) { return s.text == out[i].text; }), out.end());

    // A word that often turned out to be another one, unless it is very common itself
    if (!out.empty())
        if (const nin::Word* top = dictionary_.find(out[0].text); top && float(top->score) / 255.0f <= 0.7f)
            for (std::string& meant : misreadings_.meant_by(out[0].text)) out.push_back({std::move(meant), out[0].score + 0.01f, false});

    const TypedText typed = typed_text(engine_.strokes(), engine_.keyboard());
    if (!typed.text.empty()) {
        const nin::Word* known = dictionary_.find(typed.text);
        const bool rated_low = known && float(known->score) / 255.0f < 0.5f;
        const bool ending = typed.text.size() > 1 && typed.text[0] == '\'';  // nobody hits the apostrophe first by mistake
        const float score = ending || engine_.undone() || count < engine_.strokes().size() ? kSurelyTyped : typed_score(typed, rated_low, out.empty() ? 0.0f : out[0].score);
        const Suggestion literal{typed.text, score, true};
        const auto same = std::find_if(out.begin(), out.end(), [&](const Suggestion& s) { return s.text == typed.text; });
        if (same == out.end()) out.push_back(literal);
        else if (same->score < literal.score) *same = literal;
        else same->literal = true;
    }

    std::erase_if(out, [](const Suggestion& s) { return s.score < 0.01f; });

    const auto& strokes = engine_.strokes();
    if (strokes.empty()) return {};
    double start = strokes[0].start_time;
    for (const Stroke& s : strokes) start = std::min(start, s.start_time);
    if (const auto pause = float(start - last_time_); pause <= kOutOfContext && !engine_.undone()) {
        const std::vector<std::string> before = words_before();
        const float strength = eagerness(strokes), haste = tuning::Moopad_performNeoMarkov_1(pause);
        for (Suggestion& s : out) s.score *= context_factor(s.text, before, haste, strength);
    }
    // The word that was just deleted is not what was meant.
    if (deleted_)
        for (Suggestion& s : out)
            if (same_word(s.text, deleted_->suggestions[0].text))
                s.score *= tuning::Moopad_syncBackspaceRetypePenalties(float(now - deleted_->time));

    std::stable_sort(out.begin(), out.end(), [](const Suggestion& a, const Suggestion& b) { return a.score > b.score; });

    // What is tapped stays as it is, unless it is short: nobody bothers to shift for "I".
    constexpr size_t kShort = 4;
    std::vector<Suggestion> shown;
    for (Suggestion& s : out) {
        if (shown.size() == most) break;
        if (!s.literal || s.text.size() <= kShort) s.text = display(s.text, shift());
        else s.text = written(nin::Word{options_.curly_quotes ? curly(s.text) : s.text}, shift());
        const auto twice = std::find_if(shown.begin(), shown.end(), [&](const Suggestion& o) { return o.text == s.text; });
        if (twice == shown.end()) shown.push_back(std::move(s));
        else twice->literal |= s.literal;
    }
    return shown;
}

void Composer::correct(const std::string& from, const std::string& to, const std::vector<std::string>& before, double now) {
    if (standard(from) == standard(to)) return;
    learner_.corrected(straight(from), straight(to), now);
    if (before.empty()) return;
    waiting_.push_back({before.size() > 1 ? before[1] : "", before[0], standard(from), standard(to), now});
}

// Words that are unknown, or were chosen against the odds.
void Composer::learn(const std::string& text, const std::vector<Suggestion>& offered, double now) {
    const auto chosen = std::find_if(offered.begin(), offered.end(), [&](const Suggestion& s) { return same_word(s.text, text); });
    const bool sure = chosen != offered.begin() || offered.empty() || chosen->literal;
    for (size_t from = 0; from < text.size();) {
        const size_t space = std::min(text.find(' ', from), text.size());
        learner_.used(std::string_view(text).substr(from, space - from), sure, now);
        from = space + 1;
    }
    if (sure && text.find(' ') == std::string::npos) learner_.picked(text, now);
}

void Composer::commit(const std::string& text, double now) {
    std::vector<Suggestion> offered = suggestions(10, now);
    // A capital that only starts the sentence is not part of the word.
    std::string plain = straight(text);
    if (const nin::Word w = as_word(plain); shift() == Shift::kNext && w.flags == nin::Word::kFirstCapital) plain = w.text;
    engine_.next_word();
    settle();
    if (!offered.empty() && !same_word(offered[0].text, text)) {
        correct(offered[0].text, text, words_before(), now);
    } else if (deleted_ && now - deleted_->time < kRetype) {
        // Deleting a word and typing another one of its suggestions corrects it as well.
        const auto& old = deleted_->suggestions;
        if (std::any_of(old.begin(), old.end(), [&](const Suggestion& s) { return same_word(s.text, text); })) correct(old[0].text, text, words_before(), now);
        else misreadings_.corrected(standard(old[0].text), standard(text), now);
    }
    deleted_.reset();
    learn(plain, offered, now);
    put_first(offered, text);
    last_ = {PhraseHistory::tokens(standard(text)), std::move(offered), now, words_before()};
    recent_.used(standard(text), now);
    if (dictionary_.find(straight(text))) misreadings_.used(standard(text), now);
    last_time_ = now;
    sentence_start_ = false;
    if (shift_ != Shift::kLock) shift_.reset();
    expect();
}

void Composer::end_sentence(char mark, double now) {
    settle();
    const std::string token(1, mark);
    if (!PhraseHistory::ends_sentence(token) || before_.empty() || PhraseHistory::ends_sentence(before_.back())) return;
    history_.add(token);
    before_.push_back(token);
    last_time_ = now;
    sentence_start_ = true;
    expect();
}

void Composer::delete_last(double now) {
    if (last_.tokens.empty()) return;
    const std::string text = last_.suggestions[0].text;
    learner_.deleted(straight(text), now);
    recent_.deleted(standard(text), now);
    misreadings_.deleted(standard(text));
    std::erase_if(waiting_, [&](const Correction& c) {
        if (c.to != standard(text)) return false;
        learner_.corrected(c.to, c.from, now);  // takes back the other half
        return true;
    });
    deleted_ = std::move(last_);
    deleted_->time = now;
    last_ = {};
    last_time_ = now;
    sentence_start_ = before_.empty() ? whole_ : PhraseHistory::ends_sentence(before_.back());
    expect();
}

void Composer::replace_last(const std::string& text, double now) {
    if (last_.tokens.empty() || last_.suggestions[0].text == text) return;
    std::vector<Suggestion> offered = std::move(last_.suggestions);
    last_ = {};
    learner_.deleted(straight(offered[0].text), now);
    recent_.deleted(standard(offered[0].text), now);
    misreadings_.deleted(standard(offered[0].text));
    recent_.used(standard(text), now);
    correct(offered[0].text, text, words_before(), now);
    learn(straight(text), offered, now);
    put_first(offered, text);
    last_ = {PhraseHistory::tokens(standard(text)), std::move(offered), now, words_before()};
    expect();
}

std::vector<Composer::Committed>::const_iterator Composer::choice(std::string_view written) const {
    const std::string text(written);
    const auto it = std::find_if(choices_.rbegin(), choices_.rend(), [&](const Committed& c) { return same_word(c.suggestions[0].text, text); });
    return it == choices_.rend() ? choices_.end() : std::prev(it.base());
}

std::vector<Suggestion> Composer::suggestions_for(std::string_view written) const {
    if (!last_.tokens.empty() && same_word(last_.suggestions[0].text, std::string(written))) return last_.suggestions;
    const auto it = choice(written);
    return it == choices_.end() ? std::vector<Suggestion>{} : it->suggestions;
}

void Composer::replace(const std::string& from, const std::string& to, double now) {
    if (from == to) return;
    if (!last_.tokens.empty() && same_word(last_.suggestions[0].text, from)) return replace_last(to, now);
    const auto found = choice(from);
    if (found == choices_.end()) return;
    Committed& c = choices_[size_t(found - choices_.begin())];
    learner_.deleted(straight(from), now);
    recent_.deleted(standard(from), now);
    misreadings_.deleted(standard(from));
    recent_.used(standard(to), now);
    correct(from, to, c.before, now);
    learn(straight(to), c.suggestions, now);
    put_first(c.suggestions, to);
}

void Composer::update(double now) {
    learner_.update(now);
    misreadings_.update(now);
    std::erase_if(waiting_, [&](const Correction& c) {
        if (!(c.time + kRethink < now)) return false;
        for (const auto& [word, amount] : {std::pair{&c.from, -1}, std::pair{&c.to, 1}}) {
            corrections_.reinforce(c.before, *word, amount);
            if (!c.before_that.empty()) corrections_.reinforce(c.before_that, c.before, *word, amount);
        }
        return true;
    });
}

void Composer::save(std::ostream& out) const {
    learner_.save(out);
    corrections_.save(out);
    history_.save(out);
    recent_.save(out);
    misreadings_.save(out);
}

void Composer::load(std::istream& in) {
    learner_.load(in);
    corrections_.load(in);
    history_.load(in);
    recent_.load(in);
    misreadings_.load(in);
    expect();
}

}  // namespace nin
