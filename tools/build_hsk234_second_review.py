"""Generate patches for the reviewed follow-up corrections, preserving earlier exports."""
import argparse
import csv
import io
import json
from pathlib import Path

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument('--target', choices=['asset', 'changes'], required=True)
options = parser.parse_args()
baseline = list(csv.reader((root / 'outputs/HSK-2_HSK-3_HSK-4_исправлено.csv').open(encoding='utf-8', newline=''), delimiter=';'))
seeds = json.loads((root / 'android/app/src/main/assets/hsk_seed.json').read_text(encoding='utf-8'))
owners = [(s['name'], c['hanzi'], c['pinyin'].split('/', 1)[0].strip()) for s in seeds if s['name'] in {'HSK-2', 'HSK-3', 'HSK-4'} for c in s['cards']]
assert len(baseline) == len(owners) == 1698
entries, changes, seen = [], [], set()
for line in (root / 'tools/hsk234_second_review_glosses.txt').read_text(encoding='utf-8').splitlines():
    word, translation = line.split('|', 1)
    assert word not in seen
    seen.add(word)
    matches = [(owner, row) for owner, row in zip(owners, baseline) if row[0] == word]
    assert len(matches) == 1, word
    (name, hanzi, _), (_, pinyin, old) = matches[0]
    assert old != translation
    entries.append(dict(set=name, hanzi=hanzi, pinyin=pinyin, translation=translation))
    changes.append([name, hanzi, pinyin, old, translation])
assert len(entries) == 95
review = dict(version=1, scope=['HSK-2', 'HSK-3', 'HSK-4'], notes='Second reviewed pass. Exact dictionary, hanzi and reading; preserve valid additional senses. No blanket casing or aspect rewrite.', sources=['https://www.mdbg.net/chinese/dictionary?page=cc-cedict', 'https://dict.revised.moe.edu.tw/dictView.jsp?ID=138376&la=1&powerMode=0'], corrections=entries)
if options.target == 'asset':
    path = 'android/app/src/main/assets/hsk234_russian_review2.json'
    content = json.dumps(review, ensure_ascii=False, indent=2) + '\n'
else:
    path = 'outputs/HSK-2_HSK-3_HSK-4_дополнительные_95_исправлений.csv'
    buffer = io.StringIO(newline='')
    csv.writer(buffer, delimiter=';', lineterminator='\n').writerows([['Словарь', 'Иероглифы', 'Пиньинь', 'Было', 'Стало']] + changes)
    content = buffer.getvalue()
assert not (root / path).exists(), 'Preserve existing artifacts'
patch = '*** Begin Patch\n*** Add File: ' + path + '\n' + ''.join('+' + s + '\n' for s in content.splitlines()) + '*** End Patch'
print(json.dumps(dict(patch=patch, counts={s: sum(e['set'] == s for e in entries) for s in review['scope']}), ensure_ascii=False))
