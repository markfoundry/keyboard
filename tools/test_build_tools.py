"""Unit tests for the pure parts of the word-list tools. Run: python3 -m unittest discover -s tools -p 'test_*.py'"""
import tempfile
import unittest
import zlib
from collections import Counter
from pathlib import Path

import build_hinglish as bh
import build_next as bn


class TokensTest(unittest.TestCase):
    def test_lowercases_and_keeps_inner_apostrophes(self):
        self.assertEqual(bh.tokens("Don’t STOP me, I'm here"), ["don't", "stop", "me", "i'm", "here"])

    def test_drops_mentions_links_tags_and_stretched_words(self):
        text = "@Ishan bhai see https://x.co/a and www.y.in #trending sooo plzzz ok"
        self.assertEqual(bh.tokens(text), ["bhai", "see", "and", "ok"])

    def test_drops_digits_and_overlong_words(self):
        self.assertEqual(bh.tokens("1 video bna2 " + "a" * 25), ["video", "bna"])

    def test_a_trailing_apostrophe_is_not_part_of_the_word(self):
        self.assertEqual(bh.tokens("the students' books"), ["the", "students", "books"])


class MappedTest(unittest.TestCase):
    def test_ends_of_the_scale(self):
        self.assertEqual(bh.mapped(3, 3, 20000), 60)
        self.assertEqual(bh.mapped(20000, 3, 20000), 250)

    def test_log_scale_and_monotonic(self):
        mid = bh.mapped(245, 3, 20000)  # about the geometric middle of 3 and 20000
        self.assertTrue(150 <= mid <= 160, mid)
        values = [bh.mapped(c, 3, 20000) for c in (3, 10, 100, 1000, 20000)]
        self.assertEqual(values, sorted(values))

    def test_counts_below_the_floor_and_a_flat_range_do_not_fail(self):
        self.assertEqual(bh.mapped(1, 3, 20000), 60)
        self.assertEqual(bh.mapped(5, 5, 5), 250)


class OffensiveTest(unittest.TestCase):
    def test_flags_abuse_but_not_ordinary_words(self):
        for w in ("chutiya", "madarchod", "bc"):
            self.assertTrue(bh.is_offensive(w), w)
        for w in ("kya", "hai", "bhai", "chutney", "kuttu"):
            self.assertFalse(bh.is_offensive(w), w)


class OneEditTest(unittest.TestCase):
    def test_all_four_kinds_of_edit(self):
        vocab = {"don't", "the", "hello", "that", "tea"}
        self.assertEqual(bh.one_edit("dont", vocab), {"don't"})    # insertion of an apostrophe
        self.assertEqual(bh.one_edit("teh", vocab), {"the", "tea"})  # swap of neighbours, substitution
        self.assertEqual(bh.one_edit("helo", vocab), {"hello"})    # insertion
        self.assertEqual(bh.one_edit("thatt", vocab), {"that"})    # deletion
        self.assertEqual(bh.one_edit("the", vocab), set())         # never the word itself; "tea" is two edits


class EnglishTyposTest(unittest.TestCase):
    english = {"don't": (185, False), "the": (222, False), "thank": (150, False), "you": (171, False),
               "in": (210, False), "hi": (97, False), "a": (208, False), "lot": (150, False)}
    whitelist = {"alot": "a lot", "un": "in"}

    def typos(self, counts, raw, kept=None, rewrites=None, bigrams=None, **kw):
        rewrites = rewrites or {}
        rewrite_rows = Counter({t: sum(c.values()) for t, c in rewrites.items()})
        return bh.english_typos(counts, raw, kept or {}, rewrite_rows, rewrites, bigrams or {}, self.english,
                                self.whitelist, lambda c: bh.mapped(c, 3, 20000), **kw)

    def test_a_word_the_annotators_rewrote_as_english_is_dropped(self):
        out = self.typos({"dont": 12}, {"dont": 10}, rewrites={"dont": Counter({"don't": 9})})
        self.assertEqual(out, {"dont": "1 edit from don't"})

    def test_a_word_the_annotators_kept_stays(self):
        out = self.typos({"dont": 12}, {"dont": 10}, kept={"dont": 6}, rewrites={"dont": Counter({"don't": 4})})
        self.assertEqual(out, {})

    def test_a_chat_spelling_typed_often_stays(self):
        self.assertEqual(self.typos({"nhi": 2609}, {"nhi": 2601}, rewrites={"nhi": Counter({"hi": 2000})}), {})

    def test_only_raw_comments_count_towards_typed_often(self):
        out = self.typos({"goverment": 59}, {"goverment": 10}, rewrites={"goverment": Counter({"the": 9})})
        self.assertIn("goverment", out)

    def test_whitelist_keys_unless_the_annotators_keep_them(self):
        out = self.typos({"alot": 9, "un": 98}, {"alot": 8, "un": 81}, kept={"un": 61})
        self.assertEqual(out, {"alot": "whitelist -> a lot"})

    def test_run_ons_the_comments_write_apart(self):
        out = self.typos({"thankyou": 98, "aa": 842}, {"thankyou": 95, "aa": 616},
                         bigrams={("thank", "you"): 1377, ("a", "a"): 6})
        self.assertEqual(out, {"thankyou": "run-on thank you"})

    def test_english_words_and_words_never_typed_raw_are_never_typos(self):
        self.assertEqual(self.typos({"the": 5000, "nahin": 40}, {"the": 4000}), {})


class CapitalsTest(unittest.TestCase):
    @staticmethod
    def rows(*texts):
        return [bh.Comment("", [t, "", ""]) for t in texts]

    def test_counts_only_away_from_a_sentence_start(self):
        caps = bh.Capitals(self.rows("Main India gaya. Sir ne kaha", "kal india aur India", "IPO aaya, ab IPO"))
        self.assertEqual((caps.title["india"], caps.lower["india"]), (2, 1))
        self.assertEqual(caps.title["sir"], 0)  # first word of a sentence
        self.assertEqual(caps.upper["ipo"], 1)
        self.assertEqual(caps.form["india"], "India")

    def test_english_display_follows_the_annotators(self):
        texts = ["haan sir ji"] * 5 + ["ab matlab kya"] * 5 + ["jai Ram ji"] * 10 + ["toh ram bhi"] * 3
        caps = bh.Capitals(self.rows(*texts))
        self.assertEqual(caps.english_display("sir", "Sir", True), (None, False))
        self.assertEqual(caps.english_display("matlab", "MATLAB", False), (None, False))
        self.assertEqual(caps.english_display("ram", "RAM", False), ("Ram", True))
        self.assertEqual(caps.english_display("i", "I", False), ("I", False))
        self.assertEqual(caps.english_display("india", "India", True), ("India", True))  # too few sightings


class NameFlagsTest(unittest.TestCase):
    def test_a_name_must_beat_its_lowercase_form_clearly(self):
        keys = ["american", "march", "india", "may", "nasa", "i'm", "bitch"]
        shown = ["American", "March", "India", "may", "NASA", "I'm", "Bitch"]
        offensive = [False, False, False, False, False, False, True]
        variants = {"american": {"American": 153, "american": 72}, "march": {"March": 145, "march": 119},
                    "india": {"India": 137}, "may": {"may": 164}, "nasa": {"NASA": 120}, "i'm": {"I'm": 190},
                    "bitch": {"Bitch": 100}}
        flags = bn.name_flags(keys, shown, offensive, variants)
        self.assertEqual(flags, [True, False, True, False, False, True, False])

    def test_is_title(self):
        self.assertTrue(bn.is_title("India"))
        self.assertTrue(bn.is_title("McDonald"))
        self.assertFalse(bn.is_title("NASA"))
        self.assertFalse(bn.is_title("iPhone"))
        self.assertFalse(bn.is_title("I"))


class TableTest(unittest.TestCase):
    def test_kbn2_round_trip_with_ids_past_sixteen_bits(self):
        names = [False] * 70_010
        names[70_001] = True
        entries = [(5, 70_000, 69_999, bn.NONE), (bn.START, 1, bn.NONE, bn.NONE), (70_000, 1, 2, 3)]
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "t.next.bin"
            bn.write_table(path, b"dictionary bytes", entries, names)
            crc, table, bits = bn.read_table(path)
        self.assertEqual(crc, zlib.crc32(b"dictionary bytes"))
        self.assertEqual(table[5], (70_000, 69_999, bn.NONE))
        self.assertEqual(table[70_000], (1, 2, 3))
        self.assertEqual(list(table)[-1], bn.START)  # the sentence start sorts last
        self.assertEqual([i for i in range(len(names)) if bits[i >> 3] >> (i & 7) & 1], [70_001])

    def test_an_id_outside_the_dictionary_fails_the_build(self):
        with tempfile.TemporaryDirectory() as d, self.assertRaises(AssertionError):
            bn.write_table(Path(d) / "t.bin", b"x", [(0, 5, bn.NONE, bn.NONE)], [False] * 3)

    def test_top_followers_keeps_three_best_and_drops_rare_contexts(self):
        pairs = Counter({(1, 2): 9, (1, 3): 7, (1, 4): 5, (1, 5): 4, (1, 6): 1, (2, 3): 2})
        ok = [True] * 7
        ok[3] = False  # e.g. a proper noun
        out = bn.top_followers(pairs, pairs, Counter({1: 26, 2: 2}), ok, min_prev=4, min_pair=2)
        self.assertEqual(out, [(1, 2, 4, 5)])


if __name__ == "__main__":
    unittest.main()
