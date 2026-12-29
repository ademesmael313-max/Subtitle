"""Per-language provider selection and fallback."""

from __future__ import annotations

import unittest

from qalapi.providers.base import Capabilities
from qalapi.providers.dryrun import DryRunStt, DryRunTranslation
from qalapi.providers.router import ProviderRouter, RoutingTable


class NoTimestamps:
    def __init__(self):
        self.capabilities = Capabilities("notimestamps", word_timestamps=False, confidence=False, punctuation=True)

    def supports(self, language: str) -> bool:
        return True

    def transcribe(self, audio, language, *, request_id, timeout_s=300.0):
        raise AssertionError("should never be selected")


class AmharicOnly:
    def __init__(self):
        self.capabilities = Capabilities("amharic_only", word_timestamps=True, confidence=True, punctuation=False)

    def supports(self, language: str) -> bool:
        return language == "am"

    def transcribe(self, audio, language, *, request_id, timeout_s=300.0):
        raise AssertionError("should never be selected")


def table(**raw) -> RoutingTable:
    return RoutingTable.from_mapping(raw)


class SttRoutingTest(unittest.TestCase):
    def test_language_specific_provider_wins(self):
        router = ProviderRouter(
            table(stt={"am": [{"provider": "amharic_only"}]}),
            {"amharic_only": AmharicOnly(), "dryrun": DryRunStt()},
        )
        names = [n for n, _p, _m in router.stt_candidates("am")]
        self.assertEqual(names[0], "amharic_only")

    def test_provider_without_word_timestamps_is_skipped(self):
        router = ProviderRouter(
            table(stt={"en": [{"provider": "notimestamps"}, {"provider": "dryrun"}]}),
            {"notimestamps": NoTimestamps(), "dryrun": DryRunStt()},
        )
        names = [n for n, _p, _m in router.stt_candidates("en")]
        self.assertNotIn("notimestamps", names)
        self.assertIn("dryrun", names)

    def test_falls_back_to_default_when_language_is_unconfigured(self):
        router = ProviderRouter(table(default_stt=["dryrun"]), {"dryrun": DryRunStt()})
        names = [n for n, _p, _m in router.stt_candidates("ti")]
        self.assertEqual(names, ["dryrun"])

    def test_missing_provider_is_skipped_not_raised(self):
        router = ProviderRouter(
            table(stt={"am": [{"provider": "ghost"}, {"provider": "dryrun"}]}),
            {"dryrun": DryRunStt()},
        )
        names = [n for n, _p, _m in router.stt_candidates("am")]
        self.assertEqual(names, ["dryrun"])

    def test_disabled_entry_is_ignored(self):
        router = ProviderRouter(
            table(stt={"am": [{"provider": "dryrun", "enabled": False}]}),
            {"dryrun": DryRunStt()},
        )
        self.assertEqual(router.stt_candidates("am"), [])


class TranslationRoutingTest(unittest.TestCase):
    def test_routes_by_target_language(self):
        router = ProviderRouter(
            table(translation={"en": [{"provider": "dryrun_translation"}]}),
            {"dryrun_translation": DryRunTranslation()},
        )
        self.assertEqual([n for n, _p in router.translation_candidates("am", "en")], ["dryrun_translation"])

    def test_wildcard_target_is_used_when_specific_is_absent(self):
        router = ProviderRouter(
            table(translation={"*": [{"provider": "dryrun_translation"}]}),
            {"dryrun_translation": DryRunTranslation()},
        )
        self.assertEqual([n for n, _p in router.translation_candidates("am", "ti")], ["dryrun_translation"])

    def test_provider_that_cannot_handle_the_pair_is_skipped(self):
        class EnglishOnly:
            def __init__(self):
                self.capabilities = Capabilities("english_only", False, False, True)

            def supports(self, source, target):
                return target == "en"

        router = ProviderRouter(
            table(translation={"*": [{"provider": "english_only"}, {"provider": "dryrun_translation"}]}),
            {"english_only": EnglishOnly(), "dryrun_translation": DryRunTranslation()},
        )
        self.assertEqual([n for n, _p in router.translation_candidates("am", "ti")], ["dryrun_translation"])


if __name__ == "__main__":
    unittest.main()
