"""One-time mechanical consolidation from a clean, isolated v32 database.

Never use a user's hanzi.db: it contains personal edits and imported content.
The database is evidence, not a runtime dependency of the new catalogue.
"""
import json
import sqlite3
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
adb = r'C:\Users\vasiliy.kuzmin\AppData\Local\Android\Sdk\platform-tools\adb.exe'
data = subprocess.check_output([adb, '-s', 'R5CY51K0WCD', 'exec-out', 'run-as',
    'ru.kuzmin.hanzi.uitest', 'cat', 'cache/catalog-baseline/hanzi.db'])
assert data.startswith(b'SQLite format 3\0'), 'Missing clean database output'
baseline = ROOT / 'tmp/catalog-v32-baseline.db'
if baseline.exists() and baseline.read_bytes().startswith(b'SQLite format 3\0'):
    assert baseline.read_bytes() == data, 'Do not overwrite the original baseline'
else:
    baseline.write_bytes(data)
db = sqlite3.connect(':memory:')
db.deserialize(data)
db.row_factory = sqlite3.Row
assert db.execute('SELECT COUNT(*) FROM system_card_corrections').fetchone()[0] == 0
assert db.execute('SELECT COUNT(*) FROM training_answers').fetchone()[0] == 0
assert db.execute('SELECT COUNT(*) FROM card_sets WHERE is_read_only=0 AND name!=\'Extra\'').fetchone()[0] == 0
catalog = {'version': 33, 'sets': [], 'phrases': []}
for row in db.execute('SELECT * FROM card_sets WHERE is_read_only=1 ORDER BY id'):
    cards = []
    for c in db.execute('SELECT c.* FROM cards c JOIN card_set_entries e ON e.card_id=c.id WHERE e.set_id=? ORDER BY c.id', (row['id'],)):
        translations = dict(db.execute('SELECT language_code,translation FROM card_translations WHERE card_id=? ORDER BY language_code', (c['id'],)))
        cards.append({'hanzi': c['hanzi'], 'pinyin': c['pinyin'], 'translation': c['translation'],
                      'partOfSpeech': c['part_of_speech'], 'translations': translations})
    catalog['sets'].append({'name': row['name'], 'description': row['description'], 'cards': cards})
for p in db.execute('SELECT p.*,s.name set_name FROM dictionary_phrases p JOIN card_sets s ON s.id=p.set_id WHERE s.is_read_only=1 ORDER BY p.id'):
    item = {'hskLevel': int(p['set_name'].removeprefix('HSK-')), 'textKey': p['text_key'],
            'number': p['phrase_number'], 'content': p['content'], 'pinyin': p['pinyin'],
            'translation': p['translation'], 'construction': p['construction'],
            'exerciseTypes': [v for v in p['exercise_types'].split(',') if v],
            'exerciseData': json.loads(p['exercise_data'] or '{}'),
            'cardExerciseData': json.loads(p['card_exercise_data'] or '{}')}
    item['translationEn'] = db.execute("SELECT translation FROM phrase_translations WHERE phrase_id=? AND language_code='en'", (p['id'],)).fetchone()[0]
    item['cardKeys'] = [dict(c) for c in db.execute('SELECT c.hanzi,c.pinyin FROM dictionary_phrase_cards pc JOIN cards c ON c.id=pc.card_id WHERE pc.phrase_id=? ORDER BY pc.position', (p['id'],))]
    catalog['phrases'].append(item)
# One object per card/phrase: deterministic diffs without multi-megabyte single lines.
lines = ['{', '  "version": 33,', '  "sets": [']
for i, s in enumerate(catalog['sets']):
    lines.append('    {' + '"name": ' + json.dumps(s['name'], ensure_ascii=False) + ', "description": ' + json.dumps(s['description'], ensure_ascii=False) + ', "cards": [')
    lines += ['      ' + json.dumps(c, ensure_ascii=False, separators=(',', ':')) + (',' if j+1 < len(s['cards']) else '') for j, c in enumerate(s['cards'])]
    lines.append('    ]}' + (',' if i+1 < len(catalog['sets']) else ''))
lines += ['  ],', '  "phrases": [']
lines += ['    ' + json.dumps(p, ensure_ascii=False, separators=(',', ':')) + (',' if i+1 < len(catalog['phrases']) else '') for i, p in enumerate(catalog['phrases'])]
lines += ['  ]', '}']
target = ROOT / 'android/app/src/main/assets/system_catalog.json'
assert not target.exists(), 'The canonical catalogue is edited directly after consolidation'
target.write_text('\n'.join(lines) + '\n', encoding='utf-8')
print(json.dumps({'sets': {s['name']: len(s['cards']) for s in catalog['sets']}, 'phrases': len(catalog['phrases']), 'bytes': target.stat().st_size}, ensure_ascii=False))
