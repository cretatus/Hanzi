"""Import licensed Make Me a Hanzi metadata; keep it separate from the word catalogue."""
import gzip
import hashlib
import json
from pathlib import Path
import sys

root = Path(__file__).resolve().parents[1]
source = Path(sys.argv[1])
rows = [json.loads(line) for line in (source / 'dictionary.txt').read_text(encoding='utf-8').splitlines() if line.strip()]
metadata = {r['character']: {k: r.get(k) for k in ('radical', 'decomposition', 'definition', 'pinyin')} for r in rows}
assets = root / 'android/app/src/main/assets'
payload = json.dumps(metadata, ensure_ascii=False, separators=(',', ':')).encode('utf-8')
(assets / 'hanzi_components.json.gz').write_bytes(gzip.compress(payload, mtime=0))
for name in ('COPYING', 'LGPL'):
    (assets / 'licenses' / ('Make-Me-a-Hanzi-' + name + '.txt')).write_bytes((source / name).read_bytes())
(assets / 'HANZI_COMPONENTS_SOURCES.txt').write_text(
    'Make Me a Hanzi dictionary.txt metadata: https://github.com/skishore/makemeahanzi\n'
    'Data licence: LGPL-3.0-or-later; see licenses/Make-Me-a-Hanzi-COPYING.txt and Make-Me-a-Hanzi-LGPL.txt.\n'
    'Transform: tools/build_hanzi_components.py retains character, radical, decomposition, definition and pinyin.\n'
    'No stroke graphics are included in this resource. Upstream dictionary SHA-256: ' +
    hashlib.sha256((source / 'dictionary.txt').read_bytes()).hexdigest() + '\n', encoding='utf-8')
print(len(metadata), 'characters; bytes', len(payload))
