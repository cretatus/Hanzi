"""Build the offline 'General Chinese' seed from open dictionary and frequency data.

Inputs are intentionally not committed: the script consumes the official source
archives downloaded by the maintainer.  The produced JSON is the compact runtime
asset used by the Android application.
"""

from __future__ import annotations

import argparse
import csv
import io
import json
import re
import tarfile
import unicodedata
import xml.etree.ElementTree as etree
import zipfile
from pathlib import Path


TEI = "{http://www.tei-c.org/ns/1.0}"
CHINESE_WORD = re.compile(r"^[\u3400-\u9fff]+$")
PINYIN_VOWELS = "aeiouü"
TONE_MARKS = {
    "a": "āáǎà", "e": "ēéěè", "i": "īíǐì", "o": "ōóǒò", "u": "ūúǔù", "ü": "ǖǘǚǜ",
}
POS_NAMES = {
    "n": "существительное", "v": "глагол", "a": "прилагательное", "d": "наречие",
    "r": "местоимение", "p": "предлог", "c": "союз", "u": "служебное слово",
    "y": "частица", "m": "числительное", "q": "счётное слово", "t": "слово времени",
    "f": "слово места", "s": "слово направления", "nz": "собственное имя",
}


def read_opencc_mapping(source_dir: Path) -> tuple[dict[str, str], dict[str, str]]:
    chars: dict[str, str] = {}
    for line in (source_dir / "TSCharacters.txt").read_text(encoding="utf-8").splitlines():
        if line and not line.startswith("#"):
            traditional, simplified = line.split("\t", 1)
            chars[traditional] = simplified.split(" ")[0]
    phrases: dict[str, str] = {}
    for line in (source_dir / "TSPhrases.txt").read_text(encoding="utf-8").splitlines():
        if line and not line.startswith("#"):
            traditional, simplified = line.split("\t", 1)
            # The app dictionary accepts ordinary words up to six characters.
            # Longer OpenCC phrases cannot influence this compact vocabulary and
            # make the conversion unnecessarily expensive.
            if len(traditional) <= 8:
                phrases[traditional] = simplified.split(" ")[0]
    return chars, phrases


def to_simplified(value: str, char_map: dict[str, str], phrase_map: dict[str, str], max_phrase_length: int) -> str:
    # The phrase table has priority over independent character conversion.
    result: list[str] = []
    index = 0
    while index < len(value):
        replacement = None
        for length in range(min(max_phrase_length, len(value) - index), 1, -1):
            replacement = phrase_map.get(value[index:index + length])
            if replacement:
                index += length
                result.append(replacement)
                break
        if replacement is None:
            result.append(char_map.get(value[index], value[index]))
            index += 1
    return "".join(result)


def pinyin_with_marks(raw: str) -> str:
    rendered: list[str] = []
    # SUBTLEX lists alternate readings after a slash (e.g. ``de5/di2/di4``).
    # For a frequency entry we retain the primary reading of each syllable,
    # rather than accidentally turning the alternatives into separate
    # syllables of one word.
    for readings in raw.split():
        syllable = readings.split("/", 1)[0]
        match = re.fullmatch(r"([a-zü:]+)([0-5])", syllable.lower())
        if not match:
            continue
        letters, tone = match.groups()
        letters = letters.replace("u:", "ü")
        tone_number = int(tone)
        if tone_number == 5:
            rendered.append(letters)
            continue
        target = next((vowel for vowel in "ae" if vowel in letters), None)
        if target is None:
            if "ou" in letters:
                target = "o"
            else:
                target = next((char for char in reversed(letters) if char in PINYIN_VOWELS), None)
        if target is None:
            rendered.append(letters)
        else:
            rendered.append(letters.replace(target, TONE_MARKS[target][tone_number - 1], 1))
    return " ".join(rendered)


def clean_translation(value: str) -> str:
    value = re.sub(r"\[\[([^\]|]+)(?:\|[^\]]+)?]]", r"\1", value)
    value = re.sub(r"\s+", " ", value).strip(" ;,.")
    return unicodedata.normalize("NFC", value)


def read_russian_definitions(
    source_dir: Path,
    wanted_words: set[str],
    char_map: dict[str, str],
    phrase_map: dict[str, str],
) -> dict[str, str]:
    archive = source_dir / "freedict-zho-rus.src.tar.xz"
    definitions: dict[str, str] = {}
    max_phrase_length = max(map(len, phrase_map))
    with tarfile.open(archive) as tar:
        source = tar.extractfile("zho-rus/zho-rus.tei")
        for _, entry in etree.iterparse(source, events=("end",)):
            if entry.tag != f"{TEI}entry":
                continue
            word = entry.findtext(f"{TEI}form/{TEI}orth", default="").strip()
            # WikDict uses suffixes such as "/перевод" to separate
            # homonymous article titles.  They are not a part of the Chinese
            # spelling and must not prevent matching the frequency list.
            word = word.split("/", 1)[0]
            simplified = to_simplified(word, char_map, phrase_map, max_phrase_length)
            if simplified in wanted_words:
                quotes = [quote.text or "" for quote in entry.findall(f".//{TEI}cit[@type='trans'][@{{http://www.w3.org/XML/1998/namespace}}lang='ru']/{TEI}quote")]
                translation = clean_translation("; ".join(quotes[:2]))
                if translation:
                    definitions.setdefault(simplified, translation)
            entry.clear()
    return definitions


def read_frequency_rows(source_dir: Path) -> list[dict[str, str]]:
    with zipfile.ZipFile(source_dir / "subtlexch.zip") as archive:
        name = archive.namelist()[0]
        return list(csv.DictReader(io.TextIOWrapper(archive.open(name), encoding="utf-8-sig"), delimiter="\t"))


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source-dir", type=Path, required=True)
    parser.add_argument("--hsk-seed", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--limit", type=int, default=8000)
    args = parser.parse_args()

    char_map, phrase_map = read_opencc_mapping(args.source_dir)
    hsk_data = json.loads(args.hsk_seed.read_text(encoding="utf-8"))
    hsk_words = {card["hanzi"] for group in hsk_data for card in group["cards"]}
    frequency_rows = read_frequency_rows(args.source_dir)
    wanted_words = {
        row["Word"].strip()
        for row in frequency_rows[:30000]
        if CHINESE_WORD.fullmatch(row["Word"].strip()) and row["Word"].strip() not in hsk_words
    }
    definitions = read_russian_definitions(args.source_dir, wanted_words, char_map, phrase_map)
    cards: list[dict[str, str]] = []
    used_words: set[str] = set(hsk_words)
    for row in frequency_rows:
        word = row["Word"].strip()
        if word in used_words or not CHINESE_WORD.fullmatch(word):
            continue
        translation = definitions.get(word)
        pinyin = pinyin_with_marks(row["Pinyin"])
        if not translation or not pinyin:
            continue
        pos_code = row["Dominant.PoS"].strip()
        cards.append({
            "hanzi": word,
            "pinyin": pinyin,
            "translation": translation,
            "partOfSpeech": POS_NAMES.get(pos_code, ""),
        })
        used_words.add(word)
        if len(cards) == args.limit:
            break

    payload = {
        "name": "Общий китайский",
        "description": f"{len(cards)} частотных слов современного китайского вне HSK · системный словарь",
        "cards": cards,
        "sources": [
            "FreeDict zho-rus 2025.11.23, CC BY-SA 3.0",
            "SUBTLEX-CH, Cai & Brysbaert (2010)",
            "OpenCC, Apache-2.0",
        ],
    }
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(payload, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(f"Generated {len(cards)} cards: {args.output}")


if __name__ == "__main__":
    main()
