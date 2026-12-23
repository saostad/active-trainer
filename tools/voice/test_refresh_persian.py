import unittest

import refresh_persian as sync


class PersianReadings(unittest.TestCase):
    def test_only_changes_to_the_spoken_form_are_queued(self):
        lines = [{"id": "go", "fa": "بزن بریم!"}, {"id": "hold", "fa": "بمان"}]
        old = sync.fingerprints(lines, [["bezan", "barim"], ["bemAn"]])
        new = sync.fingerprints(lines, [["bezan", "berim"], ["bemAn"]])
        self.assertEqual(sync.changes(old, new), ["go"])
        self.assertEqual(sync.changes(new, new), [])
        self.assertEqual(sync.changes({}, new), ["go", "hold"])

    def test_incomplete_pronunciation_cannot_replace_a_clip(self):
        for missing in ([], [[]], [["bezan", ""]]):
            with self.assertRaises(ValueError):
                sync.fingerprints([{"id": "go", "fa": "بزن بریم!"}], missing)
