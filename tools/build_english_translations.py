"""Build offline Chinese → English translations for bundled system cards.

The input is the FreeDict English–Chinese TEI source archive.  Its English
headwords are inverted by their Chinese equivalents and then limited to the
words that are already present in the HSK and General Chinese assets.
"""

from __future__ import annotations

import argparse
import json
import re
import tarfile
import xml.etree.ElementTree as etree
from pathlib import Path


TEI = "{http://www.tei-c.org/ns/1.0}"
CHINESE_ONLY = re.compile(r"^[\u3400-\u9fff]+$")
CEDICT_ENTRY = re.compile(r"^\S+\s+(\S+)\s+\[[^]]*]\s+/(.+)/$")


def bundled_words(hsk_path: Path, general_path: Path) -> set[str]:
    hsk = json.loads(hsk_path.read_text(encoding="utf-8"))
    general = json.loads(general_path.read_text(encoding="utf-8"))
    return {
        card["hanzi"]
        for group in hsk
        for card in group["cards"]
    } | {card["hanzi"] for card in general["cards"]}


def build_mapping(source_archive: Path, wanted: set[str]) -> dict[str, str]:
    mapping: dict[str, str] = {}
    with tarfile.open(source_archive) as archive:
        source_name = next(name for name in archive.getnames() if name.endswith(".tei"))
        source = archive.extractfile(source_name)
        assert source is not None
        for _, entry in etree.iterparse(source, events=("end",)):
            if entry.tag != f"{TEI}entry":
                continue
            english = (entry.findtext(f"{TEI}form/{TEI}orth") or "").strip()
            if not english or len(english) > 80:
                entry.clear()
                continue
            for quote in entry.findall(f".//{TEI}cit[@type='trans'][@{{http://www.w3.org/XML/1998/namespace}}lang='zh']/{TEI}quote"):
                chinese = "".join(quote.itertext()).strip()
                if chinese in wanted and CHINESE_ONLY.fullmatch(chinese):
                    mapping.setdefault(chinese, english)
            entry.clear()
    return mapping


def read_cedict(source_path: Path, wanted: set[str]) -> dict[str, str]:
    """Read the verified Chinese → English direction from CC-CEDICT."""
    mapping: dict[str, str] = {}
    for line in source_path.read_text(encoding="utf-8").splitlines():
        if not line or line.startswith("#"):
            continue
        match = CEDICT_ENTRY.match(line)
        if not match:
            continue
        hanzi, definitions = match.groups()
        if hanzi not in wanted:
            continue
        choices = [clean_cedict_definition(item) for item in definitions.split("/")]
        choices = [item for item in choices if item]
        if choices:
            mapping.setdefault(hanzi, "; ".join(choices[:2]))
    return mapping


def clean_cedict_definition(value: str) -> str:
    """Keep the learner-facing English meaning, omitting dictionary markup."""
    value = re.sub(r"CL:[^;()]+", "", value)
    value = re.sub(r"\[[^]]*]", "", value)
    value = re.sub(r"[\u3400-\u9fff|]+", "", value)
    value = re.sub(r"\s+", " ", value)
    value = re.sub(r"\s+([,.;:)])", r"\1", value)
    value = re.sub(r"\(\s*\)", "", value)
    return value.strip(" ;,")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--hsk", type=Path, required=True)
    parser.add_argument("--general", type=Path, required=True)
    parser.add_argument("--cedict", type=Path)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()

    wanted = bundled_words(args.hsk, args.general)
    mapping = build_mapping(args.source, wanted)
    if args.cedict:
        # CC-CEDICT is in the desired Chinese → English direction, so it
        # takes precedence over the inverted FreeDict fallback.
        mapping.update(read_cedict(args.cedict, wanted))
    payload = {
        "language": "en",
        "source": "CC-CEDICT 2026, CC BY-SA 4.0; FreeDict eng-zho 2025.11.23, GPL-3.0-or-later",
        "translations": [
            {"hanzi": hanzi, "translation": translation}
            for hanzi, translation in sorted(mapping.items())
        ],
    }
    args.output.write_text(json.dumps(payload, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(f"Generated {len(mapping)} English translations: {args.output}")


if __name__ == "__main__":
    main()
