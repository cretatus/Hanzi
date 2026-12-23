"""Small end-to-end scheduler fixture; no personal backup or Android device required."""
import tempfile
import unittest
from pathlib import Path

from forecast_hanzi import DAY, compile_engine, output_tsv, run_engines


class ForecastEngineTest(unittest.TestCase):
    def test_correct_fifth_answer_starts_timer_and_due_card_stays_yellow(self):
        with tempfile.TemporaryDirectory(prefix='hanzi-forecast-test-') as name:
            path = Path(name)
            start = 1_800_000_000_000
            output_tsv(path/'config.tsv', [[start,1,0.5,5,3,DAY,'1',start+1000]])
            output_tsv(path/'sets.tsv', [[1,0,1,'Тест']])
            output_tsv(path/'cards.tsv', [
                [1,'LEARNING',0,4,0,4,0,0,0,4,4,0,0,'NEW',0,0,0,0,1,1,'1'],
                [2,'REVIEW_WAITING',1,0,0,5,DAY,start-1000,1,5,5,0,0,'NONE',0,0,0,1,1,2,'1'],
            ])
            output_tsv(path/'phrases.tsv', [])
            output_tsv(path/'actions.tsv', [[0,'HANZI_TO_TRANSLATION',-1]])
            output_tsv(path/'rates.tsv', [['new','HANZI_TO_TRANSLATION',0,1,0],['review','HANZI_TO_TRANSLATION',0,1,0]])
            output_tsv(path/'factors.tsv', [['new',1,1],['review',1,1]])
            java, cp = compile_engine(path)
            rows = run_engines(java,cp,path,1,['base'])
            initial = next(row for row in rows if row['setid'] == 1 and row['month'] == 0)
            final = next(row for row in rows if row['setid'] == 1 and row['month'] == 1)
            self.assertEqual((0,2),(initial['green'],initial['yellow']))
            self.assertEqual((1,1),(final['green'],final['yellow']))
            self.assertEqual(1,final['due'])
            self.assertEqual(1,final['answered'])


if __name__ == '__main__':
    unittest.main()
