"""Compare bundled readings with the publisher's CC-CEDICT release, in memory.

CC-CEDICT is a diagnostic reference, not redistributed as part of the app.
Differences are candidates, not automatic corrections (regional and neutral-tone variants exist).
"""
import collections
import gzip
import json
from pathlib import Path
import re
import unicodedata
import urllib.request

root = Path(__file__).resolve().parents[1]
url = "https://www.mdbg.net/chinese/export/cedict/cedict_1_0_ts_utf-8_mdbg.txt.gz"
data = gzip.decompress(urllib.request.urlopen(url, timeout=60).read()).decode("utf-8")


def accented(syllable):
    token = syllable.lower().replace("u:", "ü").replace("v", "ü")
    if not token[-1:].isdigit():
        return token
    tone = int(token[-1])
    word = token[:-1]
    if tone not in range(1, 5):
        return word
    position = next((word.index(v) for v in "ae" if v in word), None)
    if position is None and "ou" in word:
        position = word.index("o")
    if position is None:
        position = next((i for i in reversed(range(len(word))) if word[i] in "aeiouü"), None)
    if position is None:
        return word
    marks = {"a": "āáǎà", "e": "ēéěè", "i": "īíǐì", "o": "ōóǒò", "u": "ūúǔù", "ü": "ǖǘǚǜ"}
    return word[:position] + marks[word[position]][tone - 1] + word[position + 1:]


def normalized(reading):
    return re.sub(r"[\s’'·\-]", "", unicodedata.normalize("NFC", reading.lower()))


lookup = collections.defaultdict(set)
for line in data.splitlines():
    match = re.match(r"\S+ (\S+) \[([^]]+)\] /", line)
    if match:
        lookup[match[1]].add(normalized("".join(accented(token) for token in match[2].split())))

counts = collections.Counter()
for dictionary in json.loads((root / "android/app/src/main/assets/hsk_seed.json").read_text(encoding="utf-8")):
    if dictionary["name"] not in {"HSK-5", "HSK-6"}:
        continue
    for card in dictionary["cards"]:
        word = re.sub(r"\d+$", "", card["hanzi"])
        actual = normalized(card["pinyin"].split("/", 1)[0])
        if word not in lookup:
            counts["absent"] += 1
        elif actual in lookup[word]:
            counts["matched"] += 1
        else:
            counts["different"] += 1
            print(dictionary["name"], card["hanzi"], card["pinyin"], "vs", ",".join(sorted(lookup[word])), "|", card["translation"])
print(json.dumps(dict(counts)))
