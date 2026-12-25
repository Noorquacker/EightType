#include "nin/dictionary.h"

#include <algorithm>
#include <cassert>
#include <charconv>
#include <cstring>
#include <istream>
#include <iterator>
#include <numeric>

#include "nin/text.h"

namespace nin {

std::string Dictionary::spell(std::string_view text) {
    std::string out;
    for (size_t i = 0; i < text.size();) out += dictionary_letter(read_char(text, i));
    return out;
}

Dictionary::Dictionary(std::vector<Word> words) : Dictionary() {
    if (words.empty()) return;
    clear();
    std::vector<std::string> spelled;
    spelled.reserve(words.size());
    for (const Word& w : words) spelled.push_back(spell(w.text));
    std::vector<uint32_t> order(words.size());
    std::iota(order.begin(), order.end(), 0u);
    std::stable_sort(order.begin(), order.end(), [&](uint32_t a, uint32_t b) { return spelled[a] < spelled[b]; });

    // Builds the node for order[from, to), which share their first `depth` letters.
    auto build = [&](auto& self, bool root, uint32_t parent, size_t from, size_t to, size_t depth) -> void {
        const std::string &a = spelled[order[from]], &b = spelled[order[to - 1]];
        size_t end = depth;
        while (!root && end < a.size() && end < b.size() && a[end] == b[end] && end - depth < kNodeLetters) ++end;
        std::vector<Word> here;
        uint8_t score = 0;
        size_t shortest = 255;
        for (size_t i = from; i < to; ++i) {
            shortest = std::min(shortest, spelled[order[i]].size() - depth);
            if (spelled[order[i]].size() != end) continue;
            here.push_back(std::move(words[order[i]]));
            score = std::max(score, here.back().score);
        }
        const uint32_t me = add_node(parent, std::string_view(a).substr(depth, end - depth), uint8_t(shortest), score, here);
        for (size_t i = from; i < to;) {
            if (spelled[order[i]].size() == end) {
                ++i;
                continue;
            }
            size_t j = i + 1;
            while (j < to && spelled[order[j]][end] == spelled[order[i]][end]) ++j;
            // The children start with the letter they are told apart by.
            self(self, false, me, i, j, end);
            i = j;
        }
    };
    build(build, true, kRoot, 0, words.size(), 0);  // the root itself has no letters
    finish();
}

Dictionary Dictionary::load(std::istream& in) {
    return parse(std::string(std::istreambuf_iterator<char>(in), {}));
}

Dictionary Dictionary::parse(std::string_view lines) {
    std::vector<Word> words;
    words.reserve(size_t(std::count(lines.begin(), lines.end(), '\n')) + 1);
    while (!lines.empty()) {
        const size_t end = std::min(lines.find('\n'), lines.size());
        const std::string_view line = lines.substr(0, end);
        lines.remove_prefix(std::min(end + 1, lines.size()));
        const size_t tab = line.find('\t');
        if (tab == 0 || tab == std::string_view::npos) continue;
        const char* const stop = line.data() + line.size();
        int score = 0;
        const auto number = std::from_chars(line.data() + tab + 1, stop, score);
        if (number.ec != std::errc()) continue;
        Word w;
        w.text = line.substr(0, tab);
        w.score = uint8_t(std::clamp(score, 0, 255));
        if (number.ptr != stop && *number.ptr == '\t') std::from_chars(number.ptr + 1, stop, w.flags, 16);
        words.push_back(std::move(w));
    }
    return Dictionary(std::move(words));
}

int64_t Dictionary::node_of(std::string_view spelling) const {
    TriePath path(*this);
    for (const char c : spelling)
        if (!path.advance(c)) return -1;
    return path.ends_word() ? int64_t(path.node_index()) : -1;
}

const Word* Dictionary::find(std::string_view text) const {
    const int64_t i = node_of(spell(text));
    if (i < 0) return nullptr;
    const std::string wanted = lower(text);
    for (const Word& w : words(nodes_[size_t(i)]))
        if (w.text == wanted || lower(w.text) == wanted) return &w;
    return nullptr;
}

bool Dictionary::set_score(std::string_view text, uint8_t score) {
    const Word* w = find(text);
    if (!w) return false;
    words_[size_t(w - words_.data())].score = score;
    sync_node(uint32_t(node_of(spell(text))));
    return true;
}

// Updates what a node knows of its words and of the ones below.
void Dictionary::sync_node(uint32_t i) {
    Node& n = nodes_[i];
    n.score = 0;
    for (const Word& w : words(n)) n.score = std::max(n.score, w.score);
    size_t shortest = n.word_count ? 0 : 255;
    for (const uint32_t c : children(n)) shortest = std::min<size_t>(shortest, nodes_[c].shortest);
    n.shortest = uint8_t(std::min<size_t>(shortest + n.length, 255));
}

void Dictionary::add_child(uint32_t parent, uint32_t child) {
    const uint32_t at = nodes_[parent].first_child + nodes_[parent].child_count;
    children_.insert(children_.begin() + std::ptrdiff_t(at), child);
    for (Node& n : nodes_)
        if (n.first_child >= at) ++n.first_child;
    if (nodes_[parent].first_child > at || !nodes_[parent].child_count) nodes_[parent].first_child = at;
    ++nodes_[parent].child_count;
}

// Leaves the first `length` letters in the node and moves the rest, with all that follows, to a new one below.
void Dictionary::split(uint32_t i, size_t length) {
    const auto below = uint32_t(nodes_.size());
    Node rest = nodes_[i];
    rest.parent = i;
    rest.length = uint8_t(rest.length - length);
    rest.depth += uint32_t(length);
    std::memcpy(rest.letters, nodes_[i].letters + length, rest.length);
    std::memset(rest.letters + rest.length, 0, kNodeLetters - rest.length);
    for (const uint32_t c : children(rest)) nodes_[c].parent = below;
    Node& n = nodes_[i];
    n.length = uint8_t(length);
    std::memset(n.letters + length, 0, kNodeLetters - length);
    n.first_child = uint32_t(children_.size());
    n.child_count = n.word_count = 0;
    n.first_word = uint32_t(words_.size());
    nodes_.push_back(rest);
    sync_node(below);
    add_child(i, below);
}

void Dictionary::insert_word(uint32_t i, Word word) {
    Node& n = nodes_[i];
    if (!n.word_count) n.first_word = uint32_t(words_.size());
    const uint32_t at = n.first_word + n.word_count;
    words_.insert(words_.begin() + std::ptrdiff_t(at), std::move(word));
    for (Node& other : nodes_)
        if (&other != &n && other.first_word >= at) ++other.first_word;
    ++n.word_count;
}

void Dictionary::add(Word word) {
    if (const Word* known = find(word.text)) {
        words_[size_t(known - words_.data())] = word;
        sync_node(uint32_t(node_of(spell(word.text))));
        return;
    }
    const std::string spelling = spell(word.text);
    uint32_t at = kRoot;
    size_t pos = 0;
    while (pos < spelling.size()) {
        const auto below = children(nodes_[at]);
        const auto next = std::find_if(below.begin(), below.end(), [&](uint32_t c) { return nodes_[c].letters[0] == spelling[pos]; });
        if (next == below.end()) {
            const size_t length = std::min(spelling.size() - pos, kNodeLetters);
            const uint32_t child = add_node(at, std::string_view(spelling).substr(pos, length), 255, 0, {});
            nodes_[child].first_child = uint32_t(children_.size());
            add_child(at, child);
            at = child;
            pos += length;
            continue;
        }
        at = *next;
        size_t same = 1;
        while (same < nodes_[at].length && pos + same < spelling.size() && nodes_[at].letters[same] == spelling[pos + same]) ++same;
        if (same < nodes_[at].length) split(at, same);
        pos += same;
    }
    insert_word(at, std::move(word));
    for (;; at = nodes_[at].parent) {
        sync_node(at);
        if (at == kRoot) return;
    }
}

bool Dictionary::remove(std::string_view text) {
    const Word* w = find(text);
    if (!w) return false;
    uint32_t at = uint32_t(node_of(spell(text)));
    const auto index = uint32_t(w - words_.data());
    words_.erase(words_.begin() + std::ptrdiff_t(index));
    for (Node& n : nodes_)
        if (n.first_word > index) --n.first_word;
    --nodes_[at].word_count;
    for (;; at = nodes_[at].parent) {
        sync_node(at);
        if (at == kRoot) return true;
        const Node& n = nodes_[at];
        if (n.word_count || n.child_count) continue;
        // Nothing left below: takes the node off its parent. Its place stays unused.
        Node& p = nodes_[n.parent];
        const auto from = children_.begin() + std::ptrdiff_t(p.first_child);
        const auto found = std::find(from, from + std::ptrdiff_t(p.child_count), at);
        const auto child = uint32_t(found - children_.begin());
        children_.erase(found);
        for (Node& other : nodes_)
            if (other.first_child > child) --other.first_child;
        --p.child_count;
    }
}

uint32_t Dictionary::add_node(uint32_t parent, std::string_view letters, uint8_t shortest, uint8_t score,
                              std::span<const Word> words) {
    assert(letters.size() <= kNodeLetters);
    Node n;
    std::copy(letters.begin(), letters.end(), n.letters);
    n.length = uint8_t(letters.size());
    n.shortest = shortest;
    n.score = score;
    n.parent = parent;
    n.depth = nodes_.empty() ? 0 : nodes_[parent].end_depth();
    n.first_word = uint32_t(words_.size());
    n.word_count = uint32_t(words.size());
    words_.insert(words_.end(), words.begin(), words.end());
    nodes_.push_back(n);
    return uint32_t(nodes_.size() - 1);
}

void Dictionary::finish() {
    for (size_t i = 1; i < nodes_.size(); ++i) ++nodes_[nodes_[i].parent].child_count;
    uint32_t total = 0;
    for (Node& n : nodes_) {
        n.first_child = total;
        total += n.child_count;
        n.child_count = 0;
    }
    children_.resize(total);
    for (size_t i = 1; i < nodes_.size(); ++i) {
        Node& p = nodes_[nodes_[i].parent];
        children_[p.first_child + p.child_count++] = uint32_t(i);
    }
}

std::string Dictionary::spelling(uint32_t i) const {
    std::string out(nodes_[i].end_depth(), 0);
    for (;; i = nodes_[i].parent) {
        std::memcpy(out.data() + nodes_[i].depth, nodes_[i].letters, nodes_[i].length);
        if (i == kRoot) return out;
    }
}

bool TriePath::can_advance(char letter) const {
    TriePath next = *this;
    return !letter || next.advance(letter);
}

bool TriePath::can_advance(std::string_view letters) const {
    TriePath next = *this;
    return std::all_of(letters.begin(), letters.end(), [&](char c) { return next.advance(c); });
}

bool TriePath::advance(char letter) {
    const Dictionary::Node& n = node();
    if (pos_ < n.length) {
        if (n.letters[pos_] != letter) return false;
        ++pos_;
        return true;
    }
    for (const uint32_t c : dictionary_->children(n))
        if (dictionary_->node(c).letters[0] == letter) {
            node_ = c;
            pos_ = 1;
            return true;
        }
    return false;
}

std::string TriePath::spelling() const {
    std::string s = dictionary_->spelling(node_);
    s.resize(size_t(length()));
    return s;
}

void TriePath::letters_before(char letter, std::vector<char>& out) const {
    const Dictionary::Node& n = node();
    auto consider = [&](char between) {
        TriePath next = *this;
        if (next.advance(between) && next.can_advance(letter)) out.push_back(between);
    };
    if (pos_ < n.length) consider(n.letters[pos_]);
    else
        for (const uint32_t c : dictionary_->children(n)) consider(dictionary_->node(c).letters[0]);
}

void TriePath::possible_letters(int ahead, std::vector<char>& out) const {
    auto visit = [&](auto& self, const Dictionary::Node& n, int pos) -> void {
        if (pos < n.length) {
            out.push_back(n.letters[pos]);
            return;
        }
        for (const uint32_t c : dictionary_->children(n)) self(self, dictionary_->node(c), pos - n.length);
    };
    visit(visit, node(), pos_ + ahead);
}

}  // namespace nin
