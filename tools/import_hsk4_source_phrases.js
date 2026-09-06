const fs = require('fs');
const path = require('path');

const root = path.resolve(__dirname, '..');
const assets = path.join(root, 'android', 'app', 'src', 'main', 'assets');
const chineseKey = value => [...value].filter(char => char >= '\u3400' && char <= '\u9fff').join('');

const sets = JSON.parse(fs.readFileSync(path.join(assets, 'hsk_seed.json'), 'utf8'));
const cards = new Map();
for (const set of sets.filter(set => ['HSK-1', 'HSK-2', 'HSK-3', 'HSK-4'].includes(set.name))) {
  for (const card of set.cards) if (!cards.has(card.hanzi)) cards.set(card.hanzi, card);
}
const words = [...cards.keys()].sort((a, b) => b.length - a.length);

function splitCourseWords(content) {
  const text = chineseKey(content);
  if (!text) return null;
  const result = [];
  for (let position = 0; position < text.length;) {
    const word = words.find(candidate => text.startsWith(candidate, position));
    if (!word) return null;
    result.push(word);
    position += word.length;
  }
  return result;
}

const existing = new Set();
for (const name of fs.readdirSync(assets).filter(name => name.endsWith('.json') && name !== 'hsk4_source_phrases.json')) {
  try {
    const parsed = JSON.parse(fs.readFileSync(path.join(assets, name), 'utf8'));
    for (const phrase of parsed.phrases || []) if (phrase.content) existing.add(chineseKey(phrase.content));
  } catch (_) { /* Non-corpus JSON files are irrelevant here. */ }
}

const source = fs.readFileSync(path.join(root, 'HSK-4 фразы.txt'), 'utf8');
const records = [...source.matchAll(/^(\d+)\.\s*(.+?)\s*\r?\n\s*([^\r\n]+)\s*\r?\n\s*([^\r\n]+)/gms)];
const phrases = [];
for (const record of records) {
  const content = record[2].trim();
  const key = chineseKey(content);
  if (existing.has(key)) continue;
  const split = splitCourseWords(content);
  if (!split || split.length < 2) continue;
  phrases.push({
    textKey: `H4_SOURCE_${String(phrases.length + 1).padStart(3, '0')}`,
    number: 1,
    content,
    pinyin: record[3].trim(),
    translation: record[4].replace(/\s*\*\([^)]*\)\*\s*$/, '').trim(),
    construction: 'Дополнительная фраза HSK-4 из проверенного источника',
    cardKeys: split.map(hanzi => ({ hanzi, pinyin: cards.get(hanzi).pinyin })),
    exerciseTypes: ['SENTENCE_ORDER'],
  });
  existing.add(key);
}

fs.writeFileSync(path.join(assets, 'hsk4_source_phrases.json'), `${JSON.stringify({
  format: 'hanzi-hsk4-source-phrases', version: 1, source: 'HSK-4 фразы.txt', phrases,
}, null, 2)}\n`, 'utf8');
console.log(`RECORDS=${records.length} ADDED=${phrases.length} REJECTED=${records.length - phrases.length}`);
