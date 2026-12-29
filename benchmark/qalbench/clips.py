"""Build a manifest from the ``clips/<language>/`` directory layout.

Layout (as used by the product's benchmark instructions)::

    clips/am/market.wav
    clips/am/market.txt              # reference transcript, one line or several
    clips/am/market.words.json       # optional word-level timings

``market.words.json`` is either a bare list or ``{"words": [...]}`` where each
entry is ``{"text": ..., "start": seconds, "end": seconds}``.  Without it the
clip is segment-level, which the recommendation gates treat as weaker evidence.
"""

from __future__ import annotations

import json
import subprocess
import wave
from pathlib import Path

from .languages import LANGUAGES
from .manifest import Clip, Manifest, Reference, RefSegment, RefWord

AUDIO_SUFFIXES = {".wav", ".mp3", ".m4a", ".ogg", ".opus", ".flac", ".webm", ".aac"}


def _audio_duration(path: Path, fallback: float | None = None) -> float | None:
    """Real audio duration when the file is readable, else the word-timing fallback."""
    if path.suffix.lower() == ".wav":
        try:
            with wave.open(str(path), "rb") as handle:
                frames = handle.getnframes()
                rate = handle.getframerate()
                if rate:
                    return frames / float(rate)
        except (wave.Error, EOFError):
            pass
    try:
        result = subprocess.run(
            ["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "json", str(path)],
            capture_output=True,
            text=True,
            timeout=30,
            check=True,
        )
        return float(json.loads(result.stdout)["format"]["duration"])
    except (FileNotFoundError, subprocess.CalledProcessError, subprocess.TimeoutExpired, ValueError, KeyError):
        return fallback


def _parse_words(payload) -> list[RefWord]:
    raw = payload.get("words") if isinstance(payload, dict) else payload
    words: list[RefWord] = []
    for item in raw or []:
        if not isinstance(item, dict) or "text" not in item:
            continue
        words.append(
            RefWord(
                text=str(item["text"]),
                start=_as_float(item.get("start")),
                end=_as_float(item.get("end")),
                confidence=_as_float(item.get("confidence")),
            )
        )
    return words


def _as_float(value) -> float | None:
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


def build_manifest_from_clips(
    clips_dir: str | Path,
    *,
    license: str,
    source: str,
    languages: list[str] | None = None,
    dev_ratio: float = 0.8,
) -> tuple[Manifest, list[str]]:
    root = Path(clips_dir)
    if not root.is_dir():
        raise SystemExit(f"clips directory not found: {root}")
    explicit_languages = languages is not None
    wanted = set(languages) if languages else set(LANGUAGES)
    unknown = wanted - set(LANGUAGES)
    if unknown:
        raise SystemExit(f"unknown language folder(s): {', '.join(sorted(unknown))}")
    clips: list[Clip] = []
    warnings: list[str] = []
    for language in sorted(wanted):
        folder = root / language
        if not folder.is_dir():
            if explicit_languages:
                warnings.append(f"{language}: no folder {folder}, skipped")
            continue
        audio_files = sorted(
            p for p in folder.iterdir() if p.is_file() and p.suffix.lower() in AUDIO_SUFFIXES
        )
        if not audio_files:
            warnings.append(f"{language}: no audio files in {folder}, skipped")
            continue
        for index, audio in enumerate(audio_files):
            transcript_path = audio.with_suffix(".txt")
            if not transcript_path.exists():
                warnings.append(f"{language}/{audio.name}: missing {transcript_path.name}, skipped")
                continue
            text = transcript_path.read_text(encoding="utf-8").strip()
            if not text:
                warnings.append(f"{language}/{audio.name}: empty transcript, skipped")
                continue
            words_path = audio.with_suffix(".words.json")
            words: list[RefWord] = []
            if words_path.exists():
                try:
                    words = _parse_words(json.loads(words_path.read_text(encoding="utf-8")))
                except json.JSONDecodeError as exc:
                    warnings.append(f"{language}/{words_path.name}: invalid JSON ({exc}); using segments")
            fallback_duration = max((w.end for w in words if w.end is not None), default=None)
            duration = _audio_duration(audio, fallback_duration)
            if duration is None:
                raise SystemExit(
                    f"cannot determine duration of {audio}: install ffprobe, use .wav, or add "
                    f"{audio.stem}.words.json with word timings"
                )
            if words and all(w.start is not None and w.end is not None for w in words):
                reference = Reference(kind="words", text=text, words=words)
            else:
                reference = Reference(
                    kind="segments", text=text, segments=[RefSegment(0.0, duration, text)]
                )
                if words:
                    warnings.append(
                        f"{language}/{audio.name}: word timings incomplete; scored as segments"
                    )
            # Deterministic dev/test split so reruns are comparable.
            split = "test" if (index % max(1, round(1 / max(1e-6, 1 - dev_ratio)))) == 0 and dev_ratio < 1 else "dev"
            clips.append(
                Clip(
                    id=f"{language}-{audio.stem}",
                    path=audio.resolve(),
                    language=language,
                    duration_s=duration,
                    license=license,
                    source=source,
                    split=split,
                    reference=reference,
                    tags=[],
                )
            )
    if not clips:
        raise SystemExit("no clips found; expected clips/<language>/<name>.wav plus <name>.txt")
    manifest = Manifest(path=root.parent / "manifest.json", clips=clips, name="clips directory")
    return manifest, warnings
