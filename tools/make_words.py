#!/usr/bin/env python3
"""Makes a word list for the engine from one of Android's (Apache License 2.0) and words that it lacks:

    make_words.py en_US_wordlist.combined.gz extra_words.txt > ../app/src/main/assets/words.tsv

https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/refs/heads/main/dictionaries/
Each line of the output is a word, its score from 0 to 255 and its flags (Word::Flag in engine/include/nin/dictionary.h).
"""
import gzip
import re
import sys

LOWER_CASE_TOO, FIRST_CAPITAL, ALL_CAPITALS = 1 << 5, 1 << 6, 1 << 7
MOST_WORDS = 80000
# Swipes for "all" or "see" look a lot like "sl" or "sse", so short words are chosen by hand and the rest are left out.
TWO_LETTERS = set("""ad ah am an as at aw ax be by do eh er ew ex go ha he hi ho id if in is it ma me mm my no of oh ok on or ox pa pi re
    sh so to uh um up us we ya ye yo uk eu tv pc dj dr mr ms st vs la""".split())
NOT_WORDS = set("""ala avg bhp bon cal cha chu cit col cot deg des edu esp eta exe foo ftp gar gen gov hag ius jin jun jus kun lac lat mil moa moi
    mol mpg noir maître ops pip ppb ppg ppm psi pts qui rec rem rep ret sse syn tat til vir www yds""".split())
MOST_ABBREVIATIONS = 120  # of three capitals, such as USA
# Contractions are easy to miss, and always meant when they are hit.
CONTRACTION = re.compile(r"(i|you|he|she|it|we|they|that|there|who|what)'(m|re|ve|ll|d|s)|let's|(here|where|how|when)'s|[a-z]+n't")
CONTRACTION_SCORE = 225

# Scores by how many words are more common. Measured: other curves get fewer words right.
SCORES = [(0, 255), (100, 242), (300, 225), (1000, 200), (3000, 185), (10000, 165), (30000, 135), (80000, 90)]


def score(rank):
    for (r0, s0), (r1, s1) in zip(SCORES, SCORES[1:]):
        if rank <= r1:
            return round(s0 + (s1 - s0) * (rank - r0) / (r1 - r0))
    return SCORES[-1][1]


def classify(text):
    """The text in lower case, unless its capitals are inside, and the flags."""
    lower = text.lower()
    if text == lower:
        return text, LOWER_CASE_TOO
    if text == lower[0].upper() + lower[1:]:
        return lower, FIRST_CAPITAL
    if text == text.upper():
        return lower, ALL_CAPITALS
    return text, 0  # iPhone


def main():
    words = {}  # in lower case: [frequency, flags, text]
    for line in gzip.open(sys.argv[1], "rt", encoding="utf-8"):
        m = re.match(r" word=([^,]+),f=(\d+),", line)
        if not m or m[2] == "0":  # 0: "never suggest"
            continue
        text, frequency = m[1], int(m[2])
        # Letters, with single apostrophes or hyphens between or before them
        if not re.fullmatch(r"'?[^\W\d_]+(['-][^\W\d_]+)*", text):
            continue
        # The engine puts 's behind any word by itself.
        if text.lower().endswith("'s") and not CONTRACTION.fullmatch(text.lower()):
            continue
        lower = text.lower()
        text, flags = classify(text)
        old = words.get(lower)
        if old:
            # A capitalized form that is much rarer is only the start of sentences.
            if frequency < old[0] - 60:
                continue
            words[lower] = [max(old[0], frequency), (0 if old[0] < frequency - 60 else old[1]) | flags, lower]
        else:
            words[lower] = [frequency, flags, text]
    ranked, abbreviations = [], 0
    for word in sorted(words.items(), key=lambda w: (-w[1][0], w[0])):
        lower, (_, flags, _) = word
        if lower in NOT_WORDS or len(lower) == 1 and lower not in "ai" or len(lower) == 2 and lower not in TWO_LETTERS:
            continue
        if len(lower) == 3 and flags == ALL_CAPITALS:
            abbreviations += 1
            if abbreviations > MOST_ABBREVIATIONS:
                continue
        ranked.append(word)
    ranked = ranked[:MOST_WORDS]
    out = {}
    for rank, (_, (_, flags, text)) in enumerate(ranked):
        if flags == LOWER_CASE_TOO:
            flags = 0
        out[text] = max(score(rank), CONTRACTION_SCORE if CONTRACTION.fullmatch(text) else 0), flags
    for line in open(sys.argv[2], encoding="utf-8"):
        if line.strip() and not line.startswith("#"):
            text, rank = line.split()
            text, flags = classify(text)
            out.pop(text.lower(), None)
            out[text] = score(int(rank)), 0 if flags == LOWER_CASE_TOO else flags
    for text, (s, flags) in sorted(out.items()):
        print(f"{text}\t{s}\t{flags:x}" if flags else f"{text}\t{s}")


if __name__ == "__main__":
    main()
