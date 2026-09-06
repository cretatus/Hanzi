"""Generate reviewable Chinese phrase candidates from tagged HSK cards.

The script intentionally does not write into the Android phrase database.
It creates candidates for linguistic review; only reviewed candidates should
be added to the bundled phrase corpus and enabled for exercises.
"""

from __future__ import annotations

import argparse
import csv
import hashlib
import random
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable


@dataclass(frozen=True)
class Template:
    category: str
    hanzi: str
    pinyin: str
    translation_ru: str
    translation_en: str


# A template is selected only when its category is explicitly assigned to the
# card. The templates deliberately use common vocabulary and remain short.
TEMPLATES: dict[str, list[Template]] = {
    "глагол": [
        Template("глагол", "他正在{word}。", "Tā zhèngzài {pinyin}.", "Он сейчас {translation}.", "He is {translation}."),
        Template("глагол", "我们一起{word}吧。", "Wǒmen yìqǐ {pinyin} ba.", "Давайте {translation} вместе.", "Let's {translation} together."),
    ],
    "предмет": [
        Template("предмет", "这是一个{word}。", "Zhè shì yí ge {pinyin}.", "Это {translation}.", "This is {translation}."),
        Template("предмет", "我需要这个{word}。", "Wǒ xūyào zhège {pinyin}.", "Мне нужен этот предмет: {translation}.", "I need this {translation}."),
    ],
    "место": [
        Template("место", "我们在{word}见面。", "Wǒmen zài {pinyin} jiànmiàn.", "Мы встретимся в месте: {translation}.", "We will meet at {translation}."),
        Template("место", "他今天去{word}。", "Tā jīntiān qù {pinyin}.", "Сегодня он идёт в: {translation}.", "Today he is going to {translation}."),
    ],
    "человек": [
        Template("человек", "他是一个{word}。", "Tā shì yí ge {pinyin}.", "Он — {translation}.", "He is {translation}."),
        Template("человек", "我认识这位{word}。", "Wǒ rènshi zhè wèi {pinyin}.", "Я знаю этого человека: {translation}.", "I know this {translation}."),
    ],
    "прилагательное": [
        Template("прилагательное", "这个东西很{word}。", "Zhège dōngxi hěn {pinyin}.", "Эта вещь {translation}.", "This thing is {translation}."),
        Template("прилагательное", "今天的天气很{word}。", "Jīntiān de tiānqì hěn {pinyin}.", "Сегодняшняя погода {translation}.", "Today's weather is {translation}."),
    ],
    "абстрактное понятие": [
        Template("абстрактное понятие", "我们来谈谈{word}。", "Wǒmen lái tántan {pinyin}.", "Давайте поговорим о: {translation}.", "Let's talk about {translation}."),
        Template("абстрактное понятие", "我想了解{word}。", "Wǒ xiǎng liǎojiě {pinyin}.", "Я хочу лучше понять: {translation}.", "I want to understand {translation} better."),
    ],
    "существительное": [
        Template("существительное", "这是{word}。", "Zhè shì {pinyin}.", "Это {translation}.", "This is {translation}."),
    ],
    "служебное слово": [
        Template("служебное слово", "请注意“{word}”在句子中的位置。", "Qǐng zhùyì “{pinyin}” zài jùzi zhōng de wèizhi.", "Обратите внимание на место «{word}» в предложении.", "Notice the position of “{word}” in a sentence."),
    ],
}

# For production candidates add the optional column "Генераторный класс" to
# the reviewed TSV and assign one of the keys above. Broad semantic tags alone
# are deliberately insufficient: for example, "предмет" does not tell us
# whether a noun can be counted with 一个 or placed on a table.

# Some labels are grammatical but are too broad for a natural template.
UNSUPPORTED_PARTS_OF_SPEECH = {
    "частица", "союз", "предлог", "счётное слово", "местоимение", "наречие", "числительное",
}


def split_labels(value: str) -> set[str]:
    return {part.strip() for part in value.split(";") if part.strip()}


def iter_rows(paths: Iterable[Path]) -> Iterable[dict[str, str]]:
    for path in paths:
        with path.open("r", encoding="utf-8", newline="") as source:
            yield from csv.DictReader(source, delimiter="\t")


def choose_templates(
    row: dict[str, str],
    allow_broad_drafts: bool,
    one_per_card: bool,
) -> tuple[list[Template], str | None]:
    if row["Уверенность"] != "высокая" and not one_per_card:
        return [], "разметка требует проверки"

    tags = split_labels(row["Признаки"])
    parts_of_speech = split_labels(row["Часть речи"])
    confirmed_category = row.get("Генераторный класс", "").strip()
    if confirmed_category:
        if confirmed_category not in TEMPLATES:
            return [], "неизвестный генераторный класс"
        categories = [confirmed_category]
    elif allow_broad_drafts:
        categories = [category for category in TEMPLATES if category in tags]
    else:
        return [], "не указан узкий генераторный класс"
    if not categories and one_per_card:
        if "глагол" in parts_of_speech:
            categories = ["глагол"]
        elif "прилагательное" in parts_of_speech:
            categories = ["прилагательное"]
        elif parts_of_speech & UNSUPPORTED_PARTS_OF_SPEECH:
            categories = ["служебное слово"]
        else:
            categories = ["существительное"]
    if not categories:
        if parts_of_speech & UNSUPPORTED_PARTS_OF_SPEECH:
            return [], "служебное слово: нужен специальный шаблон"
        return [], "нет подходящего семантического признака"

    # One category per generated pair keeps a phrase set internally coherent.
    category = sorted(categories)[0]
    templates = TEMPLATES[category]
    seed = hashlib.sha256(
        f"{row['Уровень']}\0{row['Иероглифы']}\0{row['Пиньинь']}\0{category}".encode("utf-8")
    ).digest()
    chooser = random.Random(seed)
    return (chooser.sample(templates, k=1) if one_per_card else chooser.sample(templates, k=min(2, len(templates)))), None


def render(template: Template, row: dict[str, str]) -> dict[str, str]:
    values = {
        "word": row["Иероглифы"],
        "pinyin": row["Пиньинь"],
        "translation": row["Перевод"],
    }
    return {
        "Фраза": template.hanzi.format(**values),
        "Пиньинь фразы": template.pinyin.format(**values),
        "Перевод фразы": template.translation_ru.format(**values),
        "Перевод фразы (EN)": template.translation_en.format(**values),
        "Шаблон": template.category,
    }


def generate(
    input_files: list[Path],
    candidates_file: Path,
    review_file: Path,
    allow_broad_drafts: bool,
    one_per_card: bool,
) -> None:
    candidate_fields = [
        "Уровень", "Иероглифы", "Пиньинь", "Перевод", "Часть речи", "Признаки", "Уверенность",
        "Фраза", "Пиньинь фразы", "Перевод фразы", "Перевод фразы (EN)", "Шаблон",
        "Статус",
    ]
    review_fields = ["Уровень", "Иероглифы", "Пиньинь", "Перевод", "Часть речи", "Признаки", "Уверенность", "Причина"]
    with candidates_file.open("w", encoding="utf-8", newline="") as candidates, review_file.open("w", encoding="utf-8", newline="") as review:
        candidate_writer = csv.DictWriter(candidates, fieldnames=candidate_fields, delimiter="\t")
        review_writer = csv.DictWriter(review, fieldnames=review_fields, delimiter="\t")
        candidate_writer.writeheader()
        review_writer.writeheader()
        for row in iter_rows(input_files):
            templates, reason = choose_templates(row, allow_broad_drafts, one_per_card)
            if reason:
                review_writer.writerow({**row, "Причина": reason})
                continue
            for template in templates:
                candidate_writer.writerow({
                    **row,
                    **render(template, row),
                    "Статус": "кандидат — требуется проверка носителем языка",
                })


def main() -> None:
    parser = argparse.ArgumentParser(description="Генерация кандидатов фраз по проверенной разметке карточек.")
    parser.add_argument("--input-dir", type=Path, default=Path("."), help="Папка с phrase_coverage_tags_HSK-*.tsv")
    parser.add_argument("--candidates", type=Path, default=Path("generated_phrase_candidates.tsv"))
    parser.add_argument("--review-queue", type=Path, default=Path("phrase_generation_review_queue.tsv"))
    parser.add_argument(
        "--allow-broad-drafts",
        action="store_true",
        help="Создавать черновики по широким признакам; они особенно нуждаются в проверке.",
    )
    parser.add_argument(
        "--one-per-card",
        action="store_true",
        help="Сформировать ровно один черновик для каждой карточки, включая строки с низкой уверенностью.",
    )
    args = parser.parse_args()
    input_files = sorted(args.input_dir.glob("phrase_coverage_tags_HSK-*.tsv"))
    if not input_files:
        raise SystemExit("Не найдены файлы phrase_coverage_tags_HSK-*.tsv")
    generate(input_files, args.candidates, args.review_queue, args.allow_broad_drafts, args.one_per_card)


if __name__ == "__main__":
    main()
