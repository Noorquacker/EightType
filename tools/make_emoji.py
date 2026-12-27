#!/usr/bin/env python3
"""Makes the emoji panel's list and what it is searched for with, from Unicode's emoji-test.txt
(https://unicode.org/Public/emoji/latest/emoji-test.txt) and the two en.xml of CLDR in common/annotations and common/annotationsDerived
(https://github.com/unicode-org/cldr):

    make_emoji.py emoji-test.txt > ../app/src/main/assets/emoji.tsv
    make_emoji.py emoji-test.txt annotations/en.xml annotationsDerived/en.xml > ../app/src/main/assets/emoji_words.tsv

Each line of the first is a category, a tab and its emoji. Skin tones are left out, the app adds them. It hides what the phone cannot show.
Each line of the second is an emoji, its name, and other words for it with | in between, all in lower case.
"""
import re
import sys
import xml.etree.ElementTree as xml

TONES = range(0x1F3FB, 0x1F400)

group, groups, names = None, {}, {}
for line in open(sys.argv[1], encoding="utf-8"):
    if line.startswith("# group:"):
        group = line.split(":", 1)[1].strip()
    elif "; fully-qualified" in line:
        points = [int(p, 16) for p in line.split(";")[0].split()]
        if not any(p in TONES for p in points):
            emoji = "".join(map(chr, points))
            groups.setdefault(group, []).append(emoji)
            names[emoji] = re.search(r"# \S+ E[\d.]+ (.+)", line).group(1)

if len(sys.argv) == 2:
    for name, emoji in groups.items():
        print(name, "".join(emoji), sep="\t")
    sys.exit()


def clean(text):
    return re.sub(r"[^\w&'+-]+", " ", text.lower().replace("’", "'")).strip()


words = {}
for file in sys.argv[2:]:
    for a in xml.parse(file).iter("annotation"):
        words.setdefault(a.get("cp"), {})[a.get("type", "words")] = a.text
for emoji, name in names.items():
    found = words.get(emoji.replace("\ufe0f", ""), {})
    name = clean(found.get("tts", name))
    others = [clean(w) for w in found.get("words", "").split("|")]
    print(emoji, name, "|".join(w for w in dict.fromkeys(others) if w and w != name), sep="\t")
