"""Reads a Tatoeba export (CC BY 2.0 FR, see NOTICE) and counts how each word is written: in lowercase, capitalised at
the start of a sentence, or capitalised inside one. Only counts leave this module. Two things use them: build_dict.py
keeps words of the AOSP list that are too rare there but common in these everyday sentences, and build_next.py leaves
the stock names (Tatoeba is full of "Tom" and "Mary") out of the suggestions and out of the held-out measurement.
"""
import bz2
import re
import urllib.request
from collections import Counter
from pathlib import Path

import langs

TATOEBA_URL = "https://downloads.tatoeba.org/exports/per_language/{0}/{0}_sentences.tsv.bz2"
# A word, or a mark that ends a sentence or opens a quotation: the word after it starts a sentence.
_PIECE = re.compile(f"({langs.TOKEN.pattern})|([.!?…:;\"«»„“”()\\[\\]¡¿])")
# The site's own name turns up in sentences about it; it is not a word of the language.
_NOT_WORDS = {"tatoeba", "toki", "pona", "lojban"}
HOLDOUT = 20  # one sentence in this many (by Tatoeba id) is kept aside to measure the dictionary on


def sentences(path: Path):
    """(Tatoeba id, text) for every sentence of a downloaded export."""
    with bz2.open(path, "rt", encoding="utf-8") as f:
        for line in f:
            parts = line.rstrip("\n").split("\t")
            if len(parts) >= 3:
                yield parts[0], parts[2]


def is_held_out(sentence_id: str, holdout: int) -> bool:
    return holdout > 0 and sentence_id.isdigit() and int(sentence_id) % holdout == 0


def download(path: Path, iso3: str):
    if not path.exists():
        path.parent.mkdir(parents=True, exist_ok=True)
        url = TATOEBA_URL.format(iso3)
        print(f"downloading {url}")
        with urllib.request.urlopen(url, timeout=120) as r:
            path.write_bytes(r.read())


class Scan:
    """How often each word (by lowercase key) is written lowercase, capitalised at a sentence start and capitalised
    inside a sentence, and, for languages that capitalise nouns, how often the word before it is a determiner."""

    def __init__(self, lang: langs.Lang, path: Path, holdout: int = HOLDOUT):
        self.lang = lang
        self.low, self.cap_start, self.cap_mid, self.after_det = Counter(), Counter(), Counter(), Counter()
        for sid, text in sentences(path):
            if is_held_out(sid, holdout):
                continue
            start, prev = True, None
            for m in _PIECE.finditer(lang.normalise(text)):
                tok = m.group(1)
                if tok is None:
                    start = True
                    continue
                if "'" in tok and not lang.apostrophes:
                    start, prev = False, None  # "tom'un": a name and its suffix, nothing to count
                    continue
                key = lang.lower(tok)
                if key == tok:
                    self.low[key] += 1
                elif tok[:1].isupper() and not tok.isupper():
                    if start:
                        self.cap_start[key] += 1
                    else:
                        self.cap_mid[key] += 1
                        if prev in lang.determiners:
                            self.after_det[key] += 1
                start, prev = False, key

    def is_name(self, key: str) -> bool:
        """Written with a capital inside a sentence at least 20 times, and 9 times in 10 or more. German capitalises every
        noun, so there a name must also follow an article in at most 8 in 100 ("der Hund" 70, "Tom" 3, "Boston" 0)."""
        mid = self.cap_mid[key]
        if mid < 20 or self.low[key] * 9 > mid:
            return False
        return not self.lang.capitals or self.after_det[key] <= 0.08 * mid

    def uses(self, key: str) -> int:
        """How many times the word was written as an ordinary word. A name counts for nothing."""
        if key in _NOT_WORDS or self.is_name(key):
            return 0
        n = self.low[key] + self.cap_start[key]
        return n + self.cap_mid[key] if self.lang.capitals else n

    def written_lowercase(self, key: str) -> int:
        """How many times the word was written as an ordinary word in the middle of a sentence, where a capital means
        something: a lowercase spelling, or for a language that capitalises nouns any spelling of a word that is not a
        name. Sentence starts never count (every sentence of the export opens with a capital)."""
        if key in _NOT_WORDS or self.is_name(key):
            return 0
        return self.low[key] + (self.cap_mid[key] if self.lang.capitals else 0)

    def names(self):
        return {k for k in self.cap_mid if self.is_name(k)}
