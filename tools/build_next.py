#!/usr/bin/env python3
"""Builds app/src/main/assets/dict/en_US.next.bin: for each word, the three words most likely to follow it.

Source: Tatoeba English sentences (CC BY 2.0 FR, https://tatoeba.org, see NOTICE). Only counts leave this script.
Run:    python3 -I tools/build_next.py --tatoeba tmp/eng_full.tsv.bz2

Word ids are indexes into en_US.bin, so the file carries the dictionary's CRC32 and the app refuses to load it
against a different dictionary build.

Binary layout (little-endian):
  magic  "KBN1"
  u32    crc32 of en_US.bin
  u32    entryCount
  entry  u16 prevId, u16 next1, u16 next2, u16 next3   (0xFFFF = none), sorted by prevId
  prevId 0xFFFF is the "start of a sentence" context.
"""
import argparse
import bz2
import re
import struct
import sys
import zlib
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TOKEN = re.compile(r"[a-z]+(?:'[a-z]+)?")
NONE = 0xFFFF
START = 0xFFFF


def read_dict(path: Path):
    data = path.read_bytes()
    assert data[:4] == b"KBD1"
    count = struct.unpack_from("<I", data, 4)[0]
    offs = struct.unpack_from(f"<{count + 1}I", data, 8)
    blob = 8 + (count + 1) * 4
    keys, shown, offensive = [], [], []
    for i in range(count):
        p = blob + offs[i]
        flags, klen = data[p + 1], data[p + 2]
        key = data[p + 3:p + 3 + klen].decode("utf-8")
        disp = key
        if flags & 2:
            dl = data[p + 3 + klen]
            disp = data[p + 4 + klen:p + 4 + klen + dl].decode("utf-8")
        keys.append(key); shown.append(disp); offensive.append(bool(flags & 1))
    return data, keys, shown, offensive


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--tatoeba", type=Path, required=True)
    ap.add_argument("--dict", type=Path, default=ROOT / "app/src/main/assets/dict/en_US.bin")
    ap.add_argument("--out", type=Path, default=ROOT / "app/src/main/assets/dict/en_US.next.bin")
    ap.add_argument("--min-prev", type=int, default=4, help="drop contexts seen fewer times than this")
    ap.add_argument("--min-pair", type=int, default=2, help="drop followers seen fewer times than this")
    args = ap.parse_args()

    raw, keys, shown, offensive = read_dict(args.dict)
    ids = {k: i for i, k in enumerate(keys)}

    # Followers that would be wrong to suggest: offensive, proper nouns and acronyms (Tatoeba is full of "Tom" and
    # "Mary"). "I" and its contractions are the only capitalised words that are ordinary words.
    def allowed(i: int) -> bool:
        if offensive[i]:
            return False
        d = shown[i]
        return not (d[:1].isupper() and keys[i] != "i" and not keys[i].startswith("i'"))

    follow_ok = [allowed(i) for i in range(len(keys))]

    pairs = Counter()
    prev_total = Counter()
    sentences = 0
    with bz2.open(args.tatoeba, "rt", encoding="utf-8") as f:
        for line in f:
            parts = line.rstrip("\n").split("\t")
            if len(parts) < 3:
                continue
            sentences += 1
            prev = START
            for tok in TOKEN.findall(parts[2].lower().replace("’", "'")):
                cur = ids.get(tok)
                if cur is None:
                    prev = None  # unknown word breaks the context
                    continue
                if prev is not None:
                    pairs[(prev << 16) | cur] += 1
                    prev_total[prev] += 1
                prev = cur

    followers: dict[int, list[tuple[int, int]]] = {}
    for key, n in pairs.items():
        p, c = key >> 16, key & 0xFFFF
        if n >= args.min_pair and follow_ok[c]:
            followers.setdefault(p, []).append((n, c))

    entries = []
    for p, lst in followers.items():
        if prev_total[p] < args.min_prev:
            continue
        lst.sort(key=lambda t: (-t[0], t[1]))
        top = [c for _, c in lst[:3]]
        top += [NONE] * (3 - len(top))
        entries.append((p, *top))
    entries.sort()

    args.out.parent.mkdir(parents=True, exist_ok=True)
    with open(args.out, "wb") as f:
        f.write(b"KBN1" + struct.pack("<II", zlib.crc32(raw) & 0xFFFFFFFF, len(entries)))
        for e in entries:
            f.write(struct.pack("<4H", *e))

    print(f"sentences={sentences} contexts={len(entries)} bytes={args.out.stat().st_size}")
    by_prev = {e[0]: e[1:] for e in entries}

    def show(label, pid):
        e = by_prev.get(pid)
        print(f"  {label:>8} -> {[shown[x] for x in e if x != NONE] if e else None}")

    show("(start)", START)
    for w in ["i", "the", "to", "you", "it", "a", "of", "what", "how", "thank", "good", "see"]:
        show(w, ids[w]) if w in ids else None
    return 0


if __name__ == "__main__":
    sys.exit(main())
