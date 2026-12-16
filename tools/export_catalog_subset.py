"""Export N catalogue cards and phrases linked through cardKeys; standard library only."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import unicodedata

DEFAULT_SOURCE = Path(__file__).resolve().parents[1] / 'android/app/src/main/assets/system_catalog.json'


def word_key(card):
    """Same spelling/reading normalization as the Android phrase linker."""
    hanzi = re.sub(r'\d+$', '', card['hanzi'].strip())
    pinyin = re.sub(r'\s+', '', unicodedata.normalize('NFC', card['pinyin']).lower())
    return hanzi, pinyin


def extract(catalog, count, offset=0, set_names=None):
    if count <= 0 or offset < 0:
        raise ValueError('count must be positive; offset must be non-negative')
    names = set(set_names or [])
    available_names = {s['name'] for s in catalog['sets']}
    if names - available_names:
        raise ValueError('Unknown dictionaries: ' + ', '.join(sorted(names - available_names)))
    candidates = [(si, ci, card) for si, s in enumerate(catalog['sets'])
                  if not names or s['name'] in names for ci, card in enumerate(s['cards'])]
    if offset >= len(candidates):
        raise ValueError(f'offset {offset} is outside the selection ({len(candidates)} cards)')
    selected = candidates[offset:offset + count]
    keys = {word_key(card) for _, _, card in selected}
    result_sets = []
    card_map = []
    for si, source_set in enumerate(catalog['sets']):
        group = [(ci, card) for set_index, ci, card in selected if set_index == si]
        if not group:
            continue
        export_si = len(result_sets)
        result_sets.append({**source_set, 'cards': [card for _, card in group]})
        for export_ci, (ci, card) in enumerate(group):
            card_map.append({'setName': source_set['name'], 'exportSetIndex': export_si,
                             'exportCardIndex': export_ci, 'sourceSetIndex': si,
                             'sourceCardIndex': ci, 'hanzi': card['hanzi'], 'pinyin': card['pinyin']})
    phrases = []
    phrase_map = []
    for index, phrase in enumerate(catalog['phrases']):
        if any(word_key(key) in keys for key in phrase.get('cardKeys', [])):
            phrase_map.append({'exportPhraseIndex': len(phrases), 'sourcePhraseIndex': index,
                               'hskLevel': phrase['hskLevel'], 'textKey': phrase['textKey'],
                               'number': phrase['number']})
            phrases.append(phrase)
    return ({'version': catalog['version'], 'sets': result_sets, 'phrases': phrases},
            {'cards': card_map, 'phrases': phrase_map}, len(candidates))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--count', '-n', type=int, required=True, help='Number of card records to export')
    parser.add_argument('--offset', type=int, default=0, help='Skip this many cards in the filtered selection (zero-based)')
    parser.add_argument('--set', dest='set_names', action='append', help='Dictionary name; repeat to select several')
    parser.add_argument('--input', type=Path, default=DEFAULT_SOURCE, help='Source system_catalog.json')
    parser.add_argument('--output', '-o', type=Path, required=True, help='Output JSON; existing files are never overwritten')
    args = parser.parse_args()
    try:
        raw = args.input.read_bytes()
        catalog = json.loads(raw.decode('utf-8-sig'))
        result, mapping, available = extract(catalog, args.count, args.offset, args.set_names)
        index_path = args.output.with_name(args.output.stem + '.index.json')
        if args.output.resolve() == args.input.resolve() or index_path.resolve() == args.input.resolve():
            raise ValueError('Output must not replace the source catalogue')
        for path in (args.output, index_path):
            if path.exists():
                raise FileExistsError(f'File already exists: {path}')
        mapping = {'format': 'hanzi-catalog-subset-index', 'formatVersion': 1,
                   'sourceFile': args.input.name, 'sourceCatalogVersion': catalog['version'],
                   'sourceSha256': hashlib.sha256(raw).hexdigest(), 'exportFile': args.output.name,
                   'offset': args.offset, 'requestedCount': args.count, **mapping}
        args.output.parent.mkdir(parents=True, exist_ok=True)
        for path, content in ((args.output, result), (index_path, mapping)):
            with path.open('x', encoding='utf-8', newline='\n') as stream:
                json.dump(content, stream, ensure_ascii=False, indent=2)
                stream.write('\n')
        actual = sum(len(s['cards']) for s in result['sets'])
        print(f'Exported {actual} cards and {len(result["phrases"])} linked phrases.')
        print(f'Catalogue: {args.output}\nSource index map: {index_path}')
        if actual < args.count:
            print(f'End of selection: only {available - args.offset} cards remained.')
    except (OSError, ValueError, KeyError, TypeError) as error:
        parser.exit(2, f'Error: {error}\n')


if __name__ == '__main__':
    main()
