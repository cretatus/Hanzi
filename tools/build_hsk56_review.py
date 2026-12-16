"""Validate reviewed glosses and prepare app data plus CSV exports as apply_patch."""
import csv
import argparse
import io
import json
from pathlib import Path
import re

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--target", choices=["asset", "original", "corrected", "changes"], required=True)
options = parser.parse_args()
assets = root / "android/app/src/main/assets"
source = (root / "android/app/src/main/java/ru/kuzmin/hanzi/data/HanziDatabase.kt").read_text(encoding="utf-8")
literal = r'"(?:[^"\\]|\\.)*"'
block = source.split("val SYSTEM_CARD_TRANSLATION_CORRECTIONS = mapOf(", 1)[1].split("\n        )", 1)[0]
legacy = {json.loads(k): json.loads(v) for k, v in re.findall(f"({literal})\\s+to\\s+({literal})", block)}
block = source.split("val SYSTEM_CARD_PINYIN_CORRECTIONS = mapOf(", 1)[1].split("\n        )", 1)[0]
readings = {json.loads(k): json.loads(v) for k, v in re.findall(f"({literal})\\s+to\\s+({literal})", block)}
curriculum = {(e["set"], e["hanzi"]): e["translation"] for e in json.loads((assets / "hsk_translations_seed.json").read_text(encoding="utf-8"))["translations"] if e["language"] == "ru"}
rows = []
for dictionary in json.loads((assets / "hsk_seed.json").read_text(encoding="utf-8")):
    if dictionary["name"] not in {"HSK-5", "HSK-6"}:
        continue
    for c in dictionary["cards"]:
        h = c["hanzi"]
        p = c["pinyin"].split("/", 1)[0].strip()
        key = h + "\0" + p
        rows.append({"set": dictionary["name"], "hanzi": h, "pinyin": readings.get(key, p), "translation": curriculum.get((dictionary["name"], h), legacy.get(key, c["translation"]))})

corrections = []
seen = set()
for line in (root / "tools/hsk56_review_glosses.txt").read_text(encoding="utf-8").splitlines():
    if not line.strip() or line.startswith("#"):
        continue
    key, translation = line.split("|", 1)
    assert key not in seen, f"Duplicate review key: {key}"
    seen.add(key)
    assert translation.strip() and not re.search(r"[\u3400-\u9fff]", translation), key
    word, _, reading = key.partition("/")
    matches = [r for r in rows if r["hanzi"] == word and (not reading or r["pinyin"] == reading)]
    assert matches, f"Unknown review key: {key}"
    assert len({r["pinyin"] for r in matches}) == 1, f"Specify a reading: {key}"
    for row in matches:
        if row["translation"] != translation:
            corrections.append({"set": row["set"], "hanzi": word, "pinyin": row["pinyin"], "translation": translation})

review = {"version": 1, "scope": ["HSK-5", "HSK-6"], "notes": "Reviewed Russian learning glosses. Match exact dictionary, word and reading; no word identities or legitimate readings are merged. Pinyin variants are checked separately, not blindly normalized.", "sources": ["https://www.mdbg.net/chinese/dictionary?page=cc-cedict", "https://dict.mini.moe.edu.tw/SearchIndex/word_detail?dictSearchField=%E8%99%95&wordID=D0001405", "https://pedia.cloud.edu.tw/Entry/Detail/?title=%E7%B3%BB", "https://dict.mini.moe.edu.tw/SearchIndex/word_detail?dictSearchField=%E6%95%A3&wordID=D0001705"], "corrections": corrections}
updates = {(r["set"], r["hanzi"], r["pinyin"]): r["translation"] for r in corrections}


def csv_text(data):
    output = io.StringIO(newline="")
    csv.writer(output, delimiter=";", lineterminator="\n").writerows(data)
    return output.getvalue()


original = [[r["hanzi"], r["pinyin"], r["translation"]] for r in rows]
corrected = [[r["hanzi"], r["pinyin"], updates.get((r["set"], r["hanzi"], r["pinyin"]), r["translation"])] for r in rows]
changes = [["Словарь", "Иероглифы", "Пиньинь", "Было", "Стало"]] + [[r["set"], r["hanzi"], r["pinyin"], r["translation"], new[2]] for r, old, new in zip(rows, original, corrected) if old != new]
assert len(rows) == 3400
assert len(changes) - 1 == len(corrections)
files = {
    "android/app/src/main/assets/hsk56_russian_review.json": json.dumps(review, ensure_ascii=False, indent=2) + "\n",
    "outputs/HSK-5_HSK-6_исходный.csv": csv_text(original),
    "outputs/HSK-5_HSK-6_исправлено.csv": csv_text(corrected),
    "outputs/HSK-5_HSK-6_изменения.csv": csv_text(changes),
}
patch = "*** Begin Patch\n"
for path, content in files.items():
    selected = dict(zip(["asset", "original", "corrected", "changes"], files))[options.target]
    if path != selected:
        continue
    target = root / path
    if target.exists():
        patch += "*** Update File: " + path + "\n@@\n"
        patch += "".join("-" + line + "\n" for line in target.read_text(encoding="utf-8").splitlines())
    else:
        patch += "*** Add File: " + path + "\n"
    patch += "".join("+" + line + "\n" for line in content.splitlines())
patch += "*** End Patch"
print(json.dumps({"patch": patch, "reviewed": len(rows), "changed": len(corrections), "counts": {s: sum(c["set"] == s for c in corrections) for s in review["scope"]}}, ensure_ascii=False))
