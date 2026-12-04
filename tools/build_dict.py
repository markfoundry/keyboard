#!/usr/bin/env python3
"""Builds app/src/main/assets/dict/en_US.bin (+ en_US.whitelist.tsv) from the AOSP LatinIME English wordlist.

Source: android.googlesource.com/platform/packages/inputmethods/LatinIME (Apache-2.0, see NOTICE).
Run:    python3 tools/build_dict.py [--min-freq 60] [--src tmp/en_US_wordlist.combined.gz]

Binary layout (little-endian):
  magic  "KBD1"
  u32    wordCount
  u32    offsets[wordCount + 1]   byte offsets into the blob, entries sorted by key bytes (UTF-8)
  blob   per entry: u8 freq, u8 flags, u8 keyLen, key bytes, [u8 dispLen, display bytes if flags & 2]
  flags  bit0 = offensive (valid word, never suggested), bit1 = display form differs from the key
"""
import argparse
import base64
import gzip
import re
import struct
import sys
import urllib.request
from pathlib import Path

URL = ("https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/refs/heads/main/"
       "dictionaries/en_US_wordlist.combined.gz?format=TEXT")
ROOT = Path(__file__).resolve().parent.parent
WORD_RE = re.compile(r"^ word=(.+?),f=(\d+)(?:,(.*))?$")
SHORTCUT_RE = re.compile(r"^ {2}shortcut=(.+?),f=whitelist$")


def load_lines(src: Path):
    if not src.exists():
        src.parent.mkdir(parents=True, exist_ok=True)
        print(f"downloading {URL}")
        with urllib.request.urlopen(URL, timeout=60) as r:
            src.write_bytes(base64.b64decode(r.read()))
    with gzip.open(src, "rt", encoding="utf-8") as f:
        return f.read().splitlines()


def keep(word: str) -> bool:
    letters = word.replace("'", "")
    return bool(letters) and letters.isalpha() and len(word.encode("utf-8")) <= 40


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--min-freq", type=int, default=60)
    ap.add_argument("--src", type=Path, default=ROOT / "tmp" / "en_US_wordlist.combined.gz")
    ap.add_argument("--out", type=Path, default=ROOT / "app" / "src" / "main" / "assets" / "dict")
    args = ap.parse_args()

    groups: dict[str, list[tuple[str, int, bool]]] = {}
    whitelist: dict[str, str] = {}
    pending_typo = None
    for line in load_lines(args.src):
        m = WORD_RE.match(line)
        if m:
            word, freq, rest = m.group(1), int(m.group(2)), m.group(3) or ""
            if "not_a_word=true" in rest:
                pending_typo = word.lower()
                continue
            pending_typo = None
            if freq >= args.min_freq and keep(word):
                groups.setdefault(word.lower(), []).append((word, freq, "possibly_offensive=true" in rest))
            continue
        s = SHORTCUT_RE.match(line)
        if s and pending_typo and keep(pending_typo) and len(s.group(1)) <= 24:
            whitelist[pending_typo] = s.group(1)

    entries = []
    for key, variants in groups.items():
        freq = max(v[1] for v in variants)
        offensive = any(v[2] for v in variants)
        # Show the lowercase form unless a capitalised form is clearly the more common one ("American", "I").
        lower = [v for v in variants if v[0] == key]
        best = max(variants, key=lambda v: v[1])
        display = lower[0][0] if lower and lower[0][1] >= best[1] else best[0]
        entries.append((key.encode("utf-8"), freq, offensive, display if display != key else None))
    entries.sort(key=lambda e: e[0])

    blob = bytearray()
    offsets = []
    for key, freq, offensive, display in entries:
        offsets.append(len(blob))
        flags = (1 if offensive else 0) | (2 if display else 0)
        blob += bytes((freq, flags, len(key))) + key
        if display:
            d = display.encode("utf-8")
            blob += bytes((len(d),)) + d
    offsets.append(len(blob))

    args.out.mkdir(parents=True, exist_ok=True)
    with open(args.out / "en_US.bin", "wb") as f:
        f.write(b"KBD1" + struct.pack("<I", len(entries)))
        f.write(struct.pack(f"<{len(offsets)}I", *offsets))
        f.write(blob)
    with open(args.out / "en_US.whitelist.tsv", "w", encoding="utf-8") as f:
        for typo in sorted(whitelist):
            f.write(f"{typo}\t{whitelist[typo]}\n")

    size = (args.out / "en_US.bin").stat().st_size
    print(f"words={len(entries)} whitelist={len(whitelist)} bin={size/1024:.0f} KB (min-freq {args.min_freq})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
