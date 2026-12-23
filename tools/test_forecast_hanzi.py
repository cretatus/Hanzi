import datetime as dt
import json
import tempfile
import unittest
import zipfile
from pathlib import Path

from forecast_hanzi import DAY, MOSCOW, historical_timer_rates, identity, load_snapshot, plus_months


class ForecastInputTest(unittest.TestCase):
    def test_reads_json_and_zip_without_modifying_backup(self):
        with tempfile.TemporaryDirectory() as name:
            json_path = Path(name) / 'progress.json'
            zip_path = Path(name) / 'progress.zip'
            expected = {'format': 'hanzi-progress', 'version': 27}
            json_path.write_text(json.dumps(expected), encoding='utf-8')
            with zipfile.ZipFile(zip_path, 'w') as archive:
                archive.writestr('hanzi-progress.json', json.dumps(expected))
            self.assertEqual(expected, load_snapshot(json_path))
            self.assertEqual(expected, load_snapshot(zip_path))

    def test_identity_matches_app_normalization_and_preserves_umlaut(self):
        self.assertEqual(identity({'hanzi': ' 花1 ', 'pinyin': 'huā'}), identity({'hanzi': '花2', 'pinyin': 'hua1'}))
        self.assertNotEqual(identity({'hanzi': '绿', 'pinyin': 'lǜ'}), identity({'hanzi': '绿', 'pinyin': 'lu'}))

    def test_months_use_calendar_and_clamp_end_of_month(self):
        original = int(dt.datetime(2027, 1, 31, 20, tzinfo=MOSCOW).timestamp() * 1000)
        result = dt.datetime.fromtimestamp(plus_months(original,1)/1000,MOSCOW)
        self.assertEqual((2027,2,28,20),(result.year,result.month,result.day,result.hour))

    def test_timer_counts_distinct_cards_per_day_and_ignores_outside_window(self):
        start = 1_800_000_000_000
        snapshot = {'tables': {'learning_events': [
            {'card_id': 1, 'event_type': 'LEARNED_WORD', 'happened_at': start},
            {'card_id': 2, 'event_type': 'LEARNED_WORD', 'happened_at': start - DAY},
        ], 'card_timer_history': [
            {'card_id': 1, 'started_at': start + 1},
            {'card_id': 2, 'started_at': start + 1000},
            {'card_id': 2, 'started_at': start + 2000},
            {'card_id': 2, 'started_at': start + 2 * DAY},
        ]}}
        self.assertEqual({'new': 1, 'review': 1}, historical_timer_rates(snapshot,start,start + DAY))


if __name__ == '__main__':
    unittest.main()
