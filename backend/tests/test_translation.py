"""Sentence-level translation, redistribution, glossary and code-switching."""

from __future__ import annotations

import unittest

from qalapi.captions import LATIN, LIMITS, Caption
from qalapi.translation import (
    Glossary,
    group_sentences,
    hold_out_code_switches,
    looks_ethiopic,
    mark_stale,
    redistribute,
    reinsert_code_switches,
    translate_captions,
)


def caption(text: str, start: int, end: int, source: str = "transcript") -> Caption:
    return Caption(text=text, start_ms=start, end_ms=end, source=source)


class GroupingTest(unittest.TestCase):
    def test_pauses_create_sentences_without_punctuation(self):
        captions = [
            caption("one two", 0, 1000),
            caption("three four", 1_600, 2_400),
            caption("five six", 3_200, 4_000),
        ]
        groups = group_sentences(captions, LIMITS[LATIN], pause_split_ms=400)
        self.assertEqual(len(groups), 3)

    def test_punctuation_is_an_extra_boundary_only(self):
        captions = [caption("one two.", 0, 1000), caption("three four", 1_200, 2_000)]
        groups = group_sentences(captions, LIMITS[LATIN], pause_split_ms=400)
        self.assertEqual(len(groups), 2)

    def test_no_punctuation_still_groups_by_pause(self):
        captions = [caption("one two", 0, 1000), caption("three four", 1_500, 2_000)]
        groups = group_sentences(captions, LIMITS[LATIN], pause_split_ms=400)
        self.assertEqual(len(groups), 2)


class RedistributionTest(unittest.TestCase):
    def test_every_word_is_used_exactly_once(self):
        captions = [caption("a b", 0, 500), caption("c d", 500, 900), caption("e f", 900, 1400)]
        fragments = redistribute(captions, "one two three four five six")
        self.assertEqual(len(fragments), 3)
        self.assertEqual(" ".join(fragments).split(), "one two three four five six".split())

    def test_longer_source_gets_longer_fragment(self):
        captions = [caption("a", 0, 200), caption("a b c d e f", 200, 1200)]
        fragments = redistribute(captions, "one two three four five six")
        self.assertLess(len(fragments[0].split()), len(fragments[1].split()))

    def test_single_caption_gets_everything(self):
        self.assertEqual(redistribute([caption("a", 0, 100)], "all of it"), ["all of it"])

    def test_empty_translation(self):
        fragments = redistribute([caption("a", 0, 100), caption("b", 100, 200)], "")
        self.assertEqual(fragments, ["", ""])


class CodeSwitchTest(unittest.TestCase):
    def test_english_is_held_out_for_ethiopic_targets(self):
        prepared, held = hold_out_code_switches("ይህ market ነው", target_is_latin=False)
        self.assertIn("market", held)
        self.assertNotIn("market", prepared)
        self.assertEqual(reinsert_code_switches(prepared, held), "ይህ market ነው")

    def test_latin_targets_are_untouched(self):
        prepared, held = hold_out_code_switches("this market is open", target_is_latin=True)
        self.assertEqual((prepared, held), ("this market is open", []))

    def test_ethiopic_detection(self):
        self.assertTrue(looks_ethiopic("ሰላም"))
        self.assertFalse(looks_ethiopic("hello"))


class GlossaryTest(unittest.TestCase):
    def test_applies_on_both_sides(self):
        glossary = Glossary({"Qal": "ቃል"})
        self.assertEqual(glossary.apply("Welcome to Qal"), "Welcome to ቃል")

    def test_longest_match_wins(self):
        glossary = Glossary({"new market": "አዲስ ገበያ", "market": "ገበያ"})
        self.assertEqual(glossary.apply("the new market"), "the አዲስ ገበያ")

    def test_translation_uses_the_glossary(self):
        glossary = Glossary({"Qal": "ቃል"})
        seen: list[str] = []

        def translator(text: str) -> str:
            seen.append(text)
            return text.upper()

        translate_captions([caption("welcome to Qal", 0, 1000)], LIMITS[LATIN], translator, glossary=glossary)
        self.assertIn("ቃል", seen[0])
        self.assertNotIn("Qal", seen[0])


class StalenessTest(unittest.TestCase):
    def test_translations_are_marked_stale_after_a_source_change(self):
        captions = translate_captions(
            [caption("hello world", 0, 1000)], LIMITS[LATIN], lambda t: t.upper()
        )
        self.assertEqual(captions[0].source, "translation")
        self.assertFalse(captions[0].stale)
        mark_stale(captions)
        self.assertTrue(captions[0].stale)

    def test_manual_edits_are_not_marked_stale(self):
        captions = [caption("hello", 0, 1000, source="transcript")]
        captions[0].edited = True
        mark_stale(captions)
        self.assertFalse(captions[0].stale)


class EndToEndTest(unittest.TestCase):
    def test_translated_captions_keep_the_source_timing(self):
        captions = [
            caption("ሰላም ዛሬ", 0, 1200),
            caption("ገበያውን እንጎለናለን", 1600, 3000),
        ]
        out = translate_captions(
            captions,
            LIMITS[LATIN],
            lambda t: f"[en] {t}",
            target_is_latin=True,
        )
        self.assertEqual([c.start_ms for c in out], [0, 1600])
        self.assertEqual([c.end_ms for c in out], [1200, 3000])
        self.assertTrue(all(c.text.startswith("[en]") for c in out))


if __name__ == "__main__":
    unittest.main()
