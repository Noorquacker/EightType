#!/usr/bin/env python3
"""Makes the emoji panel's list from Unicode's (https://unicode.org/Public/emoji/latest/emoji-test.txt):

    make_emoji.py emoji-test.txt > ../app/src/main/assets/emoji.tsv

Each line is a category, a tab and its emoji. Skin tones are left out, the app adds them. It hides what the phone cannot show.
"""
import sys

TONES = range(0x1F3FB, 0x1F400)

group, groups = None, {}
for line in open(sys.argv[1], encoding="utf-8"):
    if line.startswith("# group:"):
        group = line.split(":", 1)[1].strip()
    elif "; fully-qualified" in line:
        points = [int(p, 16) for p in line.split(";")[0].split()]
        if not any(p in TONES for p in points):
            groups.setdefault(group, []).append("".join(map(chr, points)))
for name, emoji in groups.items():
    print(name, "".join(emoji), sep="\t")
