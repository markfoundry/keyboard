#!/usr/bin/env python3
"""Builds app/src/main/assets/emoji/emoji.tsv from Unicode's emoji-test.txt and CLDR English annotations.

Both are under the Unicode License (see NOTICE). Pictures are not bundled: the phone's own emoji font draws them.
Run:    python3 -I tools/build_emoji.py --test tmp/emoji-test.txt --annotations tmp/annotations.json \
            --derived tmp/annotations_derived.json

Output, one emoji per line, tab separated:  group \t emoji \t name \t keywords (| separated) \t skin tone variants (space separated)
Groups: 0 Smileys & People, 1 Animals & Nature, 2 Food & Drink, 3 Activities, 4 Travel & Places, 5 Objects, 6 Symbols, 7 Flags.
Skin tone variants (light to dark, one uniform tone) are folded under their base emoji and are not listed separately.
"""
import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GROUPS = {
    "Smileys & Emotion": 0, "People & Body": 0, "Animals & Nature": 1, "Food & Drink": 2, "Activities": 3,
    "Travel & Places": 4, "Objects": 5, "Symbols": 6, "Flags": 7,
}
TONES = [0x1F3FB, 0x1F3FC, 0x1F3FD, 0x1F3FE, 0x1F3FF]
LINE = re.compile(r"^([0-9A-F ]+?)\s*;\s*([a-z-]+)\s*#\s*(\S+)\s+E[0-9.]+\s+(.*)$")


def annotation_map(*paths):
    out = {}
    for p in paths:
        data = json.loads(Path(p).read_text(encoding="utf-8"))
        inner = data["annotationsDerived" if "annotationsDerived" in data else "annotations"]["annotations"]
        out.update(inner)
    return out


def lookup(ann, emoji):
    for k in (emoji, emoji.replace("️", ""), emoji + "️"):
        if k in ann:
            return ann[k]
    return None


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--test", type=Path, required=True)
    ap.add_argument("--annotations", type=Path, required=True)
    ap.add_argument("--derived", type=Path, required=True)
    ap.add_argument("--out", type=Path, default=ROOT / "app/src/main/assets/emoji/emoji.tsv")
    args = ap.parse_args()

    ann = annotation_map(args.annotations, args.derived)
    group = None
    entries = []  # (group, cps tuple, emoji str, name)
    for line in args.test.read_text(encoding="utf-8").splitlines():
        if line.startswith("# group:"):
            group = line.split(":", 1)[1].strip()
            continue
        m = LINE.match(line)
        if not m or m.group(2) != "fully-qualified" or group not in GROUPS:
            continue
        cps = tuple(int(x, 16) for x in m.group(1).split())
        entries.append((GROUPS[group], cps, "".join(chr(c) for c in cps), m.group(4).strip()))

    bases = {}
    for g, cps, e, name in entries:
        if not any(c in TONES for c in cps):
            bases[cps] = [g, e, name, []]
    for g, cps, e, name in entries:
        tones = [c for c in cps if c in TONES]
        if not tones:
            continue
        stripped = tuple(c for c in cps if c not in TONES)
        if len(set(tones)) != 1 or stripped not in bases:
            continue  # mixed-tone couples are skipped
        bases[stripped][3].append((TONES.index(tones[0]), e))

    rows = []
    for cps, (g, e, name, variants) in bases.items():
        a = lookup(ann, e)
        keywords = []
        label = name
        if a:
            label = (a.get("tts") or [name])[0]
            keywords = [k for k in a.get("default", []) if k.lower() != label.lower()]
        variants = [v for _, v in sorted(set(variants))]
        rows.append((g, e, label, "|".join(keywords), " ".join(variants if len(variants) == 5 else [])))

    # keep emoji-test order (already the keyboard order) inside each group
    order = {e: i for i, (_, _, e, _) in enumerate(entries)}
    rows.sort(key=lambda r: (r[0], order[r[1]]))

    args.out.parent.mkdir(parents=True, exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as f:
        for r in rows:
            f.write("\t".join(map(str, r)) + "\n")
    per_group = [sum(1 for r in rows if r[0] == g) for g in range(8)]
    print(f"emoji={len(rows)} per_group={per_group} bytes={args.out.stat().st_size}")
    print("sample:", rows[0][1:3], rows[len(rows)//2][1:3])
    return 0


if __name__ == "__main__":
    sys.exit(main())
