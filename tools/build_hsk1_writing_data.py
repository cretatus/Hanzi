"""Extract stroke data for all Hanzi characters present in HSK-1 through HSK-6."""

from __future__ import annotations

import argparse
import json
from pathlib import Path


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--graphics", type=Path, required=True)
    parser.add_argument("--hsk", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()

    hsk_sets = json.loads(args.hsk.read_text(encoding="utf-8"))
    wanted = {
        character
        for card_set in hsk_sets
        for card in card_set["cards"]
        for character in card["hanzi"]
        if "\u3400" <= character <= "\u9fff"
    }
    characters: list[dict] = []
    for line in args.graphics.read_text(encoding="utf-8").splitlines():
        entry = json.loads(line)
        if entry["character"] in wanted:
            characters.append({
                "hanzi": entry["character"],
                "strokes": entry["strokes"],
                "medians": entry["medians"],
            })
    payload = {
        "source": "Make Me a Hanzi graphics.txt, Arphic Public License",
        "characters": sorted(characters, key=lambda item: item["hanzi"]),
    }
    args.output.write_text(json.dumps(payload, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(f"Extracted {len(characters)} of {len(wanted)} unique HSK-1…HSK-6 characters")


if __name__ == "__main__":
    main()
