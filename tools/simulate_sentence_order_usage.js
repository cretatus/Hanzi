/*
 * Reproducible long-term test-user scenario for sentence-order coverage.
 * It mirrors the production selection rules without requiring audio/TTS:
 * audio exercise types remain ordinary placeholder choices, while contextual
 * exercises use the production 25% gate and least-presented phrase rule.
 */
const fs = require('fs');
const path = require('path');

const root = path.resolve(__dirname, '..');
const assets = path.join(root, 'android', 'app', 'src', 'main', 'assets');
const outputPath = path.join(root, 'android', 'phrase-corpus', 'sentence_order_usage_simulation_report.md');
const HOUR = 60 * 60 * 1000;
const DAY = 24 * HOUR;
const ANSWERS_PER_SESSION = 105; // 17.5 minutes at the simulator's 10 seconds/answer.
const RANDOM_SEED = 20260825;

class Random {
  constructor(seed) { this.state = seed >>> 0; }
  next() { this.state = (1664525 * this.state + 1013904223) >>> 0; return this.state / 0x100000000; }
  int(max) { return Math.floor(this.next() * max); }
  pick(values) { return values[this.int(values.length)]; }
  shuffle(values) {
    const result = values.slice();
    for (let index = result.length - 1; index > 0; index--) {
      const other = this.int(index + 1); [result[index], result[other]] = [result[other], result[index]];
    }
    return result;
  }
}

const chineseKey = value => [...value].filter(char => char >= '\u3400' && char <= '\u9fff').join('');
const normalizedPinyin = value => value.normalize('NFC').trim().toLowerCase().replace(/\s+/g, '');
const cardKey = (hanzi, pinyin) => `${hanzi.trim().replace(/\d+$/, '')}\u0000${normalizedPinyin(pinyin)}`;
const hskFiles = [
  ['hsk1_phrases_seed.json', 1], ['hsk1_context_pack_01.json', 1], ['hsk1_source_phrases.json', 1],
  ['hsk2_source_phrases.json', 2], ['hsk3_source_phrases.json', 3],
  ['hsk_phrases_seed.json', null], ['hsk_context_exercises_seed.json', null], ['hsk3_context_pack_01.json', null],
];

const sets = JSON.parse(fs.readFileSync(path.join(assets, 'hsk_seed.json'), 'utf8'));
const cards = [];
const cardsByKey = new Map();
let nextCardId = 1;
for (const set of sets.filter(set => /^HSK-[1-3]$/.test(set.name))) {
  const level = Number(set.name.slice(4));
  for (const card of set.cards) {
    const item = { id: nextCardId++, level, hanzi: card.hanzi.replace(/\d+$/, ''), pinyin: card.pinyin };
    cards.push(item);
    const key = cardKey(card.hanzi, card.pinyin);
    if (!cardsByKey.has(key)) cardsByKey.set(key, []);
    cardsByKey.get(key).push(item);
  }
}

const phrases = [];
let nextPhraseId = 1;
for (const [fileName, defaultLevel] of hskFiles) {
  const parsed = JSON.parse(fs.readFileSync(path.join(assets, fileName), 'utf8'));
  for (const raw of parsed.phrases || []) {
    const level = Number(raw.hskLevel || defaultLevel || 0);
    if (level < 1 || level > 3 || !raw.content || !raw.cardKeys) continue;
    const linked = new Set();
    for (const reference of raw.cardKeys) {
      for (const card of cardsByKey.get(cardKey(reference.hanzi, reference.pinyin)) || []) {
        if (card.level <= level) linked.add(card.id);
      }
    }
    if (!linked.size) continue;
    phrases.push({
      id: nextPhraseId++, level, textKey: raw.textKey, number: raw.number,
      content: raw.content, linked: [...linked], exerciseTypes: new Set(raw.exerciseTypes || []),
      words: [...new Set(raw.cardKeys.map(reference => reference.hanzi.trim().replace(/\d+$/, '')))],
      cardExerciseData: raw.cardExerciseData || {}, exerciseData: raw.exerciseData || {},
    });
  }
}

const phrasesByCard = new Map(cards.map(card => [card.id, []]));
for (const phrase of phrases) for (const id of phrase.linked) phrasesByCard.get(id)?.push(phrase);
const phrasesForLevel = level => phrases.filter(phrase => phrase.level === level && phrase.linked.some(id => cards[id - 1].level === level));
const allWordsByFirstCharacter = new Map();
for (const word of new Set(cards.map(card => card.hanzi))) {
  const first = word[0];
  if (!allWordsByFirstCharacter.has(first)) allWordsByFirstCharacter.set(first, []);
  allWordsByFirstCharacter.get(first).push(word);
}
for (const words of allWordsByFirstCharacter.values()) words.sort((a, b) => b.length - a.length);

function hasExercise(phrase, card, type) {
  if (type === 'SENTENCE_ORDER') return true;
  if (!phrase.exerciseTypes.has(type)) return false;
  const specific = phrase.cardExerciseData[cardKey(card.hanzi, card.pinyin)];
  return Boolean((specific && specific[type]) || phrase.exerciseData[type]);
}

function toneExercisePossible(pinyin) {
  const syllables = pinyin.normalize('NFC').trim().split(/\s+/).filter(Boolean);
  return syllables.some(syllable => /[āáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜ]/u.test(syllable));
}

const normalTypes = ['HANZI_TO_TRANSLATION', 'HANZI_TO_PINYIN', 'HANZI_TO_TONES', 'TRANSLATION_TO_HANZI',
  'PINYIN_TO_HANZI', 'PINYIN_TO_TRANSLATION', 'TRANSLATION_TO_PINYIN', 'AUDIO_TO_HANZI', 'AUDIO_TO_TRANSLATION'];
const contextTypes = ['SENTENCE_GAP', 'SENTENCE_ORDER', 'SENTENCE_MATCH', 'MINI_TEXT', 'COLLOCATION', 'CONFUSABLE_WORDS', 'SENTENCE_ERROR'];
const confusable = new Set(['想', '会', '能', '可以', '要', '再', '又', '也', '都', '还']);

const state = new Map(cards.map(card => [card.id, {
  card, status: 'NEW', repeatLevel: 0, cycleCorrect: 0, cycleErrors: 0, interval: 0,
  nextReviewAt: 0, successfulReviewCycles: 0, totalPresentations: 0, enqueuedAt: 0, learningOrigin: 'NONE',
}]));
const knowledge = new Map(cards.map(card => [card.id, .22]));
const random = new Random(RANDOM_SEED);
const phrasePresentations = new Map();
const shownPhraseIds = new Set();
const milestones = new Map();
let previousCardId = null;
let previousExercise = null;
let now = 0;
let answers = 0;
let contextAnswers = 0;
let sentenceOrderAnswers = 0;
let knownRevision = 0;
const knownHanziCache = new Map();

function currentLevel() {
  for (const level of [1, 2, 3]) {
    if (cards.filter(card => card.level === level).some(card => state.get(card.id).successfulReviewCycles === 0)) return level;
  }
  return 3;
}
function known(card, level) { return card.level < level || state.get(card.id).status !== 'NEW' || state.get(card.id).totalPresentations > 0; }
function knownHanziFor(level) {
  const cached = knownHanziCache.get(level);
  if (cached?.revision === knownRevision) return cached.hanzi;
  const hanzi = new Set(cards.filter(card => known(card, level)).map(card => card.hanzi));
  knownHanziCache.set(level, { revision: knownRevision, hanzi });
  return hanzi;
}
function phraseReadable(phrase, knownHanzi) {
  // Exact production rule from phraseWords(), using a first-character index
  // rather than scanning every HSK word at every character.
  const text = chineseKey(phrase.content);
  for (let index = 0; index < text.length;) {
    const word = (allWordsByFirstCharacter.get(text[index]) || [])
      .find(candidate => knownHanzi.has(candidate) && text.startsWith(candidate, index));
    if (!word) return false;
    index += word.length;
  }
  return true;
}
function contextAvailable(card, level) {
  const readable = (phrasesByCard.get(card.id) || []).filter(phrase => phraseReadable(phrase, knownHanziFor(level)));
  return { readable, types: contextTypes.filter(type => {
    const linked = readable.filter(phrase => hasExercise(phrase, card, type));
    if (!linked.length) return false;
    return type !== 'CONFUSABLE_WORDS' || linked.length > 0 || confusable.has(card.hanzi);
  }) };
}
function selectPhrase(readable) {
  const candidates = readable.slice();
  candidates.sort((a, b) => (phrasePresentations.get(a.id) || 0) - (phrasePresentations.get(b.id) || 0) ||
    a.textKey.localeCompare(b.textKey) || a.number - b.number);
  return candidates[0];
}
function startCycle(item) {
  if (item.status === 'NEW' || item.status === 'REVIEW_WAITING') {
    const origin = item.status === 'NEW' ? 'NEW' : 'REVIEW';
    if (origin === 'NEW') knownRevision++;
    item.status = 'LEARNING'; item.cycleCorrect = 0; item.cycleErrors = 0;
    item.learningOrigin = origin;
  }
}
function buildStack(level) {
  const active = [...state.values()].filter(item => item.status === 'LEARNING').sort((a, b) => a.card.id - b.card.id).slice(0, 20);
  const used = new Set(active.map(item => item.card.id));
  const newCards = [...state.values()].filter(item => item.status === 'NEW' && item.card.level <= level)
    .sort((a, b) => a.card.level - b.card.level || a.card.id - b.card.id);
  const reviews = [...state.values()].filter(item => item.status === 'REVIEW_WAITING' && item.nextReviewAt <= now)
    .sort((a, b) => a.repeatLevel - b.repeatLevel || a.enqueuedAt - b.enqueuedAt || a.card.id - b.card.id);
  const take = (source, limit) => { for (const item of source) { if (active.length >= limit || active.length >= 20) break; if (!used.has(item.card.id)) { startCycle(item); active.push(item); used.add(item.card.id); } } };
  const activeNew = active.filter(item => item.learningOrigin === 'NEW').length;
  const activeReviews = active.filter(item => item.learningOrigin === 'REVIEW').length;
  take(newCards, active.length + Math.max(0, 10 - activeNew));
  take(reviews, active.length + Math.max(0, 10 - activeReviews));
  take(newCards, 20); take(reviews, 20);
  return active;
}
function answerCard(item, correct) {
  item.totalPresentations++;
  if (correct) { item.cycleCorrect++; } else { item.cycleCorrect = 0; item.cycleErrors++; }
  if (item.cycleCorrect < 5) return;
  const firstCycle = item.interval === 0 && item.successfulReviewCycles === 0;
  const errorFree = item.cycleErrors === 0;
  item.repeatLevel = errorFree ? (firstCycle ? 1 : Math.min(item.repeatLevel + 1, 5)) : 1;
  item.interval = firstCycle ? DAY : (errorFree ? item.interval * 2 : Math.max(DAY, Math.floor(item.interval / (2 ** item.cycleErrors))));
  item.successfulReviewCycles += errorFree ? 1 : 0;
  item.status = 'REVIEW_WAITING'; item.nextReviewAt = now + item.interval; item.enqueuedAt = now;
  item.cycleCorrect = 0; item.cycleErrors = 0; item.learningOrigin = 'NONE';
}
function captureMilestones(day, session) {
  const criteria = [
    ['HSK-1 25%', 1, .25], ['HSK-1 50%', 1, .50], ['HSK-1 75%', 1, .75], ['HSK-1 100%', 1, 1],
    ['HSK-2 50%', 2, .50], ['HSK-2 100%', 2, 1],
    ['HSK-3 25%', 3, .25], ['HSK-3 50%', 3, .50], ['HSK-3 75%', 3, .75], ['HSK-3 100%', 3, 1],
  ];
  for (const [label, level, fraction] of criteria) {
    if (milestones.has(label)) continue;
    const levelCards = cards.filter(card => card.level === level);
    const introduced = levelCards.filter(card => state.get(card.id).status !== 'NEW' || state.get(card.id).totalPresentations > 0).length;
    if (introduced / levelCards.length >= fraction) {
      const summary = targetLevel => {
        const all = phrasesForLevel(targetLevel); const shown = all.filter(phrase => shownPhraseIds.has(phrase.id));
        return { shown: shown.length, total: all.length, unseen: all.length - shown.length };
      };
      milestones.set(label, { label, level, fraction, day: day + 1, session, answers, current: summary(level), previous: level > 1 ? summary(level - 1) : null });
    }
  }
}

for (let day = 0; day < 1500 && !milestones.has('HSK-3 100%'); day++) {
  for (const [session, time] of [[1, 8 * HOUR], [2, 20 * HOUR]]) {
    now = day * DAY + time;
    for (let index = 0; index < ANSWERS_PER_SESSION; index++) {
      const level = currentLevel();
      const stack = buildStack(level);
      if (!stack.length) break;
      const round = random.shuffle(stack.map(item => item.card.id));
      const cardId = round.find(id => id !== previousCardId) || round[0];
      const item = state.get(cardId); const card = item.card;
      const contexts = contextAvailable(card, level);
      let candidates = normalTypes.filter(type => type !== 'HANZI_TO_TONES' || toneExercisePossible(card.pinyin));
      candidates = candidates.filter(type => type !== previousExercise);
      if (!candidates.length) candidates = normalTypes;
      let exercise;
      if (contexts.types.length && random.int(4) === 0) { exercise = random.pick(contexts.types); contextAnswers++; }
      else exercise = random.pick(candidates);
      if (exercise === 'SENTENCE_ORDER') {
        const phrase = selectPhrase(contexts.readable);
        phrasePresentations.set(phrase.id, (phrasePresentations.get(phrase.id) || 0) + 1);
        shownPhraseIds.add(phrase.id); sentenceOrderAnswers++;
      }
      const probability = knowledge.get(cardId);
      const correct = random.next() < probability;
      knowledge.set(cardId, Math.min(.94, probability + (correct ? .11 : .04)));
      answerCard(item, correct);
      previousCardId = cardId; previousExercise = exercise; answers++; now += 10_000;
      captureMilestones(day, session);
    }
  }
}

function pct(value, total) { return total ? `${(value * 100 / total).toFixed(1)}%` : '—'; }
const rows = [...milestones.values()];
const cycleDiagnostics = [1, 2, 3].map(level => ({
  level,
  introduced: cards.filter(card => card.level === level && state.get(card.id).status !== 'NEW').length,
  withoutSuccessfulCycle: cards.filter(card => card.level === level && state.get(card.id).successfulReviewCycles === 0).length,
}));
const lines = [
  '# Симуляция использования «Собери предложение»', '',
  `Сценарий: 2 сессии в день по ${ANSWERS_PER_SESSION} ответов (≈17,5 минуты каждая), seed ${RANDOM_SEED}.`,
  'Аудиоупражнения заменены нейтральными заглушками, но остаются в наборе вариантов, поэтому не искажают вероятность контекстных упражнений.',
  '«Выучено» означает, что карточка хотя бы раз вошла в активный стек — тот же критерий доступности слов для фраз в приложении.',
  'В таблице считаются уникальные фразы, показанные хотя бы один раз; процент — от числа фраз, связанных с карточками соответствующего HSK.', '',
  `Всего ответов до HSK-3 100%: ${answers}; контекстных: ${contextAnswers}; «Собери предложение»: ${sentenceOrderAnswers}.`, '',
  '| Этап | День / сессия | Фразы текущего HSK | Фразы предыдущего HSK | Не показаны в текущем HSK |',
  '|---|---:|---:|---:|---:|',
];
for (const row of rows) {
  const current = `${row.current.shown} / ${row.current.total} (${pct(row.current.shown, row.current.total)})`;
  const previous = row.previous ? `${row.previous.shown} / ${row.previous.total} (${pct(row.previous.shown, row.previous.total)})` : '—';
  const unseen = `${row.current.unseen} / ${row.current.total} (${pct(row.current.unseen, row.current.total)})`;
  lines.push(`| ${row.label} | ${row.day} / ${row.session} | ${current} | ${previous} | ${unseen} |`);
}
lines.push('', `Техническая диагностика завершения: ${cycleDiagnostics.map(item =>
  `HSK-${item.level}: введено ${item.introduced}, без успешного цикла ${item.withoutSuccessfulCycle}`).join('; ')}.`);
fs.writeFileSync(outputPath, `${lines.join('\n')}\n`, 'utf8');
console.log(lines.join('\n'));
