"""Offline demo fixture: generated tone clips + a manifest.

Real benchmark data is licensed creator footage (see docs/benchmark/DATA_PLAN.md).
This fixture exists so the whole pipeline -- run, score, report, recommend --
can be exercised end to end with no network and no third-party audio.  It is
never used to make a provider decision.
"""

from __future__ import annotations

import json
import math
import struct
import wave
from pathlib import Path

from .manifest import Manifest, load_manifest
from .normalize import tokenize

SAMPLE_RATE = 16000

DEMO_TEXT = {
    "am": "ሰላም፣ ይህ የምሁል ሙከራ ነው። ቃላት በትክክል ይነበቡ።",
    "om": "Akkam bultan, kun qorannoof. Jechaale sirriitti dubbisuu qabu.",
    "ti": "ሰላም፣ እዚ ናይ ምሁላት ፈተነ እዩ። ቃላት ብሕጂ ክነብብ እቶም።",
    "so": "Salaan, tani waa tijaabo. Ereymaxa si sax ah loo akhriyaa.",
    "en": "Hello, this is a benchmark clip. The words should be recognised correctly.",
}


def write_tone_wav(path: Path, seconds: float, frequency: float = 220.0) -> None:
    """Write a quiet sine tone so the file is a real, decodable audio asset."""
    path.parent.mkdir(parents=True, exist_ok=True)
    frames = int(seconds * SAMPLE_RATE)
    with wave.open(str(path), "wb") as handle:
        handle.setnchannels(1)
        handle.setsampwidth(2)
        handle.setframerate(SAMPLE_RATE)
        for index in range(frames):
            envelope = min(1.0, index / (SAMPLE_RATE * 0.05), (frames - index) / (SAMPLE_RATE * 0.05))
            value = int(6000 * envelope * math.sin(2 * math.pi * frequency * index / SAMPLE_RATE))
            handle.writeframes(struct.pack("<h", value))


def build_demo_manifest(out_dir: str | Path, *, seconds_per_clip: float = 6.0, per_language: int = 2) -> Manifest:
    """Create a small manifest with word-level references for every language."""
    from .manifest import Clip, Reference, RefWord

    root = Path(out_dir)
    clips: list[Clip] = []
    for language, text in DEMO_TEXT.items():
        tokens = tokenize(text, language)
        for index in range(per_language):
            clip_id = f"demo-{language}-{index:02d}"
            audio = root / "clips" / f"{clip_id}.wav"
            write_tone_wav(audio, seconds_per_clip, frequency=180.0 + 20 * index)
            words = []
            step = seconds_per_clip / max(len(tokens), 1)
            for token_index, token in enumerate(tokens):
                words.append(
                    RefWord(
                        text=token,
                        start=round(token_index * step, 3),
                        end=round((token_index + 1) * step, 3),
                        confidence=0.9,
                    )
                )
            clips.append(
                Clip(
                    id=clip_id,
                    path=audio.resolve(),
                    language=language,
                    duration_s=seconds_per_clip,
                    license="CC0-1.0 (generated)",
                    source="qalbench demo fixture (synthetic tone)",
                    split="dev" if index == 0 else "test",
                    reference=Reference(kind="words", text=text, words=words),
                    speakers=1,
                    tags=["demo", "synthetic"],
                )
            )
    manifest = Manifest(path=root / "manifest.json", clips=clips, name="qalbench demo fixture")
    (root).mkdir(parents=True, exist_ok=True)
    from .manifest import dump_manifest

    dump_manifest(manifest, manifest.path)
    return manifest


def load_demo_manifest(out_dir: str | Path) -> Manifest:
    return load_manifest(Path(out_dir) / "manifest.json")


def demo_fixture_summary(out_dir: str | Path) -> dict:
    manifest = load_manifest(Path(out_dir) / "manifest.json", allow_missing_audio=True)
    return {
        "clips": len(manifest.clips),
        "languages": manifest.languages,
        "minutes": round(sum(c.duration_s for c in manifest.clips) / 60.0, 2),
    }


def write_fixture_note(path: str | Path) -> None:
    note = {
        "purpose": "synthetic fixture for pipeline smoke tests only",
        "not_for": "provider selection, accuracy claims, or customer-facing benchmarks",
        "audio": "generated sine tones with word-level reference timing",
        "regenerate": "python -m qalbench smoke --out <dir>",
    }
    Path(path).write_text(json.dumps(note, indent=2), encoding="utf-8")
