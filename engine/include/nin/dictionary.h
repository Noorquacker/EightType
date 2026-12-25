// Word list as a compressed trie (CompactTrie in the original): every node holds up to eight letters.
#pragma once
#include <cstdint>
#include <iosfwd>
#include <span>
#include <string>
#include <string_view>
#include <vector>

#include "nin/keys.h"

namespace nin {

struct Word {
    enum Flag : uint32_t {
        kLowerCaseToo = 1 << 5,  // besides one of the next two: "us", "bill"
        kFirstCapital = 1 << 6,  // "London", "I'll"
        kAllCapitals = 1 << 7,   // "USB"; both: "Aids"
        kDisabled = 1 << 17,
    };

    std::string text;    // in lower case, with accents and apostrophes, but "iPhone"; see nin/text.h for the rest
    uint8_t score = 0;   // how common it is
    uint32_t flags = 0;

    bool has(Flag f) const { return flags & f; }
};

class Dictionary {
public:
    static constexpr size_t kNodeLetters = 8;

    struct Node {
        char letters[kNodeLetters] = {};
        uint8_t length = 0;
        uint8_t shortest = 0;  // letters from this node's start to the nearest end of a word
        uint8_t score = 0;     // best of its words
        uint32_t parent = 0;
        uint32_t depth = 0;    // letters before this node
        uint32_t first_child = 0, child_count = 0;
        uint32_t first_word = 0, word_count = 0;

        std::string_view text() const { return {letters, length}; }
        bool ends_word() const { return word_count != 0; }
        uint32_t end_depth() const { return depth + length; }
    };

    Dictionary() { add_node(kRoot, {}, 255, 0, {}); }  // no words
    explicit Dictionary(std::vector<Word> words);
    // Reads lines of a word, its score from 0 to 255 and optionally its flags (hexadecimal), with tabs in between.
    static Dictionary load(std::istream& in);
    static Dictionary parse(std::string_view lines);

    // How a word is spelled in the trie: lower case letters, kWildcard for everything else.
    static std::string spell(std::string_view text);

    static constexpr uint32_t kRoot = 0;
    const Node& node(uint32_t i) const { return nodes_[i]; }
    size_t node_count() const { return nodes_.size(); }
    std::span<const uint32_t> children(const Node& n) const { return {children_.data() + n.first_child, n.child_count}; }
    std::span<const Word> words(const Node& n) const { return {words_.data() + n.first_word, n.word_count}; }
    std::span<const Word> words() const { return words_; }
    // Changes how common a word is, as when it has been used. False if there is no such word.
    bool set_score(std::string_view text, uint8_t score);
    const Word* find(std::string_view text) const;  // whatever its case
    // Adding and removing words moves the others, so neither may be done while a search or a TriePath is in use. Takes some
    // 0.1 ms, for the few words that a user adds. A word that exists is replaced.
    void add(Word word);
    bool remove(std::string_view text);

    std::string spelling(uint32_t node) const;  // from the root to the end of the node

    // For importers: clear() first, then this for the root and each node below one that is there, keeping the order of the calls
    // among siblings. finish() has to be called after the last one.
    void clear() { nodes_.clear(), children_.clear(), words_.clear(); }
    uint32_t add_node(uint32_t parent, std::string_view letters, uint8_t shortest, uint8_t score, std::span<const Word> words);
    void finish();

private:
    // The node where the spelling ends, or -1.
    int64_t node_of(std::string_view spelling) const;
    void add_child(uint32_t parent, uint32_t child);
    void split(uint32_t node, size_t length);
    void insert_word(uint32_t node, Word word);
    void sync_node(uint32_t node);

    std::vector<Node> nodes_;
    std::vector<uint32_t> children_;
    std::vector<Word> words_;
};

// A position in the trie while a word is being spelled (CompactTriePath).
class TriePath {
public:
    TriePath() = default;
    explicit TriePath(const Dictionary& d) : dictionary_(&d) {}

    bool can_advance() const { return pos_ != node().length || node().child_count; }
    bool can_advance(char letter) const;
    bool can_advance(std::string_view letters) const;
    bool advance(char letter);
    bool ends_word() const { return pos_ == node().length && node().ends_word(); }
    std::span<const Word> words() const { return ends_word() ? dictionary_->words(node()) : std::span<const Word>{}; }
    int length() const { return int(node().depth) + pos_; }
    int shortest_until_end() const { return node().shortest - pos_; }
    std::string spelling() const;
    // Letters that may stand between here and `letter`.
    void letters_before(char letter, std::vector<char>& out) const;
    // Letters possible `ahead` letters after the next one.
    void possible_letters(int ahead, std::vector<char>& out) const;

    uint32_t node_index() const { return node_; }
    const Dictionary::Node& node() const { return dictionary_->node(node_); }
    friend bool operator==(const TriePath& a, const TriePath& b) { return a.node_ == b.node_ && a.pos_ == b.pos_; }
    friend auto operator<=>(const TriePath& a, const TriePath& b) {
        return a.node_ != b.node_ ? a.node_ <=> b.node_ : a.pos_ <=> b.pos_;
    }

private:
    const Dictionary* dictionary_ = nullptr;
    uint32_t node_ = Dictionary::kRoot;
    int pos_ = 0;
};

}  // namespace nin
