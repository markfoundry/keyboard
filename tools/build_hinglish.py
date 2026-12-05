#!/usr/bin/env python3
"""Builds the Hinglish (Hindi in Roman letters) word list and next-word table:
app/src/main/assets/dict/hi_Latn.bin and hi_Latn.next.bin.

Sources (see NOTICE):
  - COMI-LINGUA, TN config (LingoIITGN/COMI-LINGUA on HuggingFace, CC BY 4.0): Roman-script comments ("Sentences")
    and three annotators' normalised spellings of each. The "Predicted Tags" column is a model's output and is never
    read. Only word counts, word-pair counts and capitalisation counts leave this script.
  - the English word list en_US.bin (AOSP, Apache-2.0), because Hinglish is typed with English words mixed in, and its
    name flags from en_US.next.bin (build it first with build_next.py).
  - Tatoeba English sentences (CC BY 2.0 FR), for English word pairs.

Run:    python3 -I tools/build_hinglish.py --comi tmp/TN_train.csv --comi tmp/TN_test.csv --tatoeba tmp/eng_full.tsv.bz2
Check:  add --holdout tmp/TN_test.csv (and leave it out of --comi) to print how many held-out words are known.
Tests:  python3 -I -B -m unittest discover -s tools -p 'test_*.py'

hi_Latn.bin uses the same KBD1 layout as en_US.bin (see build_dict.py) and keeps every English word. hi_Latn.next.bin
is KBN2 (see build_next.py), stamped with the CRC32 of hi_Latn.bin.

Comments are full of English typed in a hurry ("teh", "dont", "thankyou"). A word seen only in the comments is left out
when it looks like such a typo and the annotators rewrote it (see english_typos), so Hinglish mode still corrects it.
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

sys.path.insert(0, str(Path(__file__).resolve().parent))
from build_next import NONE, START, is_title, read_table, top_followers, write_table  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
TOKEN = re.compile(r"[a-z]+(?:'[a-z]+)?")
STRIP = re.compile(r"@\w+|https?://\S+|www\.\S+|#\w+", re.IGNORECASE)
REPEAT = re.compile(r"(.)\1\1")  # "sooo", "plzzz": a stretched word, not a word to learn
CASED = re.compile(r"[A-Za-z]+(?:'[A-Za-z]+)?|[.!?]")
RAW_COLUMN = "Sentences"
ANNOTATOR_COLUMNS = ("Annotated by: Annotator 1", "Annotated by: Annotator 2", "Annotated by: Annotator 3")
# One letter chat spellings common enough to be words ("h" for hai, "k" for ok or ke); other single letters are noise.
CHAT_LETTERS = {"h", "k"}
ALPHABET = "abcdefghijklmnopqrstuvwxyz'"

# English-typo filter (see english_typos), picked by building from TN_train and measuring on TN_test (2026-12-05). The
# English typo sample typed in Hinglish mode went from 80.2% to 84.9% autocorrected (English mode: 86.8%); on the
# held-out raw comments, autocorrections to a word an annotator also wrote went from 930 to 1018, others from 1401 to
# 1423. Dropping every word 1 edit from a far more common English word, without asking the annotators, fixed no more
# sample typos and added 80 to 140 of the other kind.
KEEP_COMMENTS = 50     # a word typed in this many comments stays (nhi, plz, kyu, kha, bnane are all far above)
KEPT_SHARE = 0.5       # a word that two of three annotators kept in this share of its comments stays
REWRITE_SHARE = 0.5    # a word the annotators rewrote as an English word one edit away in this share of its comments
TYPO_GAP = 0           # ... and at least this much more frequent (0..255 scale): a larger gap only lost fixes
SPLIT_MIN_FREQ = 100   # a run-on ("thankyou") splits into two English words at least this common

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
    return data, out


def tokens(text: str):
    """Lowercase words of [text]: letters with at most one inner apostrophe, no @names, links, #tags or "sooo"."""
    text = STRIP.sub(" ", text.lower().replace("’", "'"))
    return [t for t in TOKEN.findall(text) if len(t) <= 24 and not REPEAT.search(t)]


def mapped(count: int, lo: int, top: int) -> int:
    """A comment count on the English list's frequency scale: [lo] comments is 60, [top] is 250, log in between."""
    if top <= lo:
        return 250
    return int(round(60 + 190 * math.log(max(count, lo) / lo) / math.log(top / lo)))


def is_offensive(word: str) -> bool:
    return word in OFFENSIVE


class Comment:
    """One comment: its raw words, each annotator's words, and the annotators' text with its capitals."""

    def __init__(self, raw: str, annotated):
        self.raw = tokens(raw)
        self.annotated = [tokens(a) for a in annotated]
        self.texts = [a for a in annotated if a]

    def words(self):
        return {t for v in [self.raw, *self.annotated] for t in v}


def comi_rows(paths):
    csv.field_size_limit(10 ** 7)
    for path in paths:
        with open(path, encoding="utf-8", newline="") as f:
            reader = csv.DictReader(f)
            missing = {RAW_COLUMN, *ANNOTATOR_COLUMNS} - set(reader.fieldnames or [])
            if missing:
                raise SystemExit(f"{path}: missing columns {sorted(missing)}")
            for row in reader:
                yield Comment(row[RAW_COLUMN] or "", [row[c] or "" for c in ANNOTATOR_COLUMNS])


def one_edit(word: str, vocab):
    """Words of [vocab] one deletion, insertion, substitution or swap of neighbours away from [word]."""
    out = set()
    for i in range(len(word) + 1):
        a, b = word[:i], word[i:]
        if b:
            out.add(a + b[1:])
        if len(b) > 1:
            out.add(a + b[1] + b[0] + b[2:])
        for c in ALPHABET:
            out.add(a + c + b)
            if b:
                out.add(a + c + b[1:])
    out.discard(word)
    return out & vocab


def annotator_stats(rows, english_vocab):
    """
    For each word typed in the raw comments: in how many comments it was typed, in how many at least two of the three
    annotators kept it, in how many they wrote an English word one edit away instead (it is in an annotation but not in
    the raw text), and how often they wrote each such word. Words of 1 or 2 letters and English words get no rewrites:
    short words are never autocorrected, and an English word is valid either way.
    """
    raw_rows, kept_rows, rewrite_rows, rewrite_to = Counter(), Counter(), Counter(), {}
    near = {}
    for r in rows:
        raw = set(r.raw)
        anns = [set(a) for a in r.annotated]
        added = set().union(*anns) - raw
        for t in raw:
            raw_rows[t] += 1
            if sum(t in a for a in anns) >= 2:
                kept_rows[t] += 1
                continue
            if len(t) < 3 or t in english_vocab or not added:
                continue
            if t not in near:
                near[t] = one_edit(t, english_vocab)
            hits = near[t] & added
            if hits:
                rewrite_rows[t] += 1
                rewrite_to.setdefault(t, Counter()).update(hits)
    return raw_rows, kept_rows, rewrite_rows, rewrite_to


def english_typos(counts, raw_rows, kept_rows, rewrite_rows, rewrite_to, bigrams, english, whitelist, scale,
                  gap=TYPO_GAP, keep_comments=KEEP_COMMENTS, kept_share=KEPT_SHARE, rewrite_share=REWRITE_SHARE,
                  split_min=SPLIT_MIN_FREQ):
    """
    Comment words that are not English words but are English typed wrong: word -> why.
      - a key of the English whitelist ("im", "alot"),
      - 1 edit from an English word that the annotators wrote instead in at least [rewrite_share] of the comments it
        was typed in, and that is at least [gap] more frequent ("dont", "goverment", "helo"),
      - two English words run together that the comments mostly write apart ("thankyou").
    A word the annotators kept as written is Hinglish, and so is one typed in [keep_comments] comments or more (the
    first two rules only): annotators rewrite chat spellings such as "nhi" too. Only the raw comments count for that,
    since annotators write a typo now and then ("goverment" is in 49 annotations but only 10 comments).
    [counts]: comments per word; [raw_rows], [kept_rows], [rewrite_rows], [rewrite_to]: see annotator_stats;
    [bigrams]: comments per (a, b) pair; [english]: word -> (freq, offensive); [scale]: comment count -> frequency on
    the English scale.
    """
    vocab = {w for w, (_, off) in english.items() if not off}
    out = {}
    for t, c in counts.items():
        if t in english:
            continue
        typed = raw_rows.get(t, 0)
        if typed == 0 or kept_rows.get(t, 0) / typed >= kept_share:
            continue
        if typed < keep_comments:
            if t in whitelist:
                out[t] = f"whitelist -> {whitelist[t]}"
                continue
            targets = rewrite_to.get(t)
            if targets and rewrite_rows[t] / typed >= rewrite_share:
                w = max(targets, key=lambda x: (targets[x], english[x][0], x))
                if english[w][0] - scale(c) >= gap:
                    out[t] = f"1 edit from {w}"
                    continue
        for i in range(1, len(t)):
            a, b = t[:i], t[i:]
            if a in vocab and b in vocab and english[a][0] >= split_min and english[b][0] >= split_min \
                    and bigrams.get((a, b), 0) >= c:
                out[t] = f"run-on {a} {b}"
                break
    return out


class Capitals:
    """How the annotators write each word away from the start of a sentence: capitalised ("India"), in capitals
    ("IPO") or in lowercase, and its most common capitalised spelling ("WhatsApp")."""

    def __init__(self, rows):
        self.title, self.upper, self.lower, forms = Counter(), Counter(), Counter(), {}
        for r in rows:
            for text in r.texts:
                start = True
                for t in CASED.findall(STRIP.sub(" ", text.replace("’", "'"))):
                    if t in ".!?":
                        start = True
                        continue
                    if not start:
                        k = t.lower()
                        if is_title(t):
                            self.title[k] += 1
                            forms.setdefault(k, Counter())[t] += 1
                        elif t.isupper() and len(t) > 1:
                            self.upper[k] += 1
                        elif t.islower():
                            self.lower[k] += 1
                    start = False
        self.form = {k: v.most_common(1)[0][0] for k, v in forms.items()}

    def is_name(self, k):
        """Written capitalised at least three times, and three times as often as in lowercase."""
        return self.title[k] >= 3 and self.title[k] >= 3 * self.lower[k]

    def english_display(self, k, display, name):
        """(display, name) for English word [k] when it is also a Hinglish word. A capitalised or all-capitals display
        the annotators mostly write in lowercase is dropped ("Maine" for maine, "Sir", "MATLAB" for matlab, "KO" for
        ko); "RAM" becomes "Ram" when that is how they write it."""
        if not display or not (display.isupper() or is_title(display)) or k == "i" or k.startswith("i'"):
            return display, name
        same = self.upper[k] if display.isupper() else self.title[k]
        if same + self.lower[k] < 3 or same >= 2 * self.lower[k]:
            return display, name
        if display.isupper() and self.is_name(k):
            return self.form[k], True
        return None, False


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--comi", type=Path, action="append", required=True)
    ap.add_argument("--holdout", type=Path)
    ap.add_argument("--tatoeba", type=Path, required=True)
    ap.add_argument("--english", type=Path, default=ROOT / "app/src/main/assets/dict/en_US.bin")
    ap.add_argument("--english-next", type=Path, default=ROOT / "app/src/main/assets/dict/en_US.next.bin")
    ap.add_argument("--whitelist", type=Path, default=ROOT / "app/src/main/assets/dict/en_US.whitelist.tsv")
    ap.add_argument("--out", type=Path, default=ROOT / "app/src/main/assets/dict")
    ap.add_argument("--min-rows", type=int, default=3, help="a word must appear in this many comments")
    ap.add_argument("--min-prev", type=int, default=4)
    ap.add_argument("--min-pair", type=int, default=2)
    ap.add_argument("--comi-weight", type=int, default=60, help="one comment counts this many English sentences")
    ap.add_argument("--typo-gap", type=int, default=TYPO_GAP)
    args = ap.parse_args()

    rows = list(comi_rows(args.comi))
    doc_count, bigrams = Counter(), Counter()
    for r in rows:
        for t in r.words():
            doc_count[t] += 1
        for pair in {p for v in [r.raw, *r.annotated] for p in zip(v, v[1:])}:
            bigrams[pair] += 1

    en_bytes, english = read_dict(args.english)
    en_keys = {k for k, *_ in english}
    en_info = {k: (f, off) for k, f, off, _ in english}
    lines = args.whitelist.read_text(encoding="utf-8").splitlines()
    whitelist = dict(line.split("\t", 1) for line in lines if "\t" in line)
    en_crc, _, en_name_bits = read_table(args.english_next)
    assert en_crc == zlib.crc32(en_bytes) & 0xFFFFFFFF, "en_US.next.bin is not built for en_US.bin"
    en_name = {k: bool(en_name_bits[i >> 3] >> (i & 7) & 1) if (i >> 3) < len(en_name_bits) else False
               for i, (k, *_) in enumerate(english)}

    # Hinglish words: every token seen in enough comments. One letter words are chat noise unless already English.
    hing = {t: c for t, c in doc_count.items() if c >= args.min_rows and (len(t) > 1 or t in en_keys or t in CHAT_LETTERS)}
    lo, top = args.min_rows, max(hing.values())

    def scale(c):
        return mapped(c, lo, top)

    en_vocab = {w for w, (_, off) in en_info.items() if not off}
    raw_rows, kept_rows, rewrite_rows, rewrite_to = annotator_stats(rows, en_vocab)
    typos = english_typos(hing, raw_rows, kept_rows, rewrite_rows, rewrite_to, bigrams, en_info, whitelist, scale,
                          gap=args.typo_gap)
    for t in typos:
        del hing[t]
    why = Counter(v.split(" ")[0] for v in typos.values())
    print(f"dropped as English typos: {len(typos)} ({', '.join(f'{k} {n}' for k, n in why.most_common())})")
    print("  most common:", ", ".join(f"{t}:{hing_c} ({typos[t]})" for t, hing_c in
                                      sorted(((t, doc_count[t]) for t in typos), key=lambda x: -x[1])[:40]))

    # Capitals: a name keeps its capital only where the annotators write it that way ("India", "Modi"); an English
    # name or acronym that is a Hinglish word ("Maine" for maine, "Sir", "MATLAB") is shown and typed in lowercase.
    caps = Capitals(rows)
    merged = {}  # key -> [freq, offensive, display, name]
    for k, f, off, disp in english:
        disp, name = caps.english_display(k, disp, en_name[k]) if k in hing else (disp, en_name[k])
        merged[k] = [f, off, disp, name]
    for t, c in hing.items():
        f = scale(c)
        if t in merged:
            merged[t][0] = max(merged[t][0], f)
        else:
            name = caps.is_name(t)
            merged[t] = [f, False, caps.form[t] if name else None, name]
    for t in merged:
        if is_offensive(t):
            merged[t][1] = True
            merged[t][3] = False
    entries = sorted(((k.encode("utf-8"), *v) for k, v in merged.items()), key=lambda e: e[0])
    assert all(k in merged for k in en_keys), "every English word must stay in the Hinglish list"
    assert len(entries) < NONE

    blob = bytearray()
    offsets = []
    for key, freq, offensive, display, _ in entries:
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
    names = [e[4] for e in entries]
    ids = {k: i for i, k in enumerate(keys)}
    only_hi = sum(1 for t in hing if t not in en_keys)
    print(f"words={len(entries)} (english {len(entries) - only_hi}, hinglish-only {only_hi}) names={sum(names)} "
          f"bin={len(raw)/1024:.0f} KB")

    def allowed(i):
        if offensive[i]:
            return False
        d = shown[i]
        return not (d[:1].isupper() and keys[i] != "i" and not keys[i].startswith("i'"))

    follow_ok = [allowed(i) for i in range(len(keys))]

    pairs = Counter()      # weighted
    raw_pairs = Counter()  # how many comments or sentences, before weighting

    def add(seq_set, weight):
        for key in seq_set:
            raw_pairs[key] += 1
            pairs[key] += weight

    def pair_ids(words, seen):
        prev = START
        for tok in words:
            cur = ids.get(tok)
            if cur is None:
                prev = None
                continue
            if prev is not None:
                seen.add((prev, cur))
            prev = cur

    for r in rows:
        seen = set()
        for v in [r.raw, *r.annotated]:
            pair_ids(v, seen)
        add(seen, args.comi_weight)
    with bz2.open(args.tatoeba, "rt", encoding="utf-8") as f:
        for line in f:
            parts = line.rstrip("\n").split("\t")
            if len(parts) < 3:
                continue
            seen = set()
            pair_ids(tokens(parts[2]), seen)
            add(seen, 1)

    totals = Counter()
    for (p, _), n in pairs.items():
        totals[p] += n
    out = top_followers(pairs, raw_pairs, totals, follow_ok, args.min_prev, args.min_pair)
    write_table(args.out / "hi_Latn.next.bin", raw, out, names)
    print(f"comments={len(rows)} contexts={len(out)} next={(args.out / 'hi_Latn.next.bin').stat().st_size/1024:.0f} KB")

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
        for r in comi_rows([args.holdout]):
            for t in r.raw:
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
