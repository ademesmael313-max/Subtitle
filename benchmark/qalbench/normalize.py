"""Script-aware text normalization for scoring.

Why this exists: a naive ``lower().strip(string.punctuation)`` pipeline
silently destroys Amharic.  Ethiopic uses the wordspace ``፡`` (U+1361) between
words, its own punctuation block, its own digits, and Amharic has several
homophone glyph pairs that different ASR engines spell differently.  Oromo and
Somali use the apostrophe as a *letter*, so stripping punctuation merges words.

Two normalizations are produced for every transcript:

``strict``
    The metric that ships.  Case, punctuation and whitespace are normalized;
    nothing that could hide a real recognition difference is folded.

``relaxed``
    Strict plus number folding (``2024`` == ``<num>``) and, for Amharic only,
    homophone glyph folding.  Reported next to strict so a large gap is
    visible instead of being averaged away.
"""

from __future__ import annotations

import re
import unicodedata
from dataclasses import dataclass

from .languages import LanguageSpec, get_language

ETHIOPIC_WORDSPACE = "\u1361"  # ፡
ETHIOPIC_PUNCTUATION = {chr(cp) for cp in range(0x1360, 0x1369)}

# Amharic homophone glyph groups.  Each group collapses to its first member.
# Disabled for Tigrinya, where these glyphs are distinct phonemes.
_AMHARIC_HOMOPHONE_GROUPS: tuple[tuple[str, ...], ...] = (
    ("\u1200", "\u1210", "\u1280", "\u12B8", "\u12B9"),  # ሀ ሐ ኀ ኸ ኹ  -> /h/
    ("\u1230", "\u1220", "\u1238"),  # ሰ ሠ ሸ                    -> /s/
    ("\u12A0", "\u1250"),  # አ ዐ
    ("\u12A1", "\u1251"),  # ኡ ዑ
    ("\u12A2", "\u1252"),  # ኢ ዒ
    ("\u12A3", "\u1253"),  # ኣ ዓ
    ("\u12A4", "\u1254"),  # ኤ ዔ
    ("\u12A5", "\u1255"),  # እ ዕ
    ("\u12A6", "\u1256"),  # ኦ ዖ
    ("\u12A7", "\u1257"),  # ኧ ዗
    ("\u1338", "\u1340"),  # ጸ ፀ
)

_AMHARIC_FOLD_TABLE: dict[int, str] = {}
for _group in _AMHARIC_HOMOPHONE_GROUPS:
    for _variant in _group[1:]:
        _AMHARIC_FOLD_TABLE[ord(_variant)] = _group[0]

# Ethiopic digits: U+1369..U+1371 are 1..9, U+1372..U+137A are 10..90,
# U+137B is 100 and U+137C is 10,000.  Composite numbers are additive in
# Ethiopic (፲፻ = 1000); we concatenate values, which is exact for single
# digits and tens and approximate for composites.  References should prefer
# Arabic digits; the limitation is documented rather than hidden.
_ETHIOPIC_DIGITS: dict[int, str] = {}
for _i in range(9):
    _ETHIOPIC_DIGITS[0x1369 + _i] = str(_i + 1)
for _i in range(9):
    _ETHIOPIC_DIGITS[0x1372 + _i] = str((_i + 1) * 10)
_ETHIOPIC_DIGITS[0x137B] = "100"
_ETHIOPIC_DIGITS[0x137C] = "10000"

_APOSTROPHES = str.maketrans({"\u2019": "'", "\u02BC": "'", "\u02BE": "'", "\u02BB": "'"})

_NUMBER_RE = re.compile(r"\d+(?:[.,:]\d+)*")
_WS_RE = re.compile(r"\s+")


@dataclass(frozen=True)
class NormalizeConfig:
    casefold: bool = True
    strip_punctuation: bool = True
    fold_ethiopic_homophones: bool = True
    collapse_numbers: bool = False
    keep_intraword_apostrophe: bool = True
    strip_combining_marks: bool = False


# Strict is the metric that ships: nothing that could hide a recognition
# difference is folded.  Relaxed is reported alongside it.
STRICT = NormalizeConfig(fold_ethiopic_homophones=False)
RELAXED = NormalizeConfig(fold_ethiopic_homophones=True, collapse_numbers=True)


def _fold_ethiopic(text: str, spec: LanguageSpec, config: NormalizeConfig) -> str:
    if not (spec.is_ethiopic and config.fold_ethiopic_homophones and spec.ethiopic_homophone_fold):
        return text
    return text.translate(_AMHARIC_FOLD_TABLE)


def _ethiopic_digits_to_ascii(text: str) -> str:
    """Convert runs of Ethiopic digits using the additive value system.

    Ethiopic numerals multiply a unit by the next higher digit (፲፻ = 10 x 100),
    so a plain character translation would turn 2035 into "20100305".
    """
    out: list[str] = []
    run: list[int] = []

    def flush() -> None:
        if not run:
            return
        total = 0
        current = 0
        for value in run:
            if value < 100:
                current += value
            else:
                current = (current or 1) * value
        out.append(str(total + current))
        run.clear()

    for ch in text:
        value = _ETHIOPIC_DIGITS.get(ord(ch))
        if value is None:
            flush()
            out.append(ch)
        else:
            run.append(int(value))
    flush()
    return "".join(out)


def _strip_format_chars(text: str) -> str:
    return "".join(ch for ch in text if unicodedata.category(ch) != "Cf")


def _clean_punctuation(text: str, spec: LanguageSpec, config: NormalizeConfig) -> str:
    if not config.strip_punctuation:
        return text
    out: list[str] = []
    for idx, ch in enumerate(text):
        if ch.isalnum() or ch.isspace():
            out.append(ch)
            continue
        if (
            ch == "'"
            and config.keep_intraword_apostrophe
            and (spec.keeps_intraword_apostrophe or spec.script == "latin")
            and 0 < idx < len(text) - 1
            and text[idx - 1].isalnum()
            and text[idx + 1].isalnum()
        ):
            out.append(ch)
            continue
        out.append(" ")
    return "".join(out)


def normalize_text(
    text: str,
    language: str | LanguageSpec,
    config: NormalizeConfig = STRICT,
) -> str:
    """Normalize one transcript for comparison.  Never raises on bad input."""
    spec = language if isinstance(language, LanguageSpec) else get_language(language)
    if not text:
        return ""
    normalized = unicodedata.normalize("NFC", text)
    normalized = _strip_format_chars(normalized)
    normalized = normalized.translate(_APOSTROPHES)
    normalized = _ethiopic_digits_to_ascii(normalized)
    normalized = "".join(" " if ch in ETHIOPIC_PUNCTUATION else ch for ch in normalized)
    normalized = _fold_ethiopic(normalized, spec, config)
    if config.strip_combining_marks:
        normalized = "".join(
            ch for ch in normalized if unicodedata.category(ch) != "Mn"
        )
    if config.casefold and spec.script == "latin":
        normalized = normalized.lower()
    normalized = _clean_punctuation(normalized, spec, config)
    if config.collapse_numbers:
        normalized = _NUMBER_RE.sub(" <num> ", normalized)
    return _WS_RE.sub(" ", normalized).strip()


def tokenize(
    text: str,
    language: str | LanguageSpec,
    config: NormalizeConfig = STRICT,
) -> list[str]:
    normalized = normalize_text(text, language, config)
    return normalized.split() if normalized else []


def normalize_pair(
    reference: str, hypothesis: str, language: str | LanguageSpec, config: NormalizeConfig = STRICT
) -> tuple[list[str], list[str]]:
    return tokenize(reference, language, config), tokenize(hypothesis, language, config)
