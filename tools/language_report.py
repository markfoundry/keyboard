#!/usr/bin/env python3
"""Measures every language that has assets and prints the tables of tools/LANGUAGES.md: words, file sizes, how many words
of held-out Tatoeba sentences the dictionary knows, how often the next-word table has the real next word among its
three, five spot-checks of its predictions, how many "possibly offensive" marks were cleared and which 15 most frequent
marks remain, and the typo benchmark if tmp/language-bench.txt exists.

Run:  python3 -I -B tools/language_report.py            (prints the tables)
      python3 -I -B tools/language_report.py --write    (replaces the block between the markers in tools/LANGUAGES.md)
The sentences come from tmp/<iso3>_sentences.tsv.bz2 (downloaded by build_next.py) and the held-out slice is the one
build_next.py kept out of the tables. The typo benchmark is LanguageBenchmark.kt: run it with LANGUAGE_BENCH=1 first.
"""
import argparse
import re
import struct
import sys
from multiprocessing import Pool
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_dict as bd  # noqa: E402
import build_next as bn  # noqa: E402
import corpus  # noqa: E402
import langs  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app/src/main/assets/dict"
DOC = ROOT / "tools/LANGUAGES.md"
START, END = "<!-- tables:start -->", "<!-- tables:end -->"
ORDER = ["es", "fr", "de", "pt_BR", "it", "nl", "tr", "pl", "sv", "ro", "cs", "da", "nb", "fi"]


def measure(lang_id: str):
    lang = langs.get(lang_id)
    raw, keys, shown, offensive = bn.read_dict(ASSETS / f"{lang_id}.bin")
    ids = {k: i for i, k in enumerate(keys)}
    path = ROOT / "tmp" / f"{lang.iso3}_sentences.tsv.bz2"
    corpus.download(path, lang.iso3)
    scan = corpus.Scan(lang, path)
    names = scan.names()
    held = [lang.tokens(text) for sid, text in corpus.sentences(path) if corpus.is_held_out(sid, corpus.HOLDOUT)]
    tokens = [t for s in held for t in s]
    known_all = sum(t in ids for t in tokens)
    plain = [t for t in tokens if t not in names]
    known_plain = sum(t in ids for t in plain)
    # The same words without what the sentences add (see build_dict.parse): the AOSP list cut at the language's cut-off.
    lines = bd.load_lines(ROOT / "tmp" / f"{lang.aosp}_wordlist.combined.gz", lang)
    aosp = bd.parse(lines, lang, lang.min_freq)[0]
    stats = {}
    groups = bd.parse(lines, lang, lang.min_freq, scan, stats)[0]
    marked = sorted(((max(v[1] for v in vs), k) for k, vs in groups.items() if any(v[2] for v in vs)), reverse=True)
    aosp_plain = sum(t in aosp for t in plain)
    _, table, _ = bn.read_table(ASSETS / f"{lang_id}.next.bin")
    follow_ok = bn.follower_ok_flags(lang, keys, shown, offensive, names)
    hits = bn.next_word_hits(table, [[ids.get(t) for t in s] for s in held], follow_ok)
    spot = []
    for w in lang.probes:
        row = table.get(ids[w]) if w in ids else None
        spot.append((w, [shown[x] for x in row if x != bn.NONE] if row else None))
    start = table.get(bn.START)
    spot.append(("(start)", [shown[x] for x in start if x != bn.NONE] if start else None))
    count = struct.unpack_from("<I", raw, 4)[0]
    return {
        "id": lang_id, "words": count, "bin": (ASSETS / f"{lang_id}.bin").stat().st_size,
        "next": (ASSETS / f"{lang_id}.next.bin").stat().st_size, "contexts": len(table),
        "known_all": 100 * known_all / len(tokens), "known_plain": 100 * known_plain / len(plain),
        "known_aosp": 100 * aosp_plain / len(plain), "from_sentences": count - len(aosp),
        "tokens": len(tokens), "hits": hits, "spot": spot, "offensive": sum(offensive),
        "cleared": len(stats["cleared"]), "marked": marked, "english": len(stats["english"]),
    }


def benchmark():
    path = ROOT / "tmp/language-bench.txt"
    out = {}
    if path.exists():
        for line in path.read_text(encoding="utf-8").splitlines():
            m = re.match(r"(\S+)\s+(\d+)\s+(\d+) \|\s+([\d.]+)%\s+([\d.]+)%\s+([\d.]+)%", line)
            if m:
                out[m.group(1)] = (float(m.group(4)), float(m.group(5)), float(m.group(6)))
    return out


def tables(rows, bench):
    kb = lambda n: f"{n / 1024:,.0f}"
    lines = ["| Language | Words | From sentences | .bin KB | .next.bin KB | Known tokens | AOSP list alone | Next word in top 3 | Typo top-1 | Typo top-3 |",
             "|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|"]
    total_bin = total_next = 0
    for r in rows:
        b = bench.get(r["id"])
        hit = re.search(r"suggested ([\d.]+)%", r["hits"])
        lines.append(f"| {r['id']} | {r['words']:,} | {r['from_sentences']:,} | {kb(r['bin'])} | {kb(r['next'])} | "
                     f"{r['known_all']:.1f}% ({r['known_plain']:.1f}%) | {r['known_aosp']:.1f}% | "
                     f"{hit.group(1) + '%' if hit else '-'} | " + (f"{b[0]:.1f}% | {b[1]:.1f}% |" if b else "- | - |"))
        total_bin += r["bin"]
        total_next += r["next"]
    lines.append(f"| **total** | | | {kb(total_bin)} | {kb(total_next)} | | | | | |")
    lines.append("")
    lines.append(f"Added in total: {(total_bin + total_next) / 1e6:.2f} MB ({(total_bin + total_next) / 2 ** 20:.2f} MiB).")
    lines.append("")
    lines.append("Known tokens: share of the words of held-out Tatoeba sentences that the dictionary has; in brackets the same "
                 "with the stock names (Tom, Mary, Boston...) left out. AOSP list alone: the same (names left out) for the AOSP "
                 "list cut at the same frequency, without the words the sentences add. Next word: of the words that follow a known word in "
                 "those sentences (and may be suggested), how often the real one is among the table's three.")
    lines.append("")
    lines.append("English words dropped and offensive marks (`build_dict.clear_flags`: cleared on a word at least "
                 f"{langs.get('es').flag_freq} frequent in the AOSP list, used once in 20,000 sentences or on the language's `harmless` list, "
                 "unless it is on its `vulgar` list). Left: marks still on the list, with the 15 most frequent and their AOSP frequency.")
    lines.append("")
    lines.append("| Language | English words dropped | Marks cleared | Marks left | 15 most frequent marks left |")
    lines.append("|---|---:|---:|---:|---|")
    for r in rows:
        left = ", ".join(f"{k} {f}" for f, k in r["marked"][:15]) or "(none: the AOSP list has no marks)"
        lines.append(f"| {r['id']} | {r['english']} | {r['cleared']} | {len(r['marked'])} | {left} |")
    lines.append("")
    lines.append("Spot-checks of the next-word tables (the three words offered after each word; `(start)` is a sentence start):")
    lines.append("")
    lines.append("| Language | After | Offered |")
    lines.append("|---|---|---|")
    for r in rows:
        for i, (w, got) in enumerate(r["spot"]):
            lines.append(f"| {r['id'] if i == 0 else ''} | {w} | {', '.join(got) if got else '(no row)'} |")
    return "\n".join(lines)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--write", action="store_true", help="update the tables in tools/LANGUAGES.md")
    args = ap.parse_args()
    ids = [i for i in ORDER if (ASSETS / f"{i}.bin").exists() and (ASSETS / f"{i}.next.bin").exists()]
    with Pool(min(7, len(ids))) as pool:
        rows = pool.map(measure, ids)
    text = tables(rows, benchmark())
    if not args.write:
        print(text)
        return 0
    doc = DOC.read_text(encoding="utf-8")
    a, b = doc.index(START) + len(START), doc.index(END)
    DOC.write_text(doc[:a] + "\n\n" + text + "\n\n" + doc[b:], encoding="utf-8")
    print(f"wrote {DOC}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
