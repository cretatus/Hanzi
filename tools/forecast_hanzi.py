#!/usr/bin/env python3
"""Reproducible, privacy-preserving forecast from a local Hanzi progress export.

Run with Python 3 and a JDK: python tools/forecast_hanzi.py "hanzi-progress (20).json"
The engine uses the project's real CardScheduler; generated inputs stay in a temp dir.
"""
import argparse
import calendar
import collections
import csv
import datetime as dt
import html
import json
import math
import os
import re
import statistics
import subprocess
import tempfile
import unicodedata
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DAY = 86400000
MOSCOW = dt.timezone(dt.timedelta(hours=3))

def load_snapshot(path):
    if zipfile.is_zipfile(path):
        with zipfile.ZipFile(path) as archive:
            entries = [item for item in archive.infolist() if not item.is_dir() and
                item.filename.lower().endswith('.json') and not item.filename.startswith('__MACOSX/')]
            if len(entries) != 1: raise ValueError('ZIP must contain exactly one JSON backup')
            return json.loads(archive.read(entries[0]).decode('utf-8-sig'))
    with path.open(encoding='utf-8-sig') as source:
        return json.load(source)

def identity(card):
    hanzi = re.sub(r'(?<=[\u3400-\u9fff])\d+$', '', card['hanzi'].strip())
    reading = ''.join(c for c in card['pinyin'].lower().replace('u:', 'u').replace('v', 'u') if not c.isspace())
    reading = ''.join(c for c in unicodedata.normalize('NFD', reading) if c not in '\u0304\u0301\u030c\u0300012345')
    return hanzi, unicodedata.normalize('NFC', reading)

def date_ms(value):
    return dt.datetime.fromtimestamp(value / 1000, MOSCOW)

def plus_months(value, months):
    date = date_ms(value)
    offset = date.year * 12 + date.month - 1 + months
    year, month = divmod(offset, 12)
    day = min(date.day, calendar.monthrange(year, month + 1)[1])
    return int(date.replace(year=year, month=month + 1, day=day).timestamp() * 1000)

def output_tsv(path, rows):
    with path.open('w', encoding='utf-8', newline='') as stream:
        csv.writer(stream, delimiter='\t', lineterminator='\n').writerows(rows)

def locate_jar(root, directory, name):
    matches = sorted((root / directory).rglob(name))
    if not matches:
        raise RuntimeError(f'Kotlin dependency not found: {name}; use the project Gradle cache first')
    return matches[0]

def prepare(snapshot, catalog, tmp):
    tables, end = snapshot['tables'], snapshot['exported_at']
    start = end - 14 * DAY
    names = {int(k): v for k, v in snapshot['system_set_keys'].items()}
    names.update({r['id']: r['name'] for r in tables['card_sets']})
    names = {k: v for k, v in names.items() if v not in ('Extra', 'Общий китайский')}
    order = sorted((r for r in tables.get('study_order', []) if r['set_id'] in names), key=lambda r: (r['position'], r['set_id']))
    ordered_ids = [r['set_id'] for r in order]
    for sid in names:
        if sid not in ordered_ids:
            order.append({'set_id': sid, 'position': len(order), 'enabled': 1})

    keys = {identity(v): int(k) for k, v in snapshot['system_card_keys'].items()}
    user_cards = {r['id']: r for r in tables['cards']}
    for card in user_cards.values():
        keys.setdefault(identity(card), card['id'])
    all_cards = set(keys.values()) | set(user_cards)
    next_id = max(all_cards, default=0) + 1
    memberships = collections.defaultdict(set)
    level_by_id, priority = {}, {}
    set_id_by_name = {v: k for k, v in names.items()}
    for index, dictionary in enumerate(catalog['sets']):
        sid = set_id_by_name.get(dictionary['name'])
        for rank, card in enumerate(dictionary['cards']):
            key = identity(card)
            if key not in keys:
                keys[key] = next_id
                all_cards.add(next_id)
                next_id += 1
            cid = keys[key]
            if sid is not None:
                memberships[cid].add(sid)
                level_by_id[cid] = min(index + 1, level_by_id.get(cid, index + 1))
                priority.setdefault(cid, index * 100000 + rank)
    for entry in tables['card_set_entries']:
        if entry['set_id'] in names:
            memberships[entry['card_id']].add(entry['set_id'])
            priority.setdefault(entry['card_id'], 1000000 + entry['card_id'])

    schedule = {x['card_id']: x for x in tables['card_scheduler']}
    learned_at = {x['card_id']: x['happened_at'] for x in tables['learning_events'] if x['event_type'] == 'LEARNED_WORD'}
    # Cards not explicitly exported are unchanged bundled NEW cards.
    session = tables.get('training_session', [])
    matching = json.loads(session[0]['matching_state']) if session and session[0].get('matching_state') else {}
    active = matching.get('stackIds', [])
    card_rows = []
    for cid in sorted(all_cards):
        s = schedule.get(cid, {})
        status = s.get('status', 'NEW')
        ever = cid in learned_at or status in ('REVIEW_WAITING', 'MASTERED') or s.get('review_interval_millis', 0) > 0 or s.get('successful_review_cycles', 0) > 0
        card_rows.append([cid, status, s.get('repeat_level', 0), s.get('cycle_correct', 0), s.get('cycle_errors', 0),
            s.get('global_correct_streak', 0), s.get('review_interval_millis', 0), s.get('next_review_at', 0),
            s.get('successful_review_cycles', 0), s.get('total_presentations', 0), s.get('total_correct', 0),
            s.get('total_errors', 0), s.get('enqueued_at', 0), s.get('learning_origin', 'NONE'),
            s.get('review_first_pending', 0), s.get('clean_cycles', 0), s.get('consolidation_step', 0),
            int(ever), level_by_id.get(cid, 0), priority.get(cid, 1000000 + cid),
            ','.join(map(str, sorted(memberships[cid])))])
    output_tsv(tmp / 'cards.tsv', card_rows)

    system_phrases = {(v['set_name'], v['text_key'], v['number']): int(k) for k, v in snapshot['system_phrase_keys'].items()}
    phrase_progress = {x['phrase_id']: x for x in tables['phrase_order_progress']}
    presentations = {x['phrase_id']: x['presentation_count'] for x in tables['phrase_presentations']}
    user_links = collections.defaultdict(list)
    for link in sorted(tables['dictionary_phrase_cards'], key=lambda x: (x['phrase_id'], x['position'])):
        user_links[link['phrase_id']].append(link['card_id'])
    phrase_rows = []
    for p in tables['dictionary_phrases']:
        if p['set_id'] not in names:
            continue
        state = phrase_progress.get(p['id'], {})
        links = list(dict.fromkeys(user_links[p['id']]))
        phrase_rows.append([p['id'], p['set_id'], int(state.get('full_assembly_correct', 0)),
            state.get('difficulty_level', 0), state.get('correct_streak', 0), presentations.get(p['id'], 0),
            ','.join(map(str, links))])
    next_phrase = max([p['id'] for p in tables['dictionary_phrases']] + list(system_phrases.values()) + [0]) + 1
    for p in catalog['phrases']:
        name = f"HSK-{p['hskLevel']}"
        sid = set_id_by_name.get(name)
        if sid is None:
            continue
        key = (name, p['textKey'], p['number'])
        pid = system_phrases.get(key)
        if pid is None:
            pid = next_phrase
            next_phrase += 1
        state = phrase_progress.get(pid, {})
        links = list(dict.fromkeys(keys[identity(c)] for c in p.get('cardKeys', []) if identity(c) in keys))
        phrase_rows.append([pid, sid, int(state.get('full_assembly_correct', 0)),
            state.get('difficulty_level', 0), state.get('correct_streak', 0), presentations.get(pid, 0),
            ','.join(map(str, links))])
    output_tsv(tmp / 'phrases.tsv', phrase_rows)
    output_tsv(tmp / 'sets.tsv', [[r['set_id'], r['position'], r['enabled'], names[r['set_id']]] for r in order])

    groups = collections.defaultdict(list)
    for r in tables['training_answers']:
        if start <= r['answered_at'] < end and r['exercise_type'] != 'CHOICE_CONFUSION':
            groups[r['attempt_key'] or 'row:' + str(r['id'])].append(r)
    phrase_attempts = {r['attempt_key']: r for r in tables['phrase_training_attempts'] if start <= r['answered_at'] < end}
    actions, rates, observations = [], collections.Counter(), collections.Counter()
    for key, group in groups.items():
        r = min(group, key=lambda x: x['answered_at'])
        typ = r['exercise_type'] or 'HANZI_TO_TRANSLATION'
        error = any(not x['is_correct'] for x in group)
        phase = 'new' if learned_at.get(r['card_id'], end + 1) > r['answered_at'] else 'review'
        lvl = level_by_id.get(r['card_id'], 0)
        phrase = phrase_attempts.get(key)
        actions.append([r['answered_at'] - start, typ, phrase['set_id'] if phrase else -1])
        rates[(phase, typ, 'n')] += 1
        rates[(phase, typ, 'e')] += int(error)
        observations[(phase, lvl, typ, 'n')] += 1
        observations[(phase, lvl, typ, 'e')] += int(error)
    for key, phrase in phrase_attempts.items():
        if key not in groups:
            actions.append([phrase['answered_at'] - start, 'SENTENCE_ORDER', phrase['set_id']])
    actions.sort(key=lambda r: r[0])
    output_tsv(tmp / 'actions.tsv', actions)
    rate_rows = []
    for phase in ('new', 'review'):
        for typ in sorted({k[1] for k in rates}):
            n, err = rates[(phase, typ, 'n')], rates[(phase, typ, 'e')]
            total_n = rates[('new',typ,'n')] + rates[('review',typ,'n')]
            total_e = rates[('new',typ,'e')] + rates[('review',typ,'e')]
            prior = (total_e + 1) / (total_n + 10)
            rate_rows.append([phase, typ, (err + 20 * prior) / (n + 20), n, err])
    output_tsv(tmp / 'rates.tsv', rate_rows)
    # Adjust for exercise mix, shrink tiny groups, and cap speculative extrapolation.
    factors = {}
    for phase in ('new', 'review'):
        for lvl in range(7):
            n = obs = expected = 0
            for ph, level, typ, kind in list(observations):
                if ph != phase or level != lvl or kind != 'n' or typ.startswith('SENTENCE_'):
                    continue
                count = observations[(ph,level,typ,'n')]
                n += count
                obs += observations[(ph,level,typ,'e')]
                expected += count * ((rates[(phase,typ,'e')] + 2) / (rates[(phase,typ,'n')] + 20))
            factors[(phase,lvl)] = max(0.65, min(1.5, (obs + 5) / (expected + 5)))
    output_tsv(tmp / 'factors.tsv', [[phase, lvl, factor] for (phase,lvl),factor in factors.items()])
    settings = tables['training_settings'][0]
    output_tsv(tmp / 'config.tsv', [[end, settings['working_stack_size'], settings['study_share'],
        settings['word_correct_answers_required'], settings['review_starting_correct_answers'], settings['min_review_interval_millis'],
        ','.join(map(str, active))] + [plus_months(end, m) for m in range(1,7)]])
    strokes = {x['hanzi']: len(x['strokes']) for x in json.loads(
        (ROOT / 'android/app/src/main/assets/hsk_writing_strokes.json').read_text(encoding='utf-8'))['characters']}
    catalog_stats = []
    for level, dictionary in enumerate(catalog['sets'][:6],1):
        chars = [ch for card in dictionary['cards'] for ch in card['hanzi'] if '\u3400' <= ch <= '\u9fff' or 0x20000 <= ord(ch) <= 0x323af]
        with_strokes = [strokes[ch] for ch in chars if ch in strokes]
        matching = [(key,val) for key,val in observations.items() if key[1] == level and key[3] == 'n']
        n = sum(val for _,val in matching)
        err = sum(observations[(key[0],key[1],key[2],'e')] for key,_ in matching)
        catalog_stats.append(dict(level=level, words=len(dictionary['cards']),
            length=len(chars)/len(dictionary['cards']), strokes=statistics.mean(with_strokes) if with_strokes else 0,
            coverage=len(with_strokes)/len(chars) if chars else 0, events=n, errors=err))
    return dict(end=end, start=start, actions=actions, rates=rates, factors=factors, order=order, names=names,
        catalog_stats=catalog_stats,
        cards=card_rows, phrases=phrase_rows, learned_at=learned_at, groups=groups, phrase_attempts=phrase_attempts)

def compile_engine(tmp):
    cache = Path.home() / '.gradle' / 'caches' / 'modules-2' / 'files-2.1'
    def jar(path, name): return locate_jar(cache, path, name)
    compiler = jar('org.jetbrains.kotlin/kotlin-compiler-embeddable/2.2.10', 'kotlin-compiler-embeddable-2.2.10.jar')
    stdlib = jar('org.jetbrains.kotlin/kotlin-stdlib/2.2.10', 'kotlin-stdlib-2.2.10.jar')
    script = jar('org.jetbrains.kotlin/kotlin-script-runtime/2.2.10', 'kotlin-script-runtime-2.2.10.jar')
    reflect = jar('org.jetbrains.kotlin/kotlin-reflect/1.6.10', 'kotlin-reflect-1.6.10.jar')
    coroutines = jar('org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm/1.7.3', 'kotlinx-coroutines-core-jvm-1.7.3.jar')
    annotations = jar('org.jetbrains/annotations/13.0', 'annotations-13.0.jar')
    java = Path(os.environ.get('JAVA_HOME', '')) / 'bin' / ('java.exe' if os.name == 'nt' else 'java')
    if not java.is_file():
        candidates = sorted((Path.home() / '.jdks').glob('jbr-21*/bin/java.exe'))
        if not candidates: raise RuntimeError('Set JAVA_HOME to JDK 21')
        java = candidates[0]
    classdir = tmp / 'classes'
    classdir.mkdir()
    compiler_path = os.pathsep.join(map(str, (compiler,stdlib,script,reflect,coroutines,annotations)))
    subprocess.run([str(java), '-cp', compiler_path, 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
        '-no-stdlib', '-no-reflect', '-jvm-target', '17', '-classpath', str(stdlib), '-d', str(classdir),
        str(ROOT / 'android/app/src/main/java/ru/kuzmin/hanzi/training/CardScheduler.kt'),
        str(ROOT / 'tools/HanziForecast.kt')], check=True)
    return java, os.pathsep.join(map(str, (classdir,stdlib)))

MODES = {
    'base': ('Текущие настройки: новые 10%', '10% мест стека для новых; ошибки и режим занятий оценены по выгрузке.'),
    'new30': ('Сравнение: новые 30%', 'Те же занятия и ошибки, но доля мест для новых карточек увеличена до 30%.'),
    'new50': ('Сравнение: новые 50%', 'Те же занятия и ошибки, но доля мест для новых карточек увеличена до 50%.'),
    'hard': ('Стресс: ошибки выше', 'Текущие 10%; вероятность ошибки для HSK-3–6 умножена на 1,5, для остальных пользовательских слов — на 1,2. Это сценарная проверка, не оценка экспертов.'),
}

def run_engines(java, classpath, tmp, seeds, modes=None):
    records = []
    for mode in (modes or MODES):
        for seed in range(1, seeds + 1):
            print(f'Расчёт: {mode}, вариант {seed}/{seeds}', flush=True)
            completed = subprocess.run([str(java), '-Xmx1g', '-cp', classpath,
                'ru.kuzmin.hanzi.training.HanziForecastKt', str(tmp), mode, str(seed)],
                text=True, encoding='utf-8', capture_output=True, check=True)
            for line in completed.stdout.splitlines():
                f = line.split('\t')
                if len(f) != 22: raise ValueError(f'Unexpected simulator output: {line[:100]}')
                records.append(dict(mode=f[0], seed=int(f[1]), month=int(f[2]), setid=int(f[3]),
                    green=int(f[4]), yellow=int(f[5]), phrases=int(f[6]), total=int(f[7]),
                    totalphrases=int(f[8]), newday=float(f[9]), reviewday=float(f[10]), due=int(f[11]),
                    answered=int(f[12]), skipped=int(f[13]), errors=int(f[14]),
                    phraseacts=int(f[15]), credits=int(f[16]), newactions=int(f[17]), reviewactions=int(f[18]),
                    firstset=int(f[19]), firstremaining=int(f[20]), peakdue=int(f[21])))
    return records

def historical_timer_rates(snapshot, start, end):
    first = {x['card_id']: x['happened_at'] for x in snapshot['tables']['learning_events'] if x['event_type'] == 'LEARNED_WORD'}
    categories = collections.defaultdict(set)
    for row in snapshot['tables']['card_timer_history']:
        time, cid = row['started_at'], row['card_id']
        if not (start <= time < end) or cid not in first: continue
        phase = 'new' if abs(time - first[cid]) < 2000 or time < first[cid] else 'review'
        categories[phase].add((date_ms(time).date(), cid))
    return {phase: len(categories[phase]) for phase in ('new','review')}

def backtest(previous_path, latest, latest_data, catalog, tmp, java, classpath, seeds):
    if not previous_path or not previous_path.exists(): return None
    previous = load_snapshot(previous_path)
    if not latest_data['start'] <= previous['exported_at'] < latest['exported_at']:
        return None  # The later backup no longer contains the complete 14-day action window.
    old_names = {v: int(k) for k,v in previous['system_set_keys'].items()}
    old_names.update({r['name']: r['id'] for r in previous['tables']['card_sets']})
    new_names = {int(k): v for k,v in latest['system_set_keys'].items()}
    new_names.update({r['id']: r['name'] for r in latest['tables']['card_sets']})
    previous['tables']['study_order'] = [dict(row, set_id=old_names[new_names[row['set_id']]])
        for row in latest['tables'].get('study_order', []) if new_names.get(row['set_id']) in old_names]
    # Older snapshot used a different setting and version; test explicitly assumes current settings and order throughout.
    previous['tables']['training_settings'][0]['study_share'] = latest['tables']['training_settings'][0]['study_share']
    backdir = tmp / 'backtest'; backdir.mkdir()
    older = prepare(previous, catalog, backdir)
    actual_actions = []
    for offset, typ, sid in latest_data['actions']:
        absolute = latest_data['start'] + offset
        if previous['exported_at'] <= absolute < latest['exported_at']:
            mapped = old_names.get(new_names.get(sid,''), -2) if sid >= 0 else -1
            actual_actions.append([absolute - previous['exported_at'], typ, mapped])
    output_tsv(backdir / 'actions.tsv', actual_actions)
    with (backdir / 'config.tsv').open(encoding='utf-8', newline='') as source:
        config = next(csv.reader(source,delimiter='\t'))[:7] + [latest['exported_at']]
    output_tsv(backdir / 'config.tsv', [config])
    results = run_engines(java,classpath,backdir,seeds,['base'])
    duration = (latest['exported_at'] - previous['exported_at']) / DAY
    actual_rates = historical_timer_rates(latest, previous['exported_at'], latest['exported_at'])
    now = latest['exported_at']
    state = latest['tables']['card_scheduler']
    observed_green = sum(r['status']=='MASTERED' or r['status']=='REVIEW_WAITING' and r['next_review_at']>now for r in state)
    observed_yellow = sum(r['status']=='LEARNING' or r['status']=='REVIEW_WAITING' and r['next_review_at']<=now for r in state)
    rows = [r for r in results if r['setid'] == -1 and r['month'] == 1]
    return dict(start=previous['exported_at'], end=now, duration=duration, actions=len(actual_actions),
        actual_green=observed_green, actual_yellow=observed_yellow,
        actual_new=actual_rates['new']/duration, actual_review=actual_rates['review']/duration,
        predicted_green=statistics.median(r['green'] for r in rows), predicted_yellow=statistics.median(r['yellow'] for r in rows),
        predicted_new=statistics.median(r['newday'] for r in rows), predicted_review=statistics.median(r['reviewday'] for r in rows))

def render_report(path, data, snapshot, records, seeds, holdout=None):
    end, start = data['end'], data['start']
    names = {r['set_id']: data['names'][r['set_id']] for r in data['order']}
    names[-1] = 'Общий (уникальные слова)'
    ids_order = [r['set_id'] for r in data['order']] + [-1]
    bykey = collections.defaultdict(list)
    for row in records: bykey[(row['mode'], row['month'], row['setid'])].append(row)
    def med(rows, key): return statistics.median(r[key] for r in rows)
    def number(x, digits=0): return f'{x:,.{digits}f}'.replace(',', ' ').replace('.', ',')
    actions = data['actions']
    observed_times = sorted(data['start'] + a[0] for a in actions)
    sessions = 0; last = None
    for value in observed_times:
        if last is None or value - last > 30 * 60 * 1000: sessions += 1
        last = value
    active_dates = {date_ms(x).date() for x in observed_times}
    rows = [r for g in data['groups'].values() for r in g]
    errors = sum(any(not r['is_correct'] for r in group) for group in data['groups'].values())
    first = sum(data['start'] <= when < data['end'] for when in data['learned_at'].values())
    day_counts = collections.Counter(date_ms(x).date().isoformat() for x in observed_times)
    dated_full = sum(1 for x in snapshot['tables']['phrase_order_progress'] if x['full_assembly_correct'] and
        data['start'] <= x.get('full_assembly_last_success_at', 0) < data['end'])
    unknown_full = sum(1 for x in snapshot['tables']['phrase_order_progress'] if x['full_assembly_correct'] and
        not x.get('full_assembly_last_success_at', 0))
    actual_timer_rates = historical_timer_rates(snapshot,start,end)
    tone_n = sum(data['rates'][(phase,'HANZI_TO_TONES','n')] for phase in ('new','review'))
    tone_e = sum(data['rates'][(phase,'HANZI_TO_TONES','e')] for phase in ('new','review'))
    match_n = sum(data['rates'][(phase,'WORD_MATCH','n')] for phase in ('new','review'))
    match_e = sum(data['rates'][(phase,'WORD_MATCH','e')] for phase in ('new','review'))
    current_time = date_ms(end).strftime('%d.%m.%Y %H:%M')
    head = f'''<!doctype html><html lang="ru"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Hanzi: прогноз обучения на шесть месяцев</title><style>
body{{font:15px/1.5 system-ui,sans-serif;color:#17233a;max-width:1600px;margin:auto;padding:20px}}h1,h2{{color:#123d68}}h1{{font-size:27px}}h2{{margin-top:30px}}.note{{background:#eef5fc;border-left:4px solid #3884bd;padding:12px 16px}}.caution{{background:#fff7e6;border-left:4px solid #d99016;padding:12px 16px}}.scroll{{overflow:auto;max-height:72vh;border:1px solid #ccd7e2}}table{{border-collapse:collapse;font-size:13px}}th,td{{border:1px solid #d6e0e9;padding:5px 8px;white-space:nowrap;text-align:right}}th{{background:#e8f1fa}}thead th{{position:sticky;top:0;z-index:2}}th:first-child,td:first-child{{position:sticky;left:0;background:#edf3f8;text-align:left;z-index:1}}thead th:first-child{{z-index:3}}tbody tr:nth-child(even) td:not(:first-child){{background:#f8fafc}}.small{{font-size:13px;color:#42546a}}li{{margin:5px 0}}</style></head><body>
<h1>Hanzi: прогноз обучения на шесть месяцев</h1>
<p>Исходная точка: <b>{current_time} МСК</b>, файл {html.escape(Path(snapshot['_filename']).name)}. Прогнозы — сценарии имитационной модели, а не измерения будущей памяти.</p>
<div class="note"><b>Как читать:</b> каждая тройка колонок — зелёные слова / жёлтые слова / фразы, полностью собранные без подсказки на дату. После названия словаря приведены его полный размер и число фраз. Каждая строка — снимок через указанное число календарных месяцев. В первых колонках — средние за истекший месяц новые слова и повторно выученные слова в день. Одно слово может входить в несколько словарей; суммы колонок складывать нельзя.</div>
<h2>Что обнаружено в выгрузке</h2><ul>
<li>Окно калибровки: {date_ms(start):%d.%m.%Y %H:%M} — {current_time} МСК, ровно 14 суток; {len(active_dates)} календарных дат с занятиями, приблизительно {sessions} сессий по правилу перерыва более 30 минут. Сессии — оценка, приложение не хранит надёжные границы уроков.</li>
<li>{len(rows):,} записей по карточкам без вторичных записей CHOICE_CONFUSION в {len(data['groups']):,} группах действий; с учётом {len(actions)-len(data['groups'])} дополнительных попыток фраз — {len(actions):,} действий, или {len(actions)/14:.1f} в день с учётом дней отдыха. Подсчёт приблизителен: один ответ фразы может затронуть несколько карточек, а отдельные события не имеют общего идентификатора.</li>
<li>Групп действий с ошибкой: {errors:,} из {len(data['groups']):,} ({100*errors/max(1,len(data['groups'])):.1f}%). В частности, ошибки в тонах намного чаще остальных; процент нельзя трактовать как единый показатель знания слов.</li>
<li>В журнале первых выучиваний за окно — {first} различных карточек ({first/14:.1f} в день). Это контрольная историческая величина, а не гарантированная скорость на будущее.</li>
<li>По сохранившейся истории таймеров: {actual_timer_rates['new']/14:.1f} новых и {actual_timer_rates['review']/14:.1f} ранее выученных слов в день. Подсчёт — разные карточки за день; история таймеров может быть неполной и отличается от счётчика первых выучиваний.</li>
<li>Тоны: {tone_e} ошибочных действий из {tone_n} ({tone_e/max(1,tone_n)*100:.1f}%); сопоставление слова и перевода: {match_e} из {match_n} ({match_e/max(1,match_n)*100:.1f}%). Типы заданий неодинаковы, поэтому прямое сравнение не доказывает уровень знания.</li>
<li>У {unknown_full} уже полностью собранных фраз отсутствует дата последней полной сборки; датированных полных сборок за окно — {dated_full}. По этим данным невозможно надёжно оценить скорость именно первого изучения фраз.</li>
</ul><p class="small">По дням: {html.escape(', '.join(f'{k}: {v}' for k,v in sorted(day_counts.items())))}</p>
<div class="caution"><b>Особенно осторожно с фразами:</b> модель считает фразу доступной, когда введены все привязанные к ней карточки, и приближает разбор текста числом привязок. В приложении сегментация и доступность сложнее; количество будущих фраз — иллюстрация сценария, не достоверный прогноз. Фразы, даты и групповые ответы в старой выгрузке восстановлены не полностью.</div>'''
    parts = [head]
    parts.append('<h2>Сложность материала и ваши ошибки</h2><p>Длина и число черт измерены по встроенному каталогу, ошибки — по вашим действиям за 14 дней. Данные разных уровней включают разные задания и ранее знакомые слова: это не чистая оценка сложности и не доказательство монотонного роста.</p><div class="scroll"><table><thead><tr><th>Словарь</th><th>Слов в каталоге</th><th>Иероглифов в слове, среднее</th><th>Черт на иероглиф, среднее</th><th>Покрытие чертами</th><th>Действий</th><th>Ошибок</th></tr></thead><tbody>')
    for row in data['catalog_stats']:
        parts.append(f'<tr><th>HSK-{row["level"]}</th><td>{row["words"]}</td><td>{number(row["length"],2)}</td><td>{number(row["strokes"],1)}</td><td>{number(100*row["coverage"],1)}%</td><td>{row["events"]}</td><td>{row["errors"]} ({number(100*row["errors"]/max(1,row["events"]),1)}%)</td></tr>')
    parts.append('</tbody></table></div>')
    if holdout:
        h=holdout
        parts.append(f'''<h2>Контроль на другом сохранённом состоянии</h2><div class="caution">Из состояния {date_ms(h['start']):%d.%m.%Y %H:%M} модель проиграла реальные {h['actions']} действий до {date_ms(h['end']):%d.%m.%Y %H:%M} ({h['duration']:.1f} суток). Для сопоставимости ей заданы нынешние порядок словарей и доля новых 10% на весь отрезок; в старой копии была доля 50%, а версия и логика приложения отличались. Поэтому это грубая проверка, не независимый эксперимент.</div>
<p>Фактически в конце было <b>{h['actual_green']} зелёных и {h['actual_yellow']} жёлтых</b>; медиана модели — <b>{number(h['predicted_green'])} зелёных и {number(h['predicted_yellow'])} жёлтых</b>. По истории таймеров фактически: {h['actual_new']:.1f} новых и {h['actual_review']:.1f} повторённых в день; модель: {h['predicted_new']:.1f} и {h['predicted_review']:.1f}. Разница показывает, что прогноз особенно неточен для темпа новых слов.</p>''')
    parts.append('<h2>Главные сигналы модели</h2><ul>')
    initial = bykey[('base',0,-1)]
    parts.append(f'<li>На исходную дату в модели: {number(med(initial,"green"))} зелёных, {number(med(initial,"yellow"))} жёлтых, из них {number(med(initial,"due"))} с истёкшим таймером.</li>')
    for mode,(title,_) in MODES.items():
        last = bykey[(mode,6,-1)]
        due_range = f'{min(r["due"] for r in last)}–{max(r["due"] for r in last)}' if len(last)>1 else str(last[0]['due'])
        parts.append(f'<li>{html.escape(title)}: на шестом месяце медиана {number(med(last,"newday"),1)} новых и {number(med(last,"reviewday"),1)} повторённых слов в день; просрочено {number(med(last,"due"))} (разброс прогонов {due_range}).</li>')
    parts.append('</ul><p>Рост просрочки означает риск, что при данной доле стека повторения будут ждать. Он не означает, что весь стек состоит из старых слов: в настройке резервируются места для новых. Большой прогноз быстрого прохождения сам по себе не подтверждает долговременное знание — приложение фиксирует ответы и таймеры, а не последующую самостоятельную речь.</p>')
    parts.append('<h2>Сценарии</h2><p class="small">«Ответы по повторению» — действия по ранее выученной карточке, доля от всех выполненных действий; отдельные сборки фраз входят в знаменатель. Пик просрочки измеряется перед первым занятием каждого активного дня и на границе месяца, поэтому кратковременный пик может быть выше. Следующий словарь — тот, из которого в данный момент разрешён добор новых слов.</p>')
    for mode, (title, description) in MODES.items():
        parts.append(f'<h3>{html.escape(title)}</h3><p>{html.escape(description)} Во всех таблицах показана медиана {seeds} прогонов; небольшое число прогонов не является доверительным интервалом.</p>')
        parts.append('<div class="scroll"><table><thead><tr><th rowspan="2">Через</th><th rowspan="2">Новых/день</th><th rowspan="2">Повторено/день</th><th rowspan="2">Ответы по повторению</th><th rowspan="2">Просрочено всего</th><th rowspan="2">Пик просрочки</th><th rowspan="2">Следующий словарь</th>')
        for sid in ids_order:
            sample = bykey[(mode, 1, sid)][0]
            label = f"{names[sid]} ({sample['total']} / {sample['totalphrases'] if sid != -1 else '—'})"
            parts.append(f'<th colspan="3">{html.escape(label)}</th>')
        parts.append('</tr><tr>' + '<th>Выучено</th><th>Повторить / учатся</th><th>Фраз</th>' * len(ids_order) + '</tr></thead><tbody>')
        for month in range(0,7):
            total = bykey[(mode, month, -1)]
            label = 'Сейчас' if month == 0 else f'{month} мес. · {date_ms(plus_months(end,month)):%d.%m.%Y}'
            new_label = '—' if month == 0 else number(med(total,'newday'),1)
            review_label = '—' if month == 0 else number(med(total,'reviewday'),1)
            if month == 0:
                review_share = '—'
            else:
                previous = {row['seed']: row for row in bykey[(mode,month-1,-1)]}
                ratios = [(row['reviewactions']-previous[row['seed']]['reviewactions']) / max(1,row['answered']-previous[row['seed']]['answered']) for row in total]
                review_share = number(100*statistics.median(ratios),1) + '%'
            set_id = collections.Counter(row['firstset'] for row in total).most_common(1)[0][0]
            first_label = names.get(set_id,'Нет новых')
            parts.append(f'<tr><th>{label}</th><td>{new_label}</td><td>{review_label}</td><td>{review_share}</td><td>{number(med(total,"due"))}</td><td>{number(med(total,"peakdue"))}</td><td>{html.escape(first_label)}</td>')
            for sid in ids_order:
                rr = bykey[(mode, month, sid)]
                phrase = '—' if sid == -1 else number(med(rr,'phrases'))
                parts.append(f'<td>{number(med(rr,"green"))}</td><td>{number(med(rr,"yellow"))}</td><td>{phrase}</td>')
            parts.append('</tr>')
        parts.append('</tbody></table></div>')
    parts.append('''<h2>Допущения и границы</h2><ul>
<li>Используется реальный <code>CardScheduler</code> текущего проекта: настройки стека, 5 последовательных ответов, старт повторения с 3, 24-часовой первый таймер, удвоение после чистого цикла, деление интервала при ошибках, верхняя граница год. Приоритет новых и повторений учитывает порядок включённых словарей в выгрузке; незавершённый активный стек перенесён.</li>
<li>План занятий воспроизводит последовательность и время действий за исходные 14 суток, включая дни без занятий; она повторяется. Режимы 30% и 50% — варианты изменения настройки, а не текущие настройки пользователя. В программе доля определяет места стека, а не долю всех ответов.</li>
<li>Вероятности ошибок оценены отдельно по виду задания и признаку «первое обучение / повторение», со сглаживанием. Внутри этих групп ответы генерируются независимо: модель не различает устойчиво трудные и лёгкие конкретные слова и не оценивает, как уверенность растёт с каждой попыткой. Для HSK использован поправочный коэффициент, вычисленный по данным с учётом состава типов. Дополнительный стресс-фактор выбран для проверки чувствительности; данные не показывают надёжного монотонного роста ошибок с каждым HSK.</li>
<li>Сопоставление смоделировано по одной паре за действие, при ошибке затрагиваются две карточки. Успешная сборка фразы может начислить результат нескольким доступным словам. Выбор фраз, пропуски, локальные стеки, очередь ошибок, смешение режимов и новые типы упражнений отражены приближённо; интерфейс и всё приложение не проигрываются. Исторический режим занятий относится к старой версии, поэтому это не точная копия будущего потока.</li>
<li>«Повторено/день» — число различных ранее выученных карточек в день, по которым снова запущен таймер; это не количество отдельных ответов или сеансов. «Просрочено» — таймер истёк и карточка ещё не вернулась на таймер. Жёлтые в словаре включают и находящиеся в обучении, и просроченные. Все оценки состоят из точек без статистической гарантии.</li>
<li>Не прогнозируются новые импортируемые словари и фразы, изменение времени занятий, долгие перерывы, реальное забывание вне ответов или изменение навыков. Для Общего число фраз не показано: одинаковые фразы из разных словарей требуют отдельного объединения. Прогноз не проверяет разговорную или письменную компетенцию.</li>
<li>Исследование Kuo и соавторов на начинающих изучающих китайский обнаружило влияние визуальной сложности новых иероглифов, но авторы ограничивают перенос на знакомые знаки; исследование представления китайских слов показывает роль предварительной подготовки. Ни одна из этих работ не даёт готового множителя ошибок для HSK-уровней. Исследование Pavlik и Anderson посвящено интервальному повторению японских слов, поэтому служит только общим обоснованием необходимости моделировать интервалы и забывание.</li>
</ul><p>Источники: <a href="https://pmc.ncbi.nlm.nih.gov/articles/PMC4550700/">Kuo и др., сложность иероглифов</a>; <a href="https://www.cambridge.org/core/journals/studies-in-second-language-acquisition/article/how-to-present-l2-chinese-words-effectively-for-learning-exploring-learning-outcomes-and-learner-perceptions/62BE1CCF1998F9FC1B5C997570FD679D">исследование изучения китайских слов</a>; <a href="https://pubmed.ncbi.nlm.nih.gov/21702785/">Pavlik &amp; Anderson, практика и забывание</a>.</p>
<p class="small">Воспроизведение: <code>python tools/forecast_hanzi.py "путь к экспорту.json"</code>. Модель читает локальные данные; отправка экспорта в сеть не требуется.</p></body></html>''')
    path.write_text(''.join(parts), encoding='utf-8')

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('backup', type=Path)
    parser.add_argument('--seeds', type=int, default=3)
    parser.add_argument('--output', type=Path, default=ROOT / 'reports' / 'hanzi_learning_forecast.html')
    parser.add_argument('--previous', type=Path, default=ROOT / 'hanzi-progress (17).json', help='Optional older export for approximate holdout')
    args = parser.parse_args()
    if args.seeds < 1: parser.error('--seeds must be positive')
    snapshot = load_snapshot(args.backup)
    snapshot['_filename'] = str(args.backup)
    with (ROOT / 'android/app/src/main/assets/system_catalog.json').open(encoding='utf-8') as source: catalog = json.load(source)
    with tempfile.TemporaryDirectory(prefix='hanzi-forecast-') as name:
        temp = Path(name)
        data = prepare(snapshot,catalog,temp)
        java, classpath = compile_engine(temp)
        holdout = backtest(args.previous,snapshot,data,catalog,temp,java,classpath,args.seeds)
        records = run_engines(java,classpath,temp,args.seeds)
    expected = len(MODES) * args.seeds * 7 * (len(data['order']) + 1)
    if len(records) != expected: raise AssertionError(f'Expected {expected} result rows, got {len(records)}')
    for r in records:
        assert 0 <= r['green'] + r['yellow'] <= r['total'], r
        assert 0 <= r['phrases'] <= r['totalphrases'], r
        assert r['newday'] >= 0 and r['reviewday'] >= 0 and r['due'] >= 0, r
    args.output.parent.mkdir(parents=True,exist_ok=True)
    render_report(args.output,data,snapshot,records,args.seeds,holdout)
    csv_path = args.output.with_suffix('.csv')
    for row in records:
        row['dictionary'] = 'Общий' if row['setid'] == -1 else data['names'].get(row['setid'],str(row['setid']))
        row['date_moscow'] = date_ms(plus_months(data['end'],row['month'])).strftime('%Y-%m-%d %H:%M')
    with csv_path.open('w',encoding='utf-8-sig',newline='') as target:
        writer = csv.DictWriter(target, fieldnames=list(records[0]), delimiter=';')
        writer.writeheader(); writer.writerows(records)
    print(f'Отчёт: {args.output}\nДанные прогонов: {csv_path}',flush=True)

if __name__ == '__main__':
    main()

