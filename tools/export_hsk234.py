"""Prepare an apply_patch export of the bundled HSK-2/3/4 cards (no user edits)."""
import csv
import argparse
import io
import json
from pathlib import Path

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--output", default="outputs/HSK-2_HSK-3_HSK-4.csv")
options = parser.parse_args()
assets = root / "android/app/src/main/assets"
catalog = json.loads((assets / "system_catalog.json").read_text(encoding="utf-8"))
buffer = io.StringIO(newline="")
writer = csv.writer(buffer, delimiter=";", lineterminator="\n")
counts = {}
changes = []
for dictionary in catalog["sets"]:
    name = dictionary["name"]
    if name not in {"HSK-2", "HSK-3", "HSK-4"}:
        continue
    counts[name] = len(dictionary["cards"])
    for card in dictionary["cards"]:
        hanzi = card["hanzi"]
        pinyin = card["pinyin"]
        meaning = card["translations"].get("ru", card["translation"])
        fields = [" ".join(field.split()) for field in (hanzi, pinyin, meaning)]
        assert all(fields), (name, card)
        writer.writerow(fields)

content = buffer.getvalue()
rows = list(csv.reader(io.StringIO(content), delimiter=";"))
assert len(rows) == sum(counts.values())
assert all(len(row) == 3 for row in rows)
assert len(content.splitlines()) == len(rows)
target = options.output
assert not (root / target).exists(), "Choose a new output path to preserve the previous export"
patch = "*** Begin Patch\n*** Add File: " + target + "\n"
patch += "".join("+" + line + "\n" for line in content.splitlines())
patch += "*** End Patch"
print(json.dumps({"patch": patch, "counts": counts, "rows": len(rows), "changed": len(changes)}, ensure_ascii=False))
