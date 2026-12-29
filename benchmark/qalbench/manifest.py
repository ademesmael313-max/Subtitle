"""Dataset manifest: schema, loading and validation.

A manifest is the contract between the data and every metric.  It records, per
clip: where the audio is, which language is spoken, how long it is, the licence
and source (so a score can never be traced back to an unlicensed clip), and the
reference transcript either as words with timestamps or as segments.

Reference kinds
---------------
``words``
    Word-level reference with optional ``start``/``end`` seconds.  Enables
    timestamp accuracy metrics.
``segments``
    Segment-level reference (utterance start/end + text).  Timestamp accuracy
    is then measured as segment-boundary error and speech-time coverage, which
    is weaker evidence and is reported as such.
"""

from __future__ import annotations

import json
import os
from dataclasses import dataclass, field
from pathlib import Path

from .languages import LANGUAGES

MANIFEST_VERSION = 1
SPLITS = ("dev", "test", "all")


@dataclass
class RefWord:
    text: str
    start: float | None = None
    end: float | None = None
    confidence: float | None = None


@dataclass
class RefSegment:
    start: float
    end: float
    text: str


@dataclass
class Reference:
    kind: str  # "words" | "segments"
    text: str
    words: list[RefWord] = field(default_factory=list)
    segments: list[RefSegment] = field(default_factory=list)

    @property
    def has_word_timestamps(self) -> bool:
        return bool(self.words) and all(w.start is not None and w.end is not None for w in self.words)

    @property
    def has_segment_timestamps(self) -> bool:
        return bool(self.segments)


@dataclass
class Clip:
    id: str
    path: Path
    language: str
    duration_s: float
    license: str
    source: str
    split: str
    reference: Reference
    speakers: int | None = None
    tags: list[str] = field(default_factory=list)

    @property
    def audio_seconds(self) -> float:
        return self.duration_s


@dataclass
class Manifest:
    path: Path
    clips: list[Clip]
    version: int = MANIFEST_VERSION
    name: str = ""
    notes: str = ""

    def for_language(self, language: str) -> list[Clip]:
        return [c for c in self.clips if c.language == language]

    def for_split(self, split: str) -> list[Clip]:
        if split == "all":
            return list(self.clips)
        return [c for c in self.clips if c.split == split]

    @property
    def languages(self) -> list[str]:
        return sorted({c.language for c in self.clips})


class ManifestError(ValueError):
    """Raised when a manifest is structurally or semantically invalid."""


def _require(mapping: dict, key: str, where: str):
    if key not in mapping or mapping[key] in (None, ""):
        raise ManifestError(f"{where}: missing required field {key!r}")
    return mapping[key]


def _parse_words(raw: list, where: str) -> list[RefWord]:
    words: list[RefWord] = []
    for i, item in enumerate(raw):
        if not isinstance(item, dict) or "text" not in item:
            raise ManifestError(f"{where}.words[{i}]: expected an object with 'text'")
        words.append(
            RefWord(
                text=str(item["text"]),
                start=_optional_float(item.get("start"), f"{where}.words[{i}].start"),
                end=_optional_float(item.get("end"), f"{where}.words[{i}].end"),
                confidence=_optional_float(item.get("confidence"), f"{where}.words[{i}].confidence"),
            )
        )
    return words


def _parse_segments(raw: list, where: str) -> list[RefSegment]:
    segments: list[RefSegment] = []
    for i, item in enumerate(raw):
        if not isinstance(item, dict):
            raise ManifestError(f"{where}.segments[{i}]: expected an object")
        start = _optional_float(item.get("start"), f"{where}.segments[{i}].start")
        end = _optional_float(item.get("end"), f"{where}.segments[{i}].end")
        if start is None or end is None:
            raise ManifestError(f"{where}.segments[{i}]: 'start' and 'end' are required")
        if end <= start:
            raise ManifestError(f"{where}.segments[{i}]: end must be greater than start")
        segments.append(RefSegment(start=start, end=end, text=str(item.get("text", ""))))
    return segments


def _optional_float(value, where: str) -> float | None:
    if value is None:
        return None
    try:
        return float(value)
    except (TypeError, ValueError):
        raise ManifestError(f"{where}: expected a number, got {value!r}") from None


def load_manifest(path: str | Path, *, allow_missing_audio: bool = False) -> Manifest:
    """Load and validate a manifest.  ``allow_missing_audio`` is for CI."""
    manifest_path = Path(path)
    try:
        raw = json.loads(manifest_path.read_text(encoding="utf-8"))
    except FileNotFoundError:
        raise ManifestError(f"manifest not found: {manifest_path}") from None
    except json.JSONDecodeError as exc:
        raise ManifestError(f"manifest is not valid JSON: {exc}") from None
    if not isinstance(raw, dict) or "clips" not in raw:
        raise ManifestError("manifest must be an object with a 'clips' array")
    clips: list[Clip] = []
    seen: set[str] = set()
    for i, item in enumerate(raw["clips"]):
        where = f"clips[{i}]"
        if not isinstance(item, dict):
            raise ManifestError(f"{where}: expected an object")
        clip_id = str(_require(item, "id", where))
        if clip_id in seen:
            raise ManifestError(f"{where}: duplicate clip id {clip_id!r}")
        seen.add(clip_id)
        language = str(_require(item, "language", where))
        if language not in LANGUAGES:
            raise ManifestError(f"{where}: unsupported language {language!r}")
        duration = _optional_float(_require(item, "duration_s", where), f"{where}.duration_s")
        if duration is None or duration <= 0:
            raise ManifestError(f"{where}: duration_s must be a positive number")
        audio = Path(str(_require(item, "path", where)))
        if not audio.is_absolute():
            audio = (manifest_path.parent / audio).resolve()
        if not allow_missing_audio and not audio.exists():
            raise ManifestError(f"{where}: audio file not found: {audio}")
        ref_raw = _require(item, "reference", where)
        if not isinstance(ref_raw, dict):
            raise ManifestError(f"{where}.reference: expected an object")
        kind = str(_require(ref_raw, "kind", f"{where}.reference"))
        if kind not in ("words", "segments"):
            raise ManifestError(f"{where}.reference.kind: expected 'words' or 'segments'")
        text = str(ref_raw.get("text") or "").strip()
        words = _parse_words(ref_raw.get("words") or [], f"{where}.reference")
        segments = _parse_segments(ref_raw.get("segments") or [], f"{where}.reference")
        if kind == "words" and not words:
            raise ManifestError(f"{where}.reference: kind 'words' requires at least one word")
        if kind == "segments" and not segments:
            raise ManifestError(f"{where}.reference: kind 'segments' requires at least one segment")
        if kind == "words":
            joined = " ".join(w.text for w in words).strip()
            text = text or joined
        else:
            text = text or " ".join(s.text for s in segments).strip()
        if not text:
            raise ManifestError(f"{where}.reference: reference text is empty")
        for word in words:
            if word.start is not None and word.end is not None and word.end < word.start:
                raise ManifestError(f"{where}.reference: word end precedes start")
        for seg in segments:
            if seg.end > duration + 0.5:
                raise ManifestError(f"{where}.reference: segment end exceeds clip duration")
        split = str(item.get("split", "all"))
        if split not in SPLITS:
            raise ManifestError(f"{where}.split: expected one of {SPLITS}")
        clips.append(
            Clip(
                id=clip_id,
                path=audio,
                language=language,
                duration_s=duration,
                license=str(_require(item, "license", where)),
                source=str(_require(item, "source", where)),
                split=split,
                reference=Reference(kind=kind, text=text, words=words, segments=segments),
                speakers=item.get("speakers"),
                tags=list(item.get("tags") or []),
            )
        )
    if not clips:
        raise ManifestError("manifest contains no clips")
    return Manifest(
        path=manifest_path,
        clips=clips,
        version=int(raw.get("version", MANIFEST_VERSION)),
        name=str(raw.get("name", "")),
        notes=str(raw.get("notes", "")),
    )


def dump_manifest(manifest: Manifest, path: str | Path) -> None:
    """Write a manifest back to JSON (used by fixture generation)."""
    target = Path(path)
    payload = {
        "version": manifest.version,
        "name": manifest.name,
        "notes": manifest.notes,
        "clips": [
            {
                "id": c.id,
                "path": os.path.relpath(c.path, target.parent),
                "language": c.language,
                "duration_s": round(c.duration_s, 3),
                "license": c.license,
                "source": c.source,
                "split": c.split,
                "speakers": c.speakers,
                "tags": c.tags,
                "reference": {
                    "kind": c.reference.kind,
                    "text": c.reference.text,
                    **(
                        {
                            "words": [
                                {
                                    "text": w.text,
                                    "start": w.start,
                                    "end": w.end,
                                    "confidence": w.confidence,
                                }
                                for w in c.reference.words
                            ]
                        }
                        if c.reference.kind == "words"
                        else {
                            "segments": [
                                {"start": s.start, "end": s.end, "text": s.text}
                                for s in c.reference.segments
                            ]
                        }
                    ),
                },
            }
            for c in manifest.clips
        ],
    }
    target.write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")
