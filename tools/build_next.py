#!/usr/bin/env python3
"""Builds app/src/main/assets/dict/en_US.next.bin: for each word, the three words most likely to follow it, and which
words are names that a lowercase typing should capitalise.

Sources (see NOTICE): Tatoeba English sentences (CC BY 2.0 FR, https://tatoeba.org) for the word pairs, and the AOSP
LatinIME word list (Apache-2.0, the source of en_US.bin) for the names. Only counts and flags leave this script.
Run:    python3 -I tools/build_next.py --tatoeba tmp/eng_full.tsv.bz2 --src tmp/en_US_wordlist.combined.gz

Word ids are indexes into en_US.bin, so the file carries the dictionary's CRC32 and the app refuses to load it
against a different dictionary build.

Binary layout (little-endian):
  magic  "KBN2"
  u32    crc32 of the dictionary the ids index
  u32    entryCount
  u32    nameBytes, the size of the name bitset after the entries (0 = no names)
  entry  u32 prevId, u32 next1, u32 next2, u32 next3   (0x7FFFFFFF = none), sorted by prevId
         prevId 0x7FFFFFFF is the "start of a sentence" context, so it sorts last.
  names  nameBytes bytes: bit (id & 7) of byte (id >> 3) set = word id is a name ("India", "Monday"): typed in
         lowercase, its capitalised display form replaces it.
KBN1 (before 2026-12) used u16 ids, which capped a dictionary at 65,535 words.
"""
import argparse
import bz2
import gzip
import re
import struct
import sys
import zlib
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TOKEN = re.compile(r"[a-z]+(?:'[a-z]+)?")
WORD_RE = re.compile(r"^ word=(.+?),f=(\d+)(?:,(.*))?$")
NONE = 0x7FFFFFFF
START = 0x7FFFFFFF
# A capitalised form must beat its lowercase form by this much (AOSP's 0..255 log-scale frequency) to count as a name:
# "American" 153 vs "american" 72 is a name, "March" 145 vs "march" 119 and "Polish" 126 vs "polish" 92 are not.
NAME_MARGIN = 50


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


def is_title(display: str) -> bool:
    """"India", "McDonald", "I'm": a capital first letter and some lowercase. "NASA" and "iPhone" are not."""
    return display[:1].isupper() and any(c.islower() for c in display)


def source_variants(src: Path):
    """lowercase key -> {spelling: frequency} for every real word of the AOSP list, at any frequency."""
    out = {}
    with gzip.open(src, "rt", encoding="utf-8") as f:
        for line in f:
            m = WORD_RE.match(line.rstrip("\n"))
            if m and "not_a_word=true" not in (m.group(3) or ""):
                word, freq = m.group(1), int(m.group(2))
                v = out.setdefault(word.lower(), {})
                v[word] = max(freq, v.get(word, 0))
    return out


def name_flags(keys, shown, offensive, variants, margin=NAME_MARGIN):
    """True for words whose display is capitalised and whose lowercase spelling is rare or missing in the source."""
    out = []
    for k, d, off in zip(keys, shown, offensive):
        if off or d == k or not is_title(d):
            out.append(False)
            continue
        v = variants.get(k, {})
        out.append(v.get(d, 0) - v.get(k, 0) >= margin)
    return out


def write_table(path: Path, dict_bytes: bytes, entries, names):
    """Writes a KBN2 file. [entries] are (prevId, next1, next2, next3) tuples, [names] one bool per dictionary word."""
    assert len(names) < NONE, "word ids must stay below the 0x7FFFFFFF sentinel"
    assert all(0 <= x < len(names) or x == NONE for e in entries for x in e), "an id points outside the dictionary"
    entries = sorted(entries)
    bits = bytearray((len(names) + 7) // 8)
    for i, n in enumerate(names):
        if n:
            bits[i >> 3] |= 1 << (i & 7)
    with open(path, "wb") as f:
        f.write(b"KBN2" + struct.pack("<III", zlib.crc32(dict_bytes) & 0xFFFFFFFF, len(entries), len(bits)))
        for e in entries:
            f.write(struct.pack("<4I", *e))
        f.write(bits)


def read_table(path: Path):
    """(crc, {prevId: (next1, next2, next3)}, names bitset) of a KBN2 file."""
    data = path.read_bytes()
    assert data[:4] == b"KBN2", f"{path} is not a KBN2 table"
    crc, count, nbytes = struct.unpack_from("<III", data, 4)
    table = {}
    for i in range(count):
        e = struct.unpack_from("<4I", data, 16 + i * 16)
        table[e[0]] = e[1:]
    bits = data[16 + count * 16:16 + count * 16 + nbytes]
    return crc, table, bits


def top_followers(pairs, raw_pairs, totals, follow_ok, min_prev, min_pair):
    """(prevId, next1, next2, next3) for every context seen often enough, followers best first."""
    followers = {}
    for (p, c), n in pairs.items():
        if raw_pairs[(p, c)] >= min_pair and follow_ok[c]:
            followers.setdefault(p, []).append((n, c))
    out = []
    for p, lst in followers.items():
        if totals[p] < min_prev:
            continue
        lst.sort(key=lambda t: (-t[0], t[1]))
        top = [c for _, c in lst[:3]]
        out.append((p, *top, *[NONE] * (3 - len(top))))
    return sorted(out)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--tatoeba", type=Path, required=True)
    ap.add_argument("--src", type=Path, default=ROOT / "tmp" / "en_US_wordlist.combined.gz",
                    help="the AOSP word list en_US.bin was built from, for telling names from ordinary words")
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
                    pairs[(prev, cur)] += 1
                    prev_total[prev] += 1
                prev = cur

    entries = top_followers(pairs, pairs, prev_total, follow_ok, args.min_prev, args.min_pair)
    names = name_flags(keys, shown, offensive, source_variants(args.src))
    args.out.parent.mkdir(parents=True, exist_ok=True)
    write_table(args.out, raw, entries, names)

    print(f"sentences={sentences} contexts={len(entries)} names={sum(names)} bytes={args.out.stat().st_size}")
    by_prev = {e[0]: e[1:] for e in entries}

    def show(label, pid):
        e = by_prev.get(pid)
        print(f"  {label:>8} -> {[shown[x] for x in e if x != NONE] if e else None}")

    show("(start)", START)
    for w in ["i", "the", "to", "you", "it", "a", "of", "what", "how", "thank", "good", "see"]:
        show(w, ids[w]) if w in ids else None
    sample = ["india", "monday", "american", "i'm", "march", "polish"]
    print("  names:", ", ".join(shown[ids[w]] for w in sample if w in ids and names[ids[w]]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
