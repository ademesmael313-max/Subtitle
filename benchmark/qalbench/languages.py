"""Launch languages and the per-language facts the harness depends on.

Adding a language to the product is a configuration change: add a
``LanguageSpec`` here, add its provider codes below, and add normalization
rules only if the script needs them.  No scoring code changes.

``provider_codes`` maps a provider name to the language tag that provider
documents.  ``None`` means *not documented as supported* -- the runner will
skip the candidate with an explicit reason instead of silently sending the
wrong locale (which is the most common way a benchmark lies to you).
"""

from __future__ import annotations

from dataclasses import dataclass, field


@dataclass(frozen=True)
class LanguageSpec:
    code: str  # ISO 639-3, used as the manifest key
    bcp47: str  # canonical BCP-47 tag for the product
    name: str
    native_name: str
    script: str  # "ethiopic" | "latin"
    # Amharic has homophone glyph pairs (e.g. ሀ/ሐ/ኀ/ኸ).  Tigrinya does not,
    # so folding must never be enabled for it.
    ethiopic_homophone_fold: bool
    # Oromo and Somali write ejective consonants with an apostrophe (ph, xh, c').
    keeps_intraword_apostrophe: bool
    provider_codes: dict[str, str | None] = field(default_factory=dict)
    notes: str = ""

    @property
    def is_ethiopic(self) -> bool:
        return self.script == "ethiopic"


LANGUAGES: dict[str, LanguageSpec] = {
    "am": LanguageSpec(
        code="am",
        bcp47="am-ET",
        name="Amharic",
        native_name="አማርኛ",
        script="ethiopic",
        ethiopic_homophone_fold=True,
        keeps_intraword_apostrophe=False,
        provider_codes={
            # Google Cloud STT v2 documents am-ET on chirp and chirp_2.
            "google": "am-ET",
            # Azure documents am-ET for fast transcription with word timestamps.
            "azure": "am-ET",
            # Deepgram added a monolingual Amharic Nova-3 model (am) in Nov 2026.
            "deepgram": "am",
            "openai": "am",
            # AssemblyAI Universal-2 lists Amharic, in its >50% WER accuracy band.
            "assemblyai": "am",
            # Addis AI Scribe: vendor documents Amharic as its default language.
            "addis": "am",
            # ElevenLabs Scribe v2/v3 lists Amharic (amh).
            "elevenlabs": "amh",
        },
        notes="Ge'ez script; wordspace ፡ separates words; numerals often Ethiopic.",
    ),
    "om": LanguageSpec(
        code="om",
        bcp47="om-ET",
        name="Afaan Oromo",
        native_name="Afaan Oromoo",
        script="latin",
        ethiopic_homophone_fold=False,
        keeps_intraword_apostrophe=True,
        provider_codes={
            "google": "om-ET",
            "azure": None,
            "deepgram": None,
            "openai": None,
            "assemblyai": None,
            "addis": "om",
            "elevenlabs": None,
        },
        notes="Latin script with apostrophe ejectives; do not strip intraword '.'.",
    ),
    "ti": LanguageSpec(
        code="ti",
        bcp47="ti-ET",
        name="Tigrinya",
        native_name="ትግርኛ",
        script="ethiopic",
        ethiopic_homophone_fold=False,
        keeps_intraword_apostrophe=False,
        provider_codes={
            "google": None,
            "azure": None,
            "deepgram": None,
            "openai": None,
            "assemblyai": None,
            "addis": "ti",
            "elevenlabs": None,
        },
        notes="Ge'ez script; homophone glyphs are distinct phonemes, never fold.",
    ),
    "so": LanguageSpec(
        code="so",
        bcp47="so-SO",
        name="Somali",
        native_name="Soomaali",
        script="latin",
        ethiopic_homophone_fold=False,
        keeps_intraword_apostrophe=False,
        provider_codes={
            "google": "so-SO",
            "azure": "so-SO",
            "deepgram": None,
            "openai": "so",
            "assemblyai": "so",
            "addis": None,
            # ElevenLabs Scribe v2/v3 lists Somali (som).
            "elevenlabs": "som",
        },
        notes="Latin script; Latin-script English borrowings are common.",
    ),
    "en": LanguageSpec(
        code="en",
        bcp47="en-US",
        name="English",
        native_name="English",
        script="latin",
        ethiopic_homophone_fold=False,
        keeps_intraword_apostrophe=False,
        provider_codes={
            "google": "en-US",
            "azure": "en-US",
            "deepgram": "en",
            "openai": "en",
            "assemblyai": "en",
            "addis": "en",
            "elevenlabs": "eng",
        },
        notes="Control language: anchors cross-provider comparability.",
    ),
}

LAUNCH_LANGUAGES: tuple[str, ...] = tuple(LANGUAGES)


def get_language(code: str) -> LanguageSpec:
    try:
        return LANGUAGES[code]
    except KeyError:
        raise KeyError(
            f"unsupported language {code!r}; known: {', '.join(sorted(LANGUAGES))}"
        ) from None


def provider_code(language: str, provider: str) -> str | None:
    """Return the provider's documented tag, or None when unsupported."""
    return get_language(language).provider_codes.get(provider)
