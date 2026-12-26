#!/usr/bin/env python3
"""
One-time script to generate authentic, compact Sarvam Bulbul voice previews and
bundle them directly into android/app/src/main/res/raw/ so the Dristi Android app
plays REAL distinct speaker previews 100% offline with ZERO runtime API calls.

Usage:
    SARVAM_API_KEY="your_key_here" python3 android/scripts/fetch_voice_previews.py

Flags:
    --force     Regenerate clips even if they already exist in res/raw/.
    --codec     Output codec ("mp3" default for tiny APK size, or "wav").

Never commit your API key. This script reads SARVAM_API_KEY from the environment only.
"""

from __future__ import annotations

import argparse
import base64
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

TTS_REST_URL = "https://api.sarvam.ai/text-to-speech"
RAW_DIR = Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "res" / "raw"

# Exact mirror of SarvamVoiceConfig.kt speaker lists (verified against docs.sarvam.ai).
VOICES = [
    # bulbul:v4-flash
    ("bulbul:v4-flash", "v4", "shubh_enhi_ads", "hi-IN", "नमस्ते! मैं शुभ हूँ, दृष्टि की आवाज़।"),
    ("bulbul:v4-flash", "v4", "ishita_enhi_companion", "hi-IN", "नमस्ते! मैं इशिता हूँ, आपकी वॉइस असिस्टेंट।"),
    ("bulbul:v4-flash", "v4", "simran_en_customer", "en-IN", "Hi! I am Simran, ready to help you on Dristi."),
    ("bulbul:v4-flash", "v4", "ishita_hi_devotional", "hi-IN", "नमस्ते, मैं इशिता हूँ। आप मुझसे किसी भी भाषा में बात कर सकते हैं।"),
    # bulbul:v3
    ("bulbul:v3", "v3", "shubh", "hi-IN", "नमस्ते! मैं शुभ हूँ।"),
    ("bulbul:v3", "v3", "aditya", "en-IN", "Hi, I am Aditya on Dristi."),
    ("bulbul:v3", "v3", "rahul", "hi-IN", "नमस्ते! मैं राहुल हूँ।"),
    ("bulbul:v3", "v3", "rohan", "hi-IN", "नमस्ते! मैं रोहन हूँ।"),
    ("bulbul:v3", "v3", "ratan", "en-IN", "Hello, I am Ratan."),
    ("bulbul:v3", "v3", "kabir", "hi-IN", "नमस्ते! मैं कबीर हूँ।"),
    ("bulbul:v3", "v3", "amit", "hi-IN", "नमस्ते! मैं अमित हूँ।"),
    ("bulbul:v3", "v3", "dev", "en-IN", "Hi there, I am Dev."),
    ("bulbul:v3", "v3", "ritu", "hi-IN", "नमस्ते! मैं रितु हूँ।"),
    ("bulbul:v3", "v3", "priya", "hi-IN", "नमस्ते! मैं प्रिया हूँ।"),
    ("bulbul:v3", "v3", "neha", "en-IN", "Hi! I am Neha."),
    ("bulbul:v3", "v3", "simran", "en-IN", "Hello! I am Simran."),
    ("bulbul:v3", "v3", "pooja", "hi-IN", "नमस्ते! मैं पूजा हूँ।"),
    ("bulbul:v3", "v3", "kavya", "hi-IN", "नमस्ते! मैं काव्या हूँ।"),
    ("bulbul:v3", "v3", "ishita", "en-IN", "Hi, I am Ishita."),
    ("bulbul:v3", "v3", "shreya", "en-IN", "Hello, I am Shreya."),
    ("bulbul:v3", "v3", "suhani", "hi-IN", "नमस्ते! मैं सुहानी हूँ।"),
    ("bulbul:v3", "v3", "roopa", "hi-IN", "नमस्ते! मैं रूपा हूँ।"),
]


def sanitize_name(speaker_id: str) -> str:
    return re.sub(r"[^a-z0-9_]", "_", speaker_id.lower())


def fetch_clip(api_key: str, model: str, speaker: str, lang: str, text: str, codec: str) -> bytes:
    payload = {
        "text": text,
        "language_code": lang,
        "model": model,
        "speaker": speaker,
        "speech_sample_rate": 22050,
        "output_audio_codec": codec,
    }
    req = urllib.request.Request(
        TTS_REST_URL,
        data=json.dumps(payload).encode("utf-8"),
        headers={
            "api-subscription-key": api_key,
            "Content-Type": "application/json",
            "Accept": "application/json",
        },
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        body = json.loads(resp.read().decode("utf-8"))
    audios = body.get("audios") or []
    if not audios:
        raise RuntimeError(f"Empty audios array returned for {model}/{speaker}")
    return base64.b64decode(audios[0])


def main() -> int:
    parser = argparse.ArgumentParser(description="Fetch local Sarvam Bulbul voice previews into res/raw/")
    parser.add_argument("--force", action="store_true", help="Overwrite existing preview files")
    parser.add_argument("--codec", choices=["mp3", "wav"], default="mp3", help="Audio format (default: mp3)")
    args = parser.parse_args()

    api_key = os.environ.get("SARVAM_API_KEY", "").strip()
    if not api_key:
        print("Error: SARVAM_API_KEY environment variable is not set.", file=sys.stderr)
        return 1

    RAW_DIR.mkdir(parents=True, exist_ok=True)
    ok = 0
    skipped = 0
    failed = 0

    for model, prefix, speaker, lang, text in VOICES:
        out_path = RAW_DIR / f"preview_{prefix}_{sanitize_name(speaker)}.{args.codec}"
        if out_path.exists() and out_path.stat().st_size > 0 and not args.force:
            print(f"[skip] {out_path.name}")
            skipped += 1
            continue

        try:
            audio_bytes = fetch_clip(api_key, model, speaker, lang, text, args.codec)
            out_path.write_bytes(audio_bytes)
            print(f"[ok]   {out_path.name} ({len(audio_bytes) // 1024} KB)")
            ok += 1
            time.sleep(0.2)
        except urllib.error.HTTPError as e:
            err_body = e.read().decode("utf-8", errors="ignore")[:200]
            print(f"[fail] {model}/{speaker} -> HTTP {e.code}: {err_body}", file=sys.stderr)
            failed += 1
        except Exception as e:
            print(f"[fail] {model}/{speaker} -> {e}", file=sys.stderr)
            failed += 1

    print(f"\nDone: {ok} downloaded, {skipped} skipped, {failed} failed.")
    print(f"Saved to: {RAW_DIR}")
    print("Rebuild and reinstall the APK to bundle these offline previews.")
    return 1 if failed else 0


if __name__ == "__main__":
    raise SystemExit(main())
