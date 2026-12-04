#!/usr/bin/env python3
"""Turns the "How We Swipe" logs into one small trace file for the opt-in glide benchmark (GlideRealSwipeBenchmark).

The dataset (L. A. Leiva, S. Kim, W. Cui, X. Bi, A. Oulasvirta, MobileHCI 2021, MIT licence) is not part of this repo.
Get swipelogs.zip from https://osf.io/sj67f/ , unzip it, then:

    python3 tools/glide_dataset.py /path/to/swipelogs tmp/hws-traces.tsv
    GLIDE_DATASET=$PWD/tmp/hws-traces.tsv ./gradlew :app:testDebugUnitTest --tests '*GlideRealSwipeBenchmark*'

One line per swipe the test site accepted (is_err = 0, exactly one stroke for the word):

    user <TAB> word <TAB> previous word or "-" <TAB> x0,y0,x1,y1,...

x and y are fractions of the width and height of the keyboard that user saw, so the benchmark can place them on any
keyboard. That keyboard was a plain QWERTY, ten keys wide, with three letter rows each 1/3.7 of its height (the bottom
row is 0.7 of a row high); see js/keyboard-impl.js in https://github.com/luileito/swipetest .
"""
import glob
import os
import sys


def strokes(path):
    """Yields (sentence, word, is_err, [(x, y)]) for each touchstart..touchend run in one log file."""
    cur = None
    with open(path, errors="replace") as f:
        next(f, None)
        for line in f:
            p = line.split()
            if len(p) != 12:  # a few rows have a word with a space in it, or no error flag
                cur = None
                continue
            sentence, _, kw, kh, ev, x, y, _, _, _, word, err = p
            try:
                pt = (float(x) / float(kw), float(y) / float(kh))
            except (ValueError, ZeroDivisionError):
                cur = None
                continue
            if ev == "touchstart":
                cur = [sentence, word, err, [pt]]
            elif cur is not None and cur[0] == sentence and cur[1] == word:
                if pt != cur[3][-1]:
                    cur[3].append(pt)
                if ev == "touchend":
                    yield cur
                    cur = None
            else:
                cur = None


def main(src, dst):
    logs = sorted(glob.glob(os.path.join(src, "*.log")))
    kept = dropped = 0
    with open(dst, "w") as out:
        for log in logs:
            user = os.path.basename(log)[:-4]
            # Group the strokes of one word of one sentence; keep the word only when it took a single clean stroke.
            groups = []
            for sentence, word, err, pts in strokes(log):
                if groups and groups[-1][0] == sentence and groups[-1][1] == word:
                    groups[-1][2].append((err, pts))
                else:
                    groups.append((sentence, word, [(err, pts)]))
            pos = {}
            for sentence, word, tries in groups:
                tokens = sentence.split("_")
                # The words of a sentence are swiped in order, so look for this one after the last one found.
                start = pos.get(sentence, 0)
                at = next((i for i in range(start, len(tokens)) if tokens[i] == word), -1)
                prev = "-"
                if at >= 0:
                    pos[sentence] = at + 1
                    if at > 0:
                        prev = tokens[at - 1].lower()
                w = word.lower()
                ok = len(tries) == 1 and tries[0][0] == "0" and len(tries[0][1]) >= 3 and w.isascii() and w.isalpha()
                if not ok:
                    dropped += 1
                    continue
                if not (prev.isascii() and prev.isalpha()):
                    prev = "-"
                coords = ",".join("%.4f,%.4f" % pt for pt in tries[0][1])
                out.write("%s\t%s\t%s\t%s\n" % (user, w, prev, coords))
                kept += 1
    print("%d users, %d swipes kept, %d dropped (wrong, retried or not plain letters)" % (len(logs), kept, dropped))


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
