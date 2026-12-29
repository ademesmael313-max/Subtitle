"""Caption building from word timestamps — the punctuation-independent core."""

from __future__ import annotations

import unittest

from qalapi.captions import ETHIOPIC, LATIN, LIMITS, Word, build_captions

AMHARIC = (
    "ሰላም ዛሬ ገበያውን እንጎለናለን "
    "እዚህ ያሉት ሻይ ከሰላም አካባቢ ይመጡል "
    "እባክህ አምሳይ አድርግ ጥሩ ነው"
)
OROMO = "Akkam bultan har'a gabaa seenynna eega fi halluu qarshii kuma hin kafaltu maal maal jira"


def words_from(text: str, *, step_ms: int = 320, pause_every: int = 5, pause_ms: int = 500) -> list[Word]:
    out: list[Word] = []
    cursor = 0
    for i, token in enumerate(text.split()):
        start = cursor
        end = start + step_ms
        out.append(Word(text=token, start_ms=start, end_ms=end, confidence=0.9, index=i))
        cursor = end + (pause_ms if (i + 1) % pause_every == 0 else 0)
    return out


class CaptionBuildingTest(unittest.TestCase):
    def test_splits_on_pauses_not_punctuation(self):
        captions = build_captions(words_from(AMHARIC), LIMITS[ETHIOPIC])
        self.assertGreater(len(captions), 1)
        for caption in captions:
            self.assertTrue(caption.text.strip())
            self.assertLessEqual(caption.duration_ms, LIMITS[ETHIOPIC].max_duration_ms + 1)

    def test_no_punctuation_is_not_required(self):
        # Same input with punctuation stripped must produce the same number of
        # captions: the builder must not depend on it.
        with_punct = words_from("Hello there, this is a test. It has punctuation.")
        without = words_from("Hello there this is a test it has punctuation")
        self.assertEqual(len(build_captions(with_punct, LIMITS[LATIN])), len(build_captions(without, LIMITS[LATIN])))

    def test_respects_max_chars_and_lines(self):
        captions = build_captions(words_from(OROMO, step_ms=300), LIMITS[LATIN])
        for caption in captions:
            self.assertLessEqual(len(caption.text), LIMITS[LATIN].max_chars + 6)  # one word may overshoot

    def test_short_fragments_are_merged(self):
        # Two words with a tiny gap and a very short duration should merge into one
        # readable caption rather than flashing past.
        words = [
            Word("ሰላም", 0, 80, 0.9),
            Word("እንደምን", 90, 160, 0.9),
        ]
        captions = build_captions(words, LIMITS[ETHIOPIC])
        self.assertEqual(len(captions), 1)
        self.assertGreaterEqual(captions[0].duration_ms, LIMITS[ETHIOPIC].min_duration_ms)

    def test_reading_speed_extends_into_silence(self):
        words = [Word("Hello", 0, 200, 0.9), Word("world", 5_000, 5_200, 0.9)]
        captions = build_captions(words, LIMITS[LATIN], duration_ms=6_000)
        self.assertGreaterEqual(captions[0].duration_ms, LIMITS[LATIN].min_duration_ms)
        self.assertLess(captions[0].end_ms, captions[1].start_ms)  # never overlap

    def test_missing_timestamps_are_distributed(self):
        words = [Word("one", 0, 0), Word("two", 0, 0), Word("three", 0, 0)]
        captions = build_captions(words, LIMITS[LATIN], duration_ms=3_000)
        self.assertTrue(captions)
        self.assertGreater(captions[-1].end_ms, captions[0].start_ms)

    def test_empty_input(self):
        self.assertEqual(build_captions([], LIMITS[LATIN]), [])

    def test_confidence_is_mean_only_when_every_word_has_one(self):
        words = [Word("a", 0, 100, 0.8), Word("b", 100, 200, 0.6)]
        captions = build_captions(words, LIMITS[LATIN])
        self.assertAlmostEqual(captions[0].confidence, 0.7, places=5)
        partial = [Word("a", 0, 100, 0.8), Word("b", 100, 200, None)]
        self.assertIsNone(build_captions(partial, LIMITS[LATIN])[0].confidence)

    def test_ethiopic_line_height_limit_is_tighter_than_latin(self):
        self.assertLess(LIMITS[ETHIOPIC].max_chars, LIMITS[LATIN].max_chars)
        self.assertLess(LIMITS[ETHIOPIC].max_cps, LIMITS[LATIN].max_cps)


if __name__ == "__main__":
    unittest.main()
