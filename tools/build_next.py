#!/usr/bin/env python3
"""Builds app/src/main/assets/dict/<lang>.next.bin (English by default): for each word, the three words most likely to
follow it, and which words are names that a lowercase typing should capitalise.

Sources (see NOTICE): Tatoeba sentences of the language (CC BY 2.0 FR, https://tatoeba.org) for the word pairs, and the
AOSP LatinIME word list (Apache-2.0, the source of <lang>.bin) for the names. Only counts and flags leave this script.
Run:    python3 -I tools/build_next.py --tatoeba tmp/eng_full.tsv.bz2 --src tmp/en_US_wordlist.combined.gz
        python3 -I tools/build_next.py --lang fr   (downloads tmp/fra_sentences.tsv.bz2 if it is missing)
Per-language letters, casing and table cut-offs are in tools/langs.py. Languages other than English hold out one
sentence in --holdout (by Tatoeba id) from the table and report how many of its words the dictionary knows; English
uses every sentence, as it always did.

Word ids are indexes into <lang>.bin, so the file carries the dictionary's CRC32 and the app refuses to load it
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
import gzip
import re
import struct
import sys
import zlib
from collections import Counter
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import corpus  # noqa: E402
import langs  # noqa: E402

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


def source_variants(src: Path, lang: langs.Lang = langs.ENGLISH):
    """lowercase key -> {spelling: frequency} for every real word of the AOSP list, at any frequency."""
    out = {}
    with gzip.open(src, "rt", encoding="utf-8") as f:
        for line in f:
            m = WORD_RE.match(line.rstrip("\n"))
            if m and "not_a_word=true" not in (m.group(3) or ""):
                word, freq = lang.normalise(m.group(1)), int(m.group(2))
                v = out.setdefault(lang.lower(word), {})
                v[word] = max(freq, v.get(word, 0))
    return out


def name_flags(keys, shown, offensive, variants, margin=NAME_MARGIN, sentence_names=None):
    """
    True for words whose display is capitalised and whose lowercase spelling is rare or missing in the source.
    A capital the source does not have (build_dict.recase put it there, or the word is a German noun the sentences
    added) is the sentences' doing: the word is a name when it is in [sentence_names].
    """
    out = []
    for k, d, off in zip(keys, shown, offensive):
        if off or d == k or not is_title(d):
            out.append(False)
            continue
        v = variants.get(k)
        if v is None or d not in v:
            out.append(sentence_names is not None and k in sentence_names)
            continue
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


def follower_ok_flags(lang, keys, shown, offensive, stop=frozenset()):
    """Which words may be offered as a next word. Not offensive ones, and not proper nouns and acronyms (Tatoeba is full
    of "Tom" and "Mary"): a capitalised display is a name. English alone has capitalised ordinary words ("I", "I'm").
    [stop] holds the names found in the sentences (corpus.Scan.names). German capitalises every noun, so there a
    capitalised word is only left out when it is a name from [stop] or an acronym."""
    out = []
    for k, d, off in zip(keys, shown, offensive):
        if off:
            out.append(False)
        elif lang.legacy:
            out.append(not (d[:1].isupper() and k != "i" and not k.startswith("i'")))
        elif lang.capitals:
            out.append(k not in stop and not (len(d) > 1 and d.isupper()))
        else:
            out.append(k not in stop and not d[:1].isupper())
    return out


def next_word_hits(by_prev, sentences, follow_ok) -> str:
    """How the table does on held-out sentences: of the words that follow a known word (and that may be suggested), the
    share whose context has a row, and the share found among that row's three words."""
    pairs = rows = hits = 0
    for ids in sentences:
        prev = START
        for cur in ids:
            if cur is not None and prev is not None and follow_ok[cur]:
                pairs += 1
                row = by_prev.get(prev)
                if row is not None:
                    rows += 1
                    hits += cur in row
            prev = cur
    if not pairs:
        return "no pairs"
    return f"{pairs} pairs, context has a row {100 * rows / pairs:.1f}%, word among the 3 suggested {100 * hits / pairs:.1f}%"


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--lang", default="en_US", help="one of: " + ", ".join(langs.LANGS))
    ap.add_argument("--tatoeba", type=Path, help="the Tatoeba export (default tmp/<iso3>_sentences.tsv.bz2, downloaded "
                                                  "if missing; required for English)")
    ap.add_argument("--src", type=Path, help="the AOSP word list <lang>.bin was built from, for telling names from "
                                             "ordinary words (default tmp/<lang>_wordlist.combined.gz)")
    ap.add_argument("--dict", type=Path)
    ap.add_argument("--out", type=Path)
    ap.add_argument("--min-prev", type=int, help="drop contexts seen fewer times than this (default: the language's)")
    ap.add_argument("--min-pair", type=int, help="drop followers seen fewer times than this (default: the language's)")
    ap.add_argument("--holdout", type=int, help="leave out sentences whose id is a multiple of this and measure the "
                                                "dictionary on them (default 20; English: 0, all sentences are used)")
    args = ap.parse_args()
    lang = langs.get(args.lang)
    dict_dir = ROOT / "app/src/main/assets/dict"
    args.dict = args.dict or dict_dir / f"{lang.id}.bin"
    args.out = args.out or dict_dir / f"{lang.id}.next.bin"
    args.src = args.src or ROOT / "tmp" / f"{lang.aosp}_wordlist.combined.gz"
    min_prev = lang.min_prev if args.min_prev is None else args.min_prev
    min_pair = lang.min_pair if args.min_pair is None else args.min_pair
    holdout = (0 if lang.legacy else 20) if args.holdout is None else args.holdout
    if args.tatoeba is None:
        if lang.legacy:
            raise SystemExit("English needs --tatoeba (the English sentences file)")
        args.tatoeba = ROOT / "tmp" / f"{lang.iso3}_sentences.tsv.bz2"
        corpus.download(args.tatoeba, lang.iso3)

    raw, keys, shown, offensive = read_dict(args.dict)
    ids = {k: i for i, k in enumerate(keys)}
    scan = None if lang.legacy else corpus.Scan(lang, args.tatoeba, holdout)
    stop = frozenset() if lang.legacy else scan.names()
    follow_ok = follower_ok_flags(lang, keys, shown, offensive, stop)

    pairs = Counter()
    prev_total = Counter()
    train = tokens_seen = known = 0
    held_out = held_tokens = held_known = held_names = 0
    unknown = Counter()
    held_ids = []  # the held-out sentences as word ids (None for an unknown word)
    elided_unknown = elided_stem_known = 0
    for sid, text in corpus.sentences(args.tatoeba):
        toks = lang.tokens(text)
        if corpus.is_held_out(sid, holdout):
            held_out += 1
            held_ids.append([ids.get(t) for t in toks])
            for tok in toks:
                if tok in stop:
                    held_names += 1
                    continue
                held_tokens += 1
                if tok in ids:
                    held_known += 1
                else:
                    unknown[tok] += 1
                    if "'" in tok:
                        elided_unknown += 1
                        elided_stem_known += tok.split("'", 1)[1] in ids
            continue
        train += 1
        prev = START
        for tok in toks:
            cur = ids.get(tok)
            if cur is None:
                prev = None  # unknown word breaks the context
                continue
            if prev is not None:
                pairs[(prev, cur)] += 1
                prev_total[prev] += 1
            prev = cur

    entries = top_followers(pairs, pairs, prev_total, follow_ok, min_prev, min_pair)
    if lang.legacy:
        names = name_flags(keys, shown, offensive, source_variants(args.src))
    else:
        names = name_flags(keys, shown, offensive, source_variants(args.src, lang), margin=lang.name_margin,
                           sentence_names={k for k in keys if scan.capital_level(k) == 2})
    args.out.parent.mkdir(parents=True, exist_ok=True)
    write_table(args.out, raw, entries, names)

    print(f"sentences={train + held_out} contexts={len(entries)} names={sum(names)} bytes={args.out.stat().st_size}"
          if lang.legacy else
          f"{lang.id}: sentences={train} (+{held_out} held out) contexts={len(entries)} names={sum(names)} "
          f"next={args.out.stat().st_size/1024:.0f} KB (min-prev {min_prev}, min-pair {min_pair})")
    by_prev = {e[0]: e[1:] for e in entries}

    def show(label, pid):
        e = by_prev.get(pid)
        print(f"  {label:>8} -> {[shown[x] for x in e if x != NONE] if e else None}")

    show("(start)", START)
    if lang.legacy:
        for w in ["i", "the", "to", "you", "it", "a", "of", "what", "how", "thank", "good", "see"]:
            show(w, ids[w]) if w in ids else None
        sample = ["india", "monday", "american", "i'm", "march", "polish"]
        print("  names:", ", ".join(shown[ids[w]] for w in sample if w in ids and names[ids[w]]))
        return 0
    for w in lang.probes:
        show(w, ids[w]) if w in ids else print(f"  {w:>8} -> not in the dictionary")
    if held_ids:
        print("  held-out next word: " + next_word_hits(by_prev, held_ids, follow_ok))
    if held_tokens:
        print(f"  held-out tokens known: {held_known}/{held_tokens} = {100 * held_known / held_tokens:.1f}% "
              f"({held_names} more are stock names such as Tom, left out)")
        print("  most common unknown:", ", ".join(f"{w}:{n}" for w, n in unknown.most_common(25)))
        if elided_unknown:
            print(f"  unknown tokens with an apostrophe: {elided_unknown} ({elided_stem_known} with a known word after it)")
    if stop:
        print(f"  left out as followers (names): {len(stop)}: {', '.join(sorted(stop)[:80])}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
