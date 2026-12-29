"""Translate captions without losing their timing.

Two constraints shape this module:

1. **Translate by sentence, not by caption.** A caption is a reading unit; a
   sentence is a meaning unit. Translating caption-by-caption loses pronoun and
   verb agreement across the break, which is exactly the kind of error that makes
   Ethiopic output unusable. So captions are grouped into sentences, translated as
   a unit, then the translation is redistributed back onto the original time
   ranges.
2. **Code-switched English stays as spoken.** Amharic and Oromo speakers routinely
   drop English nouns and phrases into a sentence ("ይህ የ market ነው"). Translating
   those into the target language mangles the meaning the speaker intended. Tokens
   that look English are therefore held out of the translation request and
   re-inserted afterwards.

The glossary is applied by us, not by a provider: Google Cloud Translation does not
support glossaries for Oromo or Tigrinya at all, and DeepL does not cover Tigrinya,
so a glossary that depends on the vendor silently stops working for the languages
this app is built for. Applying it here makes it uniform and testable.
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field

from .captions import Caption, CaptionLimits, _ends_sentence

# Tokens that are kept verbatim: Latin-script words inside a non-Latin sentence.
LATIN_TOKEN = re.compile(r"[A-Za-z][A-Za-z'’\-]*")
ETHIOPIC_RANGE = re.compile(r"[\u1200-\u137F\u1380-\u139F\u2D80-\u2DDF\uAB00-\uAB2F]")


def looks_ethiopic(text: str) -> bool:
    return bool(ETHIOPIC_RANGE.search(text))


@dataclass
class Glossary:
    """User-maintained source term → target term map, applied on both sides."""

    entries: dict[str, str] = field(default_factory=dict)

    def apply(self, text: str) -> str:
        for source in sorted(self.entries, key=len, reverse=True):
            target = self.entries[source]
            pattern = re.compile(re.escape(source), re.IGNORECASE)
            text = pattern.sub(lambda _m: target, text)
        return text

    def __len__(self) -> int:
        return len(self.entries)


def hold_out_code_switches(text: str, target_is_latin: bool) -> tuple[str, list[str]]:
    """Replace English-looking tokens with placeholders; return them for reinsertion."""
    if target_is_latin:
        return text, []
    held: list[str] = []

    def replace(match: re.Match[str]) -> str:
        held.append(match.group(0))
        return f"\u0001{len(held) - 1}\u0001"

    return LATIN_TOKEN.sub(replace, text), held


def reinsert_code_switches(text: str, held: list[str]) -> str:
    def replace(match: re.Match[str]) -> str:
        index = int(match.group(1))
        return held[index] if index < len(held) else match.group(0)

    return re.sub(r"\u0001(\d+)\u0001", replace, text)


def group_sentences(
    captions: list[Caption],
    limits: CaptionLimits,
    pause_split_ms: int = 400,
) -> list[list[Caption]]:
    """Group captions into translation units using pauses, not punctuation.

    A sentence ends at a pause of at least ``pause_split_ms`` or when the caption
    ends with terminal punctuation (only if a provider supplied any). Without
    punctuation the grouping is driven entirely by pauses and length, so the
    translation context is still a phrase or a clause rather than a single line.
    """
    groups: list[list[Caption]] = []
    current: list[Caption] = []
    for i, caption in enumerate(captions):
        current.append(caption)
        gap = captions[i + 1].start_ms - caption.end_ms if i + 1 < len(captions) else 0
        if gap >= pause_split_ms or _ends_sentence(caption.text):
            groups.append(current)
            current = []
    if current:
        groups.append(current)
    return groups


def redistribute(sentence_captions: list[Caption], translated: str) -> list[str]:
    """Split one translated sentence across the captions that held the source.

    Fragments are allocated by the source captions' share of the sentence's
    characters, which tracks speech duration far better than an equal split:
    long captions get long fragments, short ones get short ones.
    """
    if not sentence_captions:
        return []
    if len(sentence_captions) == 1:
        return [translated.strip()]

    words = translated.split()
    if not words:
        return ["" for _ in sentence_captions]

    weights = [max(1, len(c.text)) for c in sentence_captions]
    total = sum(weights)
    counts = [max(1, round(len(words) * w / total)) for w in weights]
    # Reconcile rounding so the fragments use every word exactly once.
    while sum(counts) > len(words):
        index = max(range(len(counts)), key=lambda i: counts[i] - weights[i])
        if counts[index] <= 1:
            break
        counts[index] -= 1
    while sum(counts) < len(words):
        index = max(range(len(counts)), key=lambda i: weights[i])
        counts[index] += 1

    fragments: list[str] = []
    cursor = 0
    for count in counts:
        fragments.append(" ".join(words[cursor : cursor + count]).strip())
        cursor += count
    if cursor < len(words):
        fragments[-1] = " ".join(words[cursor - counts[-1] :]).strip()
    return fragments


def translate_captions(
    captions: list[Caption],
    limits: CaptionLimits,
    translator,
    glossary: Glossary | None = None,
    target_is_latin: bool = True,
    pause_split_ms: int = 400,
) -> list[Caption]:
    """Produce translated captions aligned to the source timing.

    ``translator`` is any callable ``(text) -> str``; the adapter layer supplies
    one bound to a provider. Keeping it a plain function makes this testable
    without a network.
    """
    glossary = glossary or Glossary()
    out: list[Caption] = []
    for group in group_sentences(captions, limits, pause_split_ms):
        source_text = " ".join(c.text for c in group)
        source_text = glossary.apply(source_text)
        prepared, held = hold_out_code_switches(source_text, target_is_latin)
        translated = translator(prepared)
        translated = reinsert_code_switches(translated, held)
        translated = glossary.apply(translated)
        for caption, fragment in zip(group, redistribute(group, translated)):
            out.append(
                Caption(
                    text=fragment,
                    start_ms=caption.start_ms,
                    end_ms=caption.end_ms,
                    words=caption.words,
                    confidence=caption.confidence,
                    source="translation",
                    stale=caption.edited,
                    edited=False,
                )
            )
    return out


def mark_stale(captions: list[Caption]) -> list[Caption]:
    """Flag translated captions whose source changed underneath them."""
    for caption in captions:
        if caption.source == "translation":
            caption.stale = True
    return captions
