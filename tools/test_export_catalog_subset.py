import unittest
from export_catalog_subset import extract


class SubsetTest(unittest.TestCase):
    def setUp(self):
        self.cards = [dict(hanzi=w, pinyin=p, translation='meaning')
                      for w, p in [('我', 'wǒ'), ('想', 'xiǎng'), ('想', 'xiàng')]]
        self.phrases = [dict(hskLevel=1, textKey='A', number=i, cardKeys=[self.cards[i]]) for i in range(3)]
        self.catalog = dict(version=33, sets=[dict(name='HSK-1', cards=self.cards[:1]),
                                            dict(name='HSK-2', cards=self.cards[1:])], phrases=self.phrases)

    def test_dictionary_offset_reading_and_original_index(self):
        result, index, available = extract(self.catalog, 1, 1, ['HSK-2'])
        self.assertEqual(2, available)
        self.assertEqual([self.cards[2]], result['sets'][0]['cards'])
        self.assertEqual([self.phrases[2]], result['phrases'])
        self.assertEqual(1, index['cards'][0]['sourceCardIndex'])
        self.assertEqual(0, index['cards'][0]['exportCardIndex'])
        self.assertEqual(33, result['version'])

    def test_cross_dictionary_selection_and_last_partial_batch(self):
        result, index, _ = extract(self.catalog, 10, 0)
        self.assertEqual(self.catalog, result)
        self.assertEqual(3, len(index['cards']))
        self.assertEqual(self.cards[0]['hanzi'], '我')

    def test_reject_invalid_arguments(self):
        for args in [(0, 0, None), (1, -1, None), (1, 3, None), (1, 0, ['missing'])]:
            with self.assertRaises(ValueError):
                extract(self.catalog, *args)


if __name__ == '__main__':
    unittest.main()
