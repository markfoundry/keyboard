#!/usr/bin/env python3
"""Builds the Hinglish (Hindi in Roman letters) word list and next-word table:
app/src/main/assets/dict/hi_Latn.bin and hi_Latn.next.bin.

Sources (see NOTICE):
  - COMI-LINGUA, TN config (LingoIITGN/COMI-LINGUA on HuggingFace, CC BY 4.0): Roman-script comments with chat
    spellings and three annotators' normalised spellings. Only word and word-pair counts leave this script.
  - the English word list en_US.bin (AOSP, Apache-2.0), because Hinglish is typed with English words mixed in.
  - Tatoeba English sentences (CC BY 2.0 FR), for English word pairs.

Run:    python3 -I tools/build_hinglish.py --comi tmp/TN_train.csv --comi tmp/TN_test.csv --tatoeba tmp/eng_full.tsv.bz2
Check:  add --holdout tmp/TN_test.csv (and leave it out of --comi) to print how many held-out words are known.

hi_Latn.bin uses the same KBD1 layout as en_US.bin (see build_dict.py). hi_Latn.next.bin is KBN1 (see
build_next.py), stamped with the CRC32 of hi_Latn.bin. Word ids are u16, so the list is capped below 65,535 words.
"""
import argparse
import bz2
import csv
import math
import re
import struct
import sys
import zlib
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TOKEN = re.compile(r"[a-z]+(?:'[a-z]+)?")
STRIP = re.compile(r"@\w+|https?://\S+|www\.\S+|#\w+")
REPEAT = re.compile(r"(.)\1\1")  # "sooo", "plzzz": a stretched word, not a word to learn
NONE = 0xFFFF
START = 0xFFFF
MAX_WORDS = 65000
# One letter chat spellings common enough to be words ("h" for hai, "k" for ok or ke); other single letters are noise.
CHAT_LETTERS = {"h", "k"}

# Common abuse, kept as valid words (never autocorrected) but never offered as a suggestion.
OFFENSIVE = set("""
bc mc bkl bsdk bhosdike bhosdi bhosda bhosadike bhosdiwale madarchod madarchodd mderchod behenchod bhenchod bhnchod
benchod chutiya chutiye chutiyapa chutiyo gandu gaandu gand gaand lund lauda lode lodu randi raand harami haramkhor
haramzada haramzade kutta kutte kutti kamina kamine kameena bakchod bakchodi chut tatti hijra hijda chakka launda
lavde lavda jhaatu jhatu saala saale bhadwa bhadwe bhadve rand
""".split())


def read_dict(path: Path):
    data = path.read_bytes()
    assert data[:4] == b"KBD1"
    count = struct.unpack_from("<I", data, 4)[0]
    offs = struct.unpack_from(f"<{count + 1}I", data, 8)
    blob = 8 + (count + 1) * 4
    out = []
    for i in range(count):
        p = blob + offs[i]
        freq, flags, klen = data[p], data[p + 1], data[p + 2]
        key = data[p + 3:p + 3 + klen].decode("utf-8")
        disp = None
        if flags & 2:
            dl = data[p + 3 + klen]
            disp = data[p + 4 + klen:p + 4 + klen + dl].decode("utf-8")
        out.append((key, freq, bool(flags & 1), disp))
    return out


def tokens(text: str):
    text = STRIP.sub(" ", text.lower().replace("’", "'"))
    return [t for t in TOKEN.findall(text) if len(t) <= 24 and not REPEAT.search(t)]


def comi_rows(paths):
    """One list of token-lists per comment: the raw text and every normalised version of it."""
    csv.field_size_limit(10 ** 7)
    for path in paths:
        with open(path, encoding="utf-8", newline="") as f:
            for row in csv.DictReader(f):
                yield [tokens(v) for v in row.values() if v]


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--comi", type=Path, action="append", required=True)
    ap.add_argument("--holdout", type=Path)
    ap.add_argument("--tatoeba", type=Path, required=True)
    ap.add_argument("--english", type=Path, default=ROOT / "app/src/main/assets/dict/en_US.bin")
    ap.add_argument("--out", type=Path, default=ROOT / "app/src/main/assets/dict")
    ap.add_argument("--min-rows", type=int, default=3, help="a word must appear in this many comments")
    ap.add_argument("--min-prev", type=int, default=4)
    ap.add_argument("--min-pair", type=int, default=2)
    ap.add_argument("--comi-weight", type=int, default=60, help="one comment counts this many English sentences")
    args = ap.parse_args()

    rows = list(comi_rows(args.comi))
    doc_count = Counter()
    for variants in rows:
        for t in {t for v in variants for t in v}:
            doc_count[t] += 1

    english = read_dict(args.english)
    en_keys = {k for k, *_ in english}
    en_freq = {k: f for k, f, *_ in english}

    # Hinglish words: every token seen in enough comments. One letter words are chat noise unless already English.
    hing = {t: c for t, c in doc_count.items() if c >= args.min_rows and (len(t) > 1 or t in en_keys or t in CHAT_LETTERS)}
    top = max(hing.values())
    lo = args.min_rows
    span = math.log(top / lo)

    def mapped(c):  # 60..250 on a log scale, the same range the English list uses
        return int(round(60 + 190 * math.log(c / lo) / span))

    merged = {}  # key -> [freq, offensive, display]
    budget = MAX_WORDS - len(hing.keys() - en_keys)
    for k, f, off, disp in sorted(english, key=lambda e: -e[1]):
        if len(merged) < budget or k in hing:
            merged[k] = [f, off, disp]
    for t, c in hing.items():
        f = mapped(c)
        if t in merged:
            merged[t][0] = max(merged[t][0], f)
        else:
            merged[t] = [f, False, None]
    for t in merged:
        if t in OFFENSIVE:
            merged[t][1] = True
    entries = sorted(((k.encode("utf-8"), *v) for k, v in merged.items()), key=lambda e: e[0])
    assert len(entries) < NONE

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
    raw = b"KBD1" + struct.pack("<I", len(entries)) + struct.pack(f"<{len(offsets)}I", *offsets) + bytes(blob)
    args.out.mkdir(parents=True, exist_ok=True)
    (args.out / "hi_Latn.bin").write_bytes(raw)

    keys = [e[0].decode("utf-8") for e in entries]
    shown = [e[3] or k for e, k in zip(entries, keys)]
    offensive = [e[2] for e in entries]
    ids = {k: i for i, k in enumerate(keys)}
    only_hi = sum(1 for t in hing if t not in en_keys)
    print(f"words={len(entries)} (english {len(entries) - only_hi}, hinglish-only {only_hi}) bin={len(raw)/1024:.0f} KB")

    def allowed(i):
        if offensive[i]:
            return False
        d = shown[i]
        return not (d[:1].isupper() and keys[i] != "i" and not keys[i].startswith("i'"))

    follow_ok = [allowed(i) for i in range(len(keys))]

    pairs = Counter()      # weighted
    raw_pairs = Counter()  # how many comments or sentences, before weighting
    totals = Counter()

    def add(seq_set, weight):
        for key in seq_set:
            raw_pairs[key] += 1
            pairs[key] += weight

    for variants in rows:
        seen = set()
        for v in variants:
            prev = START
            for tok in v:
                cur = ids.get(tok)
                if cur is None:
                    prev = None
                    continue
                if prev is not None:
                    seen.add((prev << 16) | cur)
                prev = cur
        add(seen, args.comi_weight)
    n_comi = len(rows)
    with bz2.open(args.tatoeba, "rt", encoding="utf-8") as f:
        for line in f:
            parts = line.rstrip("\n").split("\t")
            if len(parts) < 3:
                continue
            prev = START
            seen = set()
            for tok in tokens(parts[2]):
                cur = ids.get(tok)
                if cur is None:
                    prev = None
                    continue
                if prev is not None:
                    seen.add((prev << 16) | cur)
                prev = cur
            add(seen, 1)

    for key, n in pairs.items():
        totals[key >> 16] += n
    followers = {}
    for key, n in pairs.items():
        p, c = key >> 16, key & 0xFFFF
        if raw_pairs[key] >= args.min_pair and follow_ok[c]:
            followers.setdefault(p, []).append((n, c))
    out = []
    for p, lst in followers.items():
        if totals[p] < args.min_prev:
            continue
        lst.sort(key=lambda t: (-t[0], t[1]))
        top3 = [c for _, c in lst[:3]]
        top3 += [NONE] * (3 - len(top3))
        out.append((p, *top3))
    out.sort()
    with open(args.out / "hi_Latn.next.bin", "wb") as f:
        f.write(b"KBN1" + struct.pack("<II", zlib.crc32(raw) & 0xFFFFFFFF, len(out)))
        for e in out:
            f.write(struct.pack("<4H", *e))
    print(f"comments={n_comi} contexts={len(out)} next={(args.out / 'hi_Latn.next.bin').stat().st_size/1024:.0f} KB")

    by_prev = {e[0]: e[1:] for e in out}

    def show(label, pid):
        e = by_prev.get(pid)
        print(f"  {label:>8} -> {[shown[x] for x in e if x != NONE] if e else None}")

    show("(start)", START)
    for w in ["kya", "hai", "main", "mujhe", "tum", "aap", "nahi", "bhai", "kal", "kaise", "i", "the", "thank"]:
        if w in ids:
            show(w, ids[w])

    if args.holdout:
        known = total = 0
        miss = Counter()
        csv.field_size_limit(10 ** 7)
        with open(args.holdout, encoding="utf-8", newline="") as f:
            for row in csv.DictReader(f):
                for t in tokens(row["Sentences"]):
                    total += 1
                    if t in ids:
                        known += 1
                    else:
                        miss[t] += 1
        print(f"held-out raw tokens known: {known}/{total} = {100*known/total:.1f}%")
        print("  most common unknown:", ", ".join(f"{w}:{n}" for w, n in miss.most_common(25)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
