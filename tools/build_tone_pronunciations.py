"""Build verified tone playback examples from the bundled character and word catalogues."""
import gzip
import json
import re
import unicodedata
from functools import lru_cache
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[1] / "android/app/src/main/assets"
characters = json.load(gzip.open(ASSETS / "hanzi_components.json.gz", "rt", encoding="utf-8"))
catalog = json.loads((ASSETS / "system_catalog.json").read_text(encoding="utf-8"))
def normalize(value):
    return unicodedata.normalize("NFC", value.strip().lower()).replace("u:", "ü").replace("v", "ü")

def plain(value):
    return unicodedata.normalize("NFC", "".join(c for c in unicodedata.normalize("NFD", value)
        if c not in "\u0304\u0301\u030c\u0300"))

readings = {char: {normalize(r) for r in entry.get("pinyin", []) if r}
            for char, entry in characters.items()}
words = [(c["hanzi"], normalize(c["pinyin"])) for s in catalog["sets"] for c in s["cards"]]
for word, pinyin in words:
    if len(word) == 1 and re.fullmatch(r"[a-züāáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜ]+", pinyin):
        readings.setdefault(word, set()).add(pinyin)
bases = {char: {plain(r) for r in rs} for char, rs in readings.items()}
examples = {}
priority = {}
def add(reading, word, rank):
    if reading not in priority or rank < priority[reading]:
        examples[reading] = word
        priority[reading] = rank

# Prefer a common single-character reading, then an unambiguous other character.
common = {word for word, _ in words if len(word) == 1}
for char, rs in sorted(readings.items()):
    for reading in sorted(rs):
        if plain(reading) == reading and len(rs) > 1:
            continue  # prefer an actual neutral-tone context over an ambiguous isolated glyph
        add(reading, char, (0 if len(rs) == 1 and char in common else 1 if len(rs) == 1 else 3, 1, char))

def split(word, pinyin):
    if not re.fullmatch(r"[\u3400-\u9fff]+", word):
        return None
    segments = re.sub(r"[\s'’]+", "", pinyin)
    if not segments or any(c not in readings for c in word):
        return None
    @lru_cache(None)
    def visit(i, offset):
        if i == len(word):
            return [()] if offset == len(segments) else []
        results = []
        for end in range(offset+1, min(len(segments), offset+6)+1):
            part = segments[offset:end]
            if plain(part) not in bases[word[i]]:
                continue
            if part != plain(part) and part not in readings[word[i]]:
                continue
            for tail in visit(i+1, end):
                results.append((part,) + tail)
                if len(results) > 1:
                    return results
        return results
    result = visit(0,0)
    return result[0] if len(result) == 1 else None

# In a genuine word neutral tone is audible with its natural preceding syllable.
# Also prefer an unambiguous lexical context over a polyphonic isolated glyph.
for word, pinyin in words:
    if len(word) < 2:
        continue
    syllables = split(word, pinyin)
    if not syllables:
        continue
    for i, reading in enumerate(syllables):
        neutral = reading == plain(reading)
        if neutral and i == 0:
            continue
        add(reading, word, (2, len(word), word))

(ASSETS / "tone_pronunciations.json").write_text(
    json.dumps(examples, ensure_ascii=False, sort_keys=True, separators=(",", ":"))+"\n", encoding="utf-8")
print("Readings:", len(examples))
for reading in ("mēi", "méi", "měi", "mèi", "mei"):
    print(ascii(reading), ascii(examples.get(reading)))
