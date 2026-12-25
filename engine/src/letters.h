// Which letter stands for a character in the dictionary: base letters, and letters of their own for sharp s and the like.
// Other alphabets use a to z too, in the order of the characters. Taken from the original (get_trie_chara) by asking it
// for every character.
#pragma once
#include <string_view>

namespace nin {

struct LetterRange {
    char32_t first;
    std::string_view letters;  // & where there is none
};
inline constexpr LetterRange kLetterRanges[] = {
    {0xc0,
     "aaaaaa\"ceeeeiiiiAnooooo&ouuuuy#!aaaaaa\"ceeeeiiiiAnooooo&ouuuuy#yaaaaaaccccccccddddeeeeeeeeeegg"
     "gggggghhhhiiiiiiiiii%%jjkkkllllllllllnnnnnn&nnoooooo((rrrrrrssssssssttttttuuuuuuuuuuuuwwyyyzzzzz"
     "z&b&bbbb&cc&&ddde&&ff&&h&&kkll&&n&oo&&pp&ss&sttt&uu&&yyzz"},
    {0x1cd,
     "aaiioouuuuuuuuuueaaaa\"\"ggggkkoooo&&j&&&ggh&nnaa\"\"ooaaaaeeeeiiiioooorrrruuuusstt&&hhnd&&zzaae"
     "eooooooooyylntj&&&ccl&sz&&b&&eejjqqrryy"},
    {0x410,
     "abcdefghijklmnopqrstuvwxyz!\"!#$%abcdefghijklmnopqrstuvwxyz!\"!#$%&f&&#&\"\""},
    {0x491,
     "d"},
    {0x5d0,
     "abcdefghijklmnopqrstuvwxyz!"},
    {0x1100,
     "3&21&0ZY&X&WV&UTSRQ"},
    {0x1161,
     "PON&MLK&J&&&IH&&&GF&E"},
    {0x1ea1,
     "a&a&a&a&a&a&a&a&a&a&a&a&e&e&e&e&e&e&e&e&i&i&o&o&o&o&o&o&o&o&o&o&o&o&u&u&u&u&u&u&u&y&y&y&y"},
};

}  // namespace nin
