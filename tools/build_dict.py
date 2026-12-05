#!/usr/bin/env python3
"""Builds app/src/main/assets/dict/<lang>.bin (+ en_US.whitelist.tsv for English) from the AOSP LatinIME word list of a
language; the default is English (en_US).

Source: android.googlesource.com/platform/packages/inputmethods/LatinIME (Apache-2.0, see NOTICE).
Run:    python3 -I tools/build_dict.py [--lang fr] [--min-freq 60] [--src tmp/fr_wordlist.combined.gz]
        python3 -I tools/build_dict.py --lang fr --sweep 50,60,70   (words and size per cut-off, writes nothing)
Per-language letters, casing and cut-offs are in tools/langs.py. Languages other than English also read their Tatoeba
sentences (tools/corpus.py): an AOSP word below the cut-off that the sentences use is kept, and a common word the list
lacks ("uomo", "überhaupt") is added; --no-rescue turns this off. The English output is exactly what this script made
before languages were added: check with the sha256 of en_US.bin and en_US.whitelist.tsv.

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
import math
import re
import struct
import sys
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import corpus  # noqa: E402
import langs  # noqa: E402

URL = ("https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/refs/heads/main/"
       "dictionaries/{}_wordlist.combined.gz?format=TEXT")
ROOT = Path(__file__).resolve().parent.parent
FLAG_SENTENCES_PER_USE = 20_000
WORD_RE = re.compile(r"^ word=(.+?),f=(\d+)(?:,(.*))?$")
SHORTCUT_RE = re.compile(r"^ {2}shortcut=(.+?),f=whitelist$")


def load_lines(src: Path, lang: langs.Lang):
    if not src.exists():
        src.parent.mkdir(parents=True, exist_ok=True)
        url = URL.format(lang.aosp)
        print(f"downloading {url}")
        with urllib.request.urlopen(url, timeout=60) as r:
            src.write_bytes(base64.b64decode(r.read()))
    with gzip.open(src, "rt", encoding="utf-8") as f:
        return f.read().splitlines()


def keep(word: str, lang: langs.Lang = langs.ENGLISH) -> bool:
    return lang.keep(word)


def parse(lines, lang: langs.Lang, min_freq: int, scan=None, stats=None):
    """
    (groups, whitelist) of an AOSP list: lowercase key -> [(spelling, frequency, offensive)], and typo -> fix.
    With a corpus [scan] (corpus.Scan), a word below [min_freq] but at least lang.rescue_floor is kept when the sentences
    use it lang.rescue_uses times: the AOSP list is built from written text and rates everyday spoken forms
    ("solltest", "penses") low. A word the list lacks altogether ("uomo", "überhaupt") is added when the sentences write
    it as an ordinary word lang.corpus_uses times; see corpus_words. The sentences then also decide three more things, in
    this order: English words the list leaked are dropped (drop_english), "possibly offensive" marks on common words are
    cleared (clear_flags) and a word's capital letter is put right (recase). A dict passed as [stats] gets the lists
    "english" and "cleared".
    """
    floor = min_freq if scan is None else min(min_freq, lang.rescue_floor)
    groups: dict[str, list[tuple[str, int, bool]]] = {}
    whitelist: dict[str, str] = {}
    pending_typo = None
    for line in lines:
        m = WORD_RE.match(line)
        if m:
            word, freq, rest = lang.normalise(m.group(1)), int(m.group(2)), m.group(3) or ""
            if "not_a_word=true" in rest:
                pending_typo = lang.lower(word)
                continue
            pending_typo = None
            if freq >= floor and lang.keep(word):
                groups.setdefault(lang.lower(word), []).append((word, freq, "possibly_offensive=true" in rest))
            continue
        s = SHORTCUT_RE.match(line)
        if s and pending_typo and lang.keep(pending_typo) and len(s.group(1)) <= 24:
            whitelist[pending_typo] = lang.normalise(s.group(1))
    if scan is not None and floor < min_freq:
        for key in list(groups):
            uses = scan.uses(key)
            rescued = uses >= lang.rescue_uses
            # A rescued word is at least as frequent as its sentences say ("é" is 30 in the Portuguese list).
            bump = estimate_freq(uses) if rescued else 0
            groups[key] = [(w, max(f, bump) if rescued else f, off) for w, f, off in groups[key]
                           if f >= (floor if rescued else min_freq)]
            if not groups[key]:
                del groups[key]
    if scan is not None:
        for key, (spelling, freq) in corpus_words(lang, scan, groups).items():
            groups[key] = [(spelling, freq, False)]
        english = drop_english(groups, lang, scan)
        cleared = clear_flags(groups, lang, scan)
        recase(groups, lang, scan)
        if stats is not None:
            stats["english"], stats["cleared"] = english, cleared
    return groups, whitelist


def drop_english(groups, lang: langs.Lang, scan):
    """
    Removes the English words of langs.ENGLISH_WORDS that the sentences do not use langs.english_support times on their
    own: the AOSP lists of other languages contain "and" and "the" at ordinary frequencies, and the rescue of rare words
    would add "shirt" (from "T-shirt"). A word the language itself uses ("one" in Polish, "time" in Norwegian) stays, and
    so does one on the language's own keep_english list (Turkish "of"). Returns the dropped keys.
    """
    need = langs.english_support(scan.sentences)
    dropped = [k for k in groups
               if k in langs.ENGLISH_WORDS and k not in lang.keep_english and scan.uses_alone(k) < need]
    for k in dropped:
        del groups[k]
    return dropped


def clear_flags(groups, lang: langs.Lang, scan):
    """
    Clears the "possibly offensive" mark on common words. The AOSP mark lands on ordinary words (German "kommen", French
    "sein", Spanish "perro", Turkish "açtı") and a flagged word is never suggested or corrected to. A mark is cleared when
    the word is at least lang.flag_freq frequent in the AOSP list, or the sentences use it once in 20,000 sentences (8 times
    at least), or it is on the language's list of harmless words (lang.harmless: rare ordinary words such as German
    "jüdisch" that no threshold reaches), unless it is on the language's list of vulgar words (lang.vulgar). Returns the
    cleared keys.
    """
    need = max(8, scan.sentences // FLAG_SENTENCES_PER_USE)
    cleared = []
    for key, variants in groups.items():
        if key in lang.vulgar or not any(v[2] for v in variants):
            continue
        if (key in lang.harmless or max(v[1] for v in variants) >= lang.flag_freq or scan.uses(key) >= need):
            groups[key] = [(w, f, False) for w, f, _ in variants]
            cleared.append(key)
    return cleared


def display_of(key: str, variants) -> str:
    """The form shown for a word: the lowercase one unless a capitalised form is clearly the more common one."""
    lower = [v for v in variants if v[0] == key]
    best = max(variants, key=lambda v: v[1])
    return lower[0][0] if lower and lower[0][1] >= best[1] else best[0]


def recase(groups, lang: langs.Lang, scan):
    """
    Puts a word's capital letter right where the sentences contradict the AOSP list. The list spells many words only one
    way: all lowercase for German nouns ("auto", "plan", "chef"), the form of a sentence start for Turkish verbs
    ("Yoruldum"), all capitals for a real word ("OS" for Spanish "os", "USA" for Italian "usa"). When the sentences
    write a word usually capitalised inside a sentence (corpus.Scan.capital_level) it is shown capitalised; when they
    write it in lowercase at least five times and four times as often as in capitals it is shown in lowercase.
    """
    for key, variants in groups.items():
        freq = max(v[1] for v in variants)
        offensive = any(v[2] for v in variants)
        if display_of(key, variants) != key:
            if scan.lowercase_wins(key):
                groups[key] = [(key, freq, offensive)]
        elif scan.capital_level(key) >= 1:
            capitalised = [v for v in variants if v[0][:1].isupper() and lang.lower(v[0]) == key]
            spelling = max(capitalised, key=lambda v: v[1])[0] if capitalised else lang.upper_first(key)
            groups[key] = [(spelling, freq, offensive)]


def estimate_freq(uses: int) -> int:
    """
    A frequency (AOSP's 0..255 scale) for a word the sentences use [uses] times. A straight line through the AOSP
    words of es, fr, de, it and tr that the sentences use 20 times or more: f = 64 + 23 * log10(uses). The fit is loose
    (r = 0.45: written and spoken language differ) but it puts "vi" and "uomo" among the words around them.
    """
    return max(1, min(200, round(64 + 23 * math.log10(max(uses, 1)))))


def corpus_words(lang: langs.Lang, scan, known):
    """
    Words of the sentences that [known] (key -> variants) lacks: key -> (spelling, frequency). Two letters or more, typed
    with the language's alphabet and written lowercase (or, in German, as a noun) at least lang.corpus_uses times; the
    frequency comes from the count (estimate_freq): "uomo" (about 1,500 uses) gets 137, "vi" (4,690) 148.
    """
    out = {}
    for key in set(scan.low) | set(scan.cap_mid):
        n = scan.written_lowercase(key)
        if n < lang.corpus_uses or len(key) < 2 or key in known or not lang.keep(key):
            continue
        if any(c in key for c in lang.corpus_skip):
            continue
        freq = estimate_freq(n)
        noun = lang.capitals and scan.cap_mid[key] > scan.low[key]
        out[key] = (lang.upper_first(key) if noun else key, freq)
    return out


def entries_of(groups):
    """(key bytes, frequency, offensive, display or None) per word, sorted by key bytes."""
    entries = []
    for key, variants in groups.items():
        freq = max(v[1] for v in variants)
        offensive = any(v[2] for v in variants)
        # Show the lowercase form unless a capitalised form is clearly the more common one ("American", "I").
        display = display_of(key, variants)
        entries.append((key.encode("utf-8"), freq, offensive, display if display != key else None))
    entries.sort(key=lambda e: e[0])
    return entries


def pack(entries) -> bytes:
    """The KBD1 file for [entries] (see the layout at the top)."""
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
    return b"KBD1" + struct.pack("<I", len(entries)) + struct.pack(f"<{len(offsets)}I", *offsets) + bytes(blob)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--lang", default="en_US", help="one of: " + ", ".join(langs.LANGS))
    ap.add_argument("--min-freq", type=int, help="lowest frequency kept (default: the language's, see langs.py)")
    ap.add_argument("--src", type=Path, help="the AOSP list (default tmp/<lang>_wordlist.combined.gz, downloaded if missing)")
    ap.add_argument("--out", type=Path, default=ROOT / "app" / "src" / "main" / "assets" / "dict")
    ap.add_argument("--sweep", help="comma-separated cut-offs: print words and size for each and write nothing")
    ap.add_argument("--tatoeba", type=Path, help="Tatoeba sentences that rescue everyday words below the cut-off "
                    "(default tmp/<iso3>_sentences.tsv.bz2, downloaded if missing; never used for English)")
    ap.add_argument("--no-rescue", action="store_true", help="do not read the sentences")
    ap.add_argument("--whitelist", action="store_true", help="also write <lang>.whitelist.tsv from the list's typo "
                    "shortcuts (English always does; the other lists have one or two, such as French re -> le)")
    args = ap.parse_args()
    lang = langs.get(args.lang)
    src = args.src or ROOT / "tmp" / f"{lang.aosp}_wordlist.combined.gz"
    lines = load_lines(src, lang)
    scan = None
    if not lang.legacy and not args.no_rescue:
        sentences = args.tatoeba or ROOT / "tmp" / f"{lang.iso3}_sentences.tsv.bz2"
        corpus.download(sentences, lang.iso3)
        scan = corpus.Scan(lang, sentences)

    if args.sweep:
        # Parse once at the lowest cut-off, then cut it down.
        cuts = sorted(int(c) for c in args.sweep.split(","))
        for cut in cuts:
            groups, _ = parse(lines, lang, cut, scan)
            data = pack(entries_of(groups))
            print(f"min-freq {cut:3d}  words={struct.unpack_from('<I', data, 4)[0]:7d}  bin={len(data)/1024:7.0f} KB")
        return 0

    min_freq = lang.min_freq if args.min_freq is None else args.min_freq
    stats = {}
    groups, whitelist = parse(lines, lang, min_freq, scan, stats)
    entries = entries_of(groups)
    data = pack(entries)
    args.out.mkdir(parents=True, exist_ok=True)
    (args.out / f"{lang.id}.bin").write_bytes(data)
    if lang.legacy or (args.whitelist and whitelist):
        with open(args.out / f"{lang.id}.whitelist.tsv", "w", encoding="utf-8") as f:
            for typo in sorted(whitelist):
                f.write(f"{typo}\t{whitelist[typo]}\n")
    offensive = sum(1 for e in entries if e[2])
    print(f"{lang.id}: words={len(entries)} offensive={offensive} whitelist={len(whitelist)} "
          f"bin={len(data)/1024:.0f} KB (min-freq {min_freq})")
    if scan is not None:
        top = sorted((k for k, vs in groups.items() if any(v[2] for v in vs)), key=lambda k: -max(v[1] for v in groups[k]))
        print(f"  offensive marks cleared: {len(stats['cleared'])}; still marked, most frequent first: "
              + ", ".join(f"{k}:{max(v[1] for v in groups[k])}" for k in top[:15]))
        print(f"  English words dropped: {len(stats['english'])}: {', '.join(sorted(stats['english']))}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
