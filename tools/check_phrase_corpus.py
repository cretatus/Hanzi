"""Offline checks for bundled phrases; no Android build or device access.

Run from the repository root:
    python tools/check_phrase_corpus.py
Optional --catalog selects a candidate before applying its patch. --baseline
also verifies that an additive content release preserves all previous data.
"""
import argparse
import collections
import functools
import gzip
import json
from pathlib import Path
import re
import sys
import unicodedata

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "android/app/src/main/assets"


def hanzi(text):
    return "".join(re.findall(r"[\u3400-\u9fff]", text))


def reading(text):
    text = unicodedata.normalize("NFD", text.lower().replace("v", "ü").replace("u:", "ü"))
    return "".join(c for c in text if c not in "\u0304\u0301\u030c\u0300" and (c.isalpha() or c == "\u0308"))


def identity(card):
    return hanzi(card["hanzi"]), reading(card["pinyin"])


def phrase_id(phrase):
    return phrase["hskLevel"], phrase["textKey"], phrase["number"]


def check(catalog, baseline=None):
    known = collections.defaultdict(list)
    targets = {}
    for group in catalog["sets"]:
        if not re.fullmatch(r"HSK-[1-6]", group["name"]):
            continue
        level = int(group["name"][-1])
        for card in group["cards"]:
            known[identity(card)].append(level)
            if level <= 3:
                targets[level, identity(card)] = card

    @functools.lru_cache(None)
    def wordset(level):
        return {word for (word, sound), levels in known.items() if min(levels) <= level}

    # Exactly the greedy longest-known-word rule used by PhraseVocabulary.words.
    @functools.lru_cache(None)
    def split(text, level):
        text = hanzi(text)
        result = []
        while text:
            match = next((text[:n] for n in range(len(text), 0, -1) if text[:n] in wordset(level)), None)
            if match is None:
                return None
            result.append(match)
            text = text[len(match):]
        return result

    def prepared(phrase, data):
        fragments = data.get("SENTENCE_ORDER", {}).get("orderingTokens", [])
        fragments = [t.split("|", 1)[-1] for t in fragments]
        if not fragments or "".join(fragments) != hanzi(phrase["content"]):
            return None
        result = []
        for fragment in fragments:
            words = split(fragment, phrase["hskLevel"])
            if words is None:
                return None
            result.extend(words)
        return result

    def usable(phrase, card, generic):
        target = hanzi(card["hanzi"])
        # Per-card boundaries take precedence, as in phraseAssemblyWordsForCard.
        for key, data in phrase.get("cardExerciseData", {}).items():
            if identity({"hanzi": key.split("\0")[0], "pinyin": key.split("\0")[-1]}) == identity(card):
                exact = prepared(phrase, data)
                if exact and target in exact:
                    return True
        if target in generic:
            return True
        text = hanzi(phrase["content"])
        level = phrase["hskLevel"]
        # wordsContaining first requires a valid full greedy segmentation.
        if split(text, level) is None:
            return False
        start = text.find(target)
        while start >= 0:
            if split(text[:start], level) is not None and split(text[start + len(target):], level) is not None:
                return True
            start = text.find(target, start + 1)
        return False

    parts = json.loads(gzip.decompress((ASSETS / "hanzi_components.json.gz").read_bytes()))
    char_sounds = {char: {reading(s) for s in entry.get("pinyin", [])} for char, entry in parts.items()}
    # The component resource intentionally lists only some common readings.
    # Add the contextual readings used here, rather than deriving them from
    # the phrase under test (which would make the alignment check circular).
    for char, sounds in {"便": ("pian",), "乐": ("yue",), "觉": ("jiao",),
                         "长": ("chang",), "行": ("hang",), "地": ("di",), "调": ("tiao",),
                         "会": ("kuai",), "着": ("zhao",), "似": ("si",), "著": ("zhu",),
                         "率": ("shuai",), "角": ("jue",), "差": ("chai",), "咳": ("ke",),
                         "仔": ("zai",), "弹": ("tan",), "模": ("mu",), "给": ("ji",),
                         "系": ("ji",), "重": ("chong",)}.items():
        char_sounds.setdefault(char, set()).update(sounds)
    char_sounds.setdefault("谁", set()).add("shei")
    char_sounds.setdefault("得", set()).add("dei")
    char_sounds.setdefault("儿", set()).add("r")

    def aligns(phrase):
        text, sound = hanzi(phrase["content"]), reading(phrase["pinyin"])

        @functools.lru_cache(None)
        def walk(i, offset):
            if i == len(text):
                return offset == len(sound)
            return any(value and sound.startswith(value, offset) and walk(i + 1, offset + len(value))
                       for value in char_sounds.get(text[i], ()))
        return walk(0, 0)

    ids = set()
    counts = collections.defaultdict(set)
    own = collections.defaultdict(set)
    witnesses = collections.defaultdict(list)
    new = [p for p in catalog["phrases"] if p["textKey"].startswith(("SUP_H", "NO7Z_"))]
    texts = set()
    alignment_errors = []
    for phrase in catalog["phrases"]:
        pid = phrase_id(phrase)
        assert pid not in ids, ("duplicate ID", pid)
        ids.add(pid)
        level, text = phrase["hskLevel"], hanzi(phrase["content"])
        generic = prepared(phrase, phrase.get("exerciseData", {})) or split(text, level)
        if phrase["textKey"].startswith(("SUP_H", "NO7Z_")):
            allowed = (4, 5, 6) if phrase["textKey"].startswith("NO7Z_") else (1, 2, 3)
            assert level in allowed, ("unexpected supplement level", level)
            assert text not in texts, ("duplicate supplement", text)
            assert generic and len(generic) >= 2, ("invalid boundaries", text)
            if not aligns(phrase):
                alignment_errors.append((phrase["textKey"], phrase["content"], phrase["pinyin"]))
            assert re.search(r"[А-Яа-яЁё]", phrase["translation"]), text
            assert phrase["exerciseTypes"] == ["SENTENCE_ORDER"], text
            data = phrase["exerciseData"]["SENTENCE_ORDER"]
            assert data["correct"] == text and data["question"] == phrase["translation"], text
            assert len({identity(c) for c in phrase["cardKeys"]}) == len(phrase["cardKeys"]), text
            assert all(identity(c) in known and min(known[identity(c)]) <= level for c in phrase["cardKeys"]), text
            assert set(generic) <= {hanzi(c["hanzi"]) for c in phrase["cardKeys"]}, text
            if phrase["textKey"].startswith("NO7Z_"):
                assert phrase["translationEn"] and "CC BY-SA 4.0" in phrase["construction"], text
                assert level == max(min(known[identity(c)]) for c in phrase["cardKeys"]), ("incorrect reassigned level", text)
        texts.add(text)
        if "SENTENCE_ORDER" not in phrase["exerciseTypes"] or not generic or len(generic) < 2:
            continue
        for card in phrase["cardKeys"]:
            if usable(phrase, card, generic):
                key = identity(card)
                if text not in counts[key]:
                    witnesses[key].append({"level": level, "textKey": phrase["textKey"], "content": phrase["content"]})
                counts[key].add(text)
                own[level, key].add(text)
    if alignment_errors:
        print(json.dumps({"pinyinAlignmentErrors": alignment_errors}, ensure_ascii=False, indent=2))
        raise AssertionError("Pinyin does not align with the character reference")
    if baseline:
        assert catalog["sets"] == baseline["sets"], "dictionary cards changed"
        assert catalog["phrases"][:len(baseline["phrases"])] == baseline["phrases"], "old phrases changed"
        assert catalog["version"] > baseline["version"]
        old_texts = {hanzi(p["content"]) for p in baseline["phrases"]}
        old_ids = {phrase_id(p) for p in baseline["phrases"]}
        assert all(hanzi(p["content"]) not in old_texts for p in catalog["phrases"] if phrase_id(p) not in old_ids), "new phrase duplicates the baseline"
    gaps = [(level, key[0], len(counts[key])) for level, key in targets if len(counts[key]) < 5]
    summary = {}
    for level in (1, 2, 3):
        keys = [key for lev, key in targets if lev == level]
        summary[f"HSK-{level}"] = {
            "uniqueCards": len(keys), "atLeastFive": sum(len(counts[k]) >= 5 for k in keys),
            "minimum": min(len(counts[k]) for k in keys),
            "ownDictionaryAtLeastFive": sum(len(own[level, k]) >= 5 for k in keys),
            "addedPhrases": sum(p["hskLevel"] == level for p in new),
        }
    return {"catalogVersion": catalog["version"], "totalPhrases": len(catalog["phrases"]), "newPhrases": len(new),
            "summary": summary, "gaps": gaps,
            "cards": [{"dictionary": f"HSK-{level}", "hanzi": key[0], "pinyin": card["pinyin"],
                       "phraseCount": len(counts[key]), "ownDictionaryCount": len(own[level, key]),
                       "examples": witnesses[key][:5]} for (level, key), card in targets.items()]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--catalog", type=Path, default=ASSETS / "system_catalog.json")
    parser.add_argument("--baseline", type=Path)
    parser.add_argument("--report", type=Path)
    args = parser.parse_args()
    catalog = json.loads(args.catalog.read_text(encoding="utf-8"))
    if args.catalog.resolve() == (ASSETS / "system_catalog.json").resolve():
        kotlin = (ROOT / "android/app/src/main/java/ru/kuzmin/hanzi/data/HanziDatabase.kt").read_text(encoding="utf-8")
        version = int(re.search(r"SYSTEM_CATALOG_VERSION\s*=\s*(\d+)", kotlin)[1])
        assert catalog["version"] == version, "Catalog and loader versions differ"
    baseline = json.loads(args.baseline.read_text(encoding="utf-8")) if args.baseline else None
    result = check(catalog, baseline)
    if args.report:
        args.report.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({key: value for key, value in result.items() if key != "cards"}, ensure_ascii=False, indent=2))
    assert not result["gaps"], "Not every HSK-1–3 card has five usable phrases"


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    main()
