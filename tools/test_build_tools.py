"""Unit tests for the pure parts of the word-list tools. Run: python3 -m unittest discover -s tools -p 'test_*.py'"""
import bz2
import tempfile
import unittest
import zlib
from collections import Counter
from pathlib import Path

import build_dict as bd
import build_hinglish as bh
import build_next as bn
import corpus
import langs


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

    def test_a_capitalised_word_the_source_lacks_is_a_name_only_where_nouns_are_capitalised(self):
        args = (["haus", "ich"], ["Haus", "ich"], [False, False], {"ich": {"ich": 200}})
        self.assertEqual(bn.name_flags(*args), [False, False])
        self.assertEqual(bn.name_flags(*args, absent_is_name=True), [True, False])
        # German: a lowercase form 20 below the capitalised one is enough; English wants 50
        v = {"essen": {"Essen": 130, "essen": 150}, "haus": {"Haus": 150, "haus": 125}}
        self.assertEqual(bn.name_flags(["haus"], ["Haus"], [False], v, margin=20), [True])
        self.assertEqual(bn.name_flags(["haus"], ["Haus"], [False], v), [False])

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


class LanguageTablesTest(unittest.TestCase):
    def test_every_language_maps_to_its_aosp_and_tatoeba_files(self):
        expected = {"es": "spa", "fr": "fra", "de": "deu", "pt_BR": "por", "it": "ita", "nl": "nld", "tr": "tur",
                    "pl": "pol", "sv": "swe", "ro": "ron", "cs": "ces", "da": "dan", "nb": "nob", "fi": "fin"}
        for lang_id, iso3 in expected.items():
            lang = langs.get(lang_id)
            self.assertEqual((lang.id, lang.aosp, lang.iso3), (lang_id, lang_id, iso3), lang_id)
        self.assertEqual(set(langs.LANGS), set(expected) | {"en_US"})
        self.assertEqual(langs.get("en_US").iso3, "eng")
        self.assertIn("pt_BR_wordlist", bd.URL.format("pt_BR"))
        self.assertIn("/fra/fra_sentences.tsv.bz2", corpus.TATOEBA_URL.format("fra"))

    def test_an_unknown_language_stops_the_build(self):
        with self.assertRaises(SystemExit):
            langs.get("xx")

    def test_every_language_has_probes_in_its_own_alphabet(self):
        for lang in langs.LANGS.values():
            if lang.legacy:
                continue
            self.assertEqual(len(lang.probes), 5, lang.id)
            for w in lang.probes:
                self.assertTrue(lang.keep(w), f"{lang.id}: {w}")
                self.assertEqual(lang.key(w), w, f"{lang.id}: {w}")


class KeepTest(unittest.TestCase):
    def keeps(self, lang_id, *words):
        lang = langs.get(lang_id)
        return [lang.keep(w) for w in words]

    def test_english_keeps_what_it_always_kept(self):
        en = langs.ENGLISH
        self.assertTrue(all(en.keep(w) for w in ("don't", "café", "I", "O'Neill")))
        self.assertFalse(any(en.keep(w) for w in ("a-b", "x2", "", "'", "a" * 41)))
        self.assertEqual(bd.keep("don't"), True)  # the old one-argument form still works

    def test_each_alphabet_takes_its_own_letters_and_refuses_the_rest(self):
        self.assertEqual(self.keeps("es", "niño", "pingüino", "qué", "ç", "ł"), [True, True, True, False, False])
        self.assertEqual(self.keeps("de", "Straße", "Mädchen", "über", "façade", "ø"), [True, True, True, False, False])
        self.assertEqual(self.keeps("tr", "ışık", "İstanbul", "çağ", "kâr", "ł"), [True, True, True, True, False])
        self.assertEqual(self.keeps("pl", "łódź", "dziękuję", "ß", "ø"), [True, True, False, False])
        self.assertEqual(self.keeps("sv", "åka", "ö", "æ"), [True, True, False])
        self.assertEqual(self.keeps("da", "æble", "blå", "ß"), [True, True, False])
        self.assertEqual(self.keeps("cs", "řeka", "žluťoučký", "ł"), [True, True, False])
        self.assertEqual(self.keeps("ro", "mulțumesc", "ă", "ß"), [True, False, False])

    def test_scripts_other_than_latin_and_non_words_are_refused(self):
        for lang in (langs.get("fr"), langs.get("tr"), langs.get("fi")):
            self.assertFalse(any(lang.keep(w) for w in ("привет", "γειά", "a1", "x_y", "a b", "")), lang.id)

    def test_apostrophes_only_where_they_are_spelling_and_only_inside_a_word(self):
        self.assertEqual(self.keeps("fr", "l'eau", "aujourd'hui", "qu'il", "l'", "'a", "a''b", "a'b'c'd"),
                         [True, True, True, False, False, False, False])
        self.assertEqual(self.keeps("it", "dell'anno", "c'è", "un'altra", "po'"), [True, True, True, False])
        self.assertEqual(self.keeps("nl", "auto's", "zo'n"), [True, True])
        self.assertEqual(self.keeps("de", "geht's", "O'Brien"), [False, False])
        self.assertEqual(self.keeps("tr", "tom'un"), [False])

    def test_hyphens_end_a_word_as_they_do_in_the_keyboard(self):
        self.assertEqual(self.keeps("fr", "peut-être", "c'est-à-dire"), [False, False])

    def test_the_longest_key_is_forty_bytes(self):
        self.assertTrue(langs.get("de").keep("a" * 40))
        self.assertFalse(langs.get("de").keep("a" * 41))
        self.assertFalse(langs.get("de").keep("ä" * 21))  # 42 bytes

    def test_romanian_lists_one_letter_words_for_four_letters_only(self):
        ro = langs.get("ro")
        self.assertEqual([w for w in "abcdefghijklmnopqrstuvwxyz" if ro.keep(w)], list("aeio"))
        self.assertTrue(langs.get("pl").keep("w") and langs.get("sv").keep("å"))


class CasingTest(unittest.TestCase):
    def test_turkish_dotted_and_dotless_i(self):
        tr = langs.get("tr")
        self.assertEqual(tr.lower("İstanbul"), "istanbul")
        self.assertEqual(tr.lower("ISPARTA"), "ısparta")
        self.assertEqual(tr.lower("Işık"), "ışık")
        self.assertEqual(langs.get("fr").lower("İ"), "i\u0307")  # Python's own rule elsewhere, never used for keys

    def test_german_and_french_lowercase(self):
        self.assertEqual(langs.get("de").key("Straße"), "straße")
        self.assertEqual(langs.get("fr").key("L'État"), "l'état")

    def test_normalise_composes_accents_straightens_apostrophes_and_folds_romanian_cedillas(self):
        fr = langs.get("fr")
        self.assertEqual(fr.normalise("e\u0301cole"), "école")
        self.assertEqual(fr.normalise("l’eau"), "l'eau")
        self.assertEqual(langs.get("ro").normalise("mulţumesc şi Ţară"), "mulțumesc și Țară")
        self.assertEqual(fr.normalise("ş"), "ş")  # only Romanian folds it
        self.assertEqual(langs.ENGLISH.normalise("l’eau"), "l’eau")  # English input is never touched


class LanguageTokensTest(unittest.TestCase):
    def test_french_elision_stays_one_word_and_hyphens_split(self):
        fr = langs.get("fr")
        self.assertEqual(fr.tokens("L'homme est-il là ? J’ai aujourd'hui…"),
                         ["l'homme", "est", "il", "là", "j'ai", "aujourd'hui"])

    def test_italian_trailing_apostrophe_is_dropped(self):
        self.assertEqual(langs.get("it").tokens("Un po' di dell'acqua, c'è"), ["un", "po", "di", "dell'acqua", "c'è"])

    def test_turkish_lowercases_with_the_dotless_i_and_keeps_suffixed_names_whole(self):
        self.assertEqual(langs.get("tr").tokens("Işık İstanbul'a gitti."), ["ışık", "istanbul'a", "gitti"])

    def test_german_and_polish_letters_and_digits(self):
        self.assertEqual(langs.get("de").tokens("Größe 3 Äpfel"), ["größe", "äpfel"])
        self.assertEqual(langs.get("pl").tokens("Łódź, żółć!"), ["łódź", "żółć"])

    def test_english_tokens_are_what_they_were(self):
        self.assertEqual(langs.ENGLISH.tokens("Don’t STOP me, I'm here, café"), ["don't", "stop", "me", "i'm", "here", "caf"])

    def test_cased_tokens_keep_their_capitals(self):
        self.assertEqual(langs.get("de").cased_tokens("Der Hund ist Tom's"), ["Der", "Hund", "ist", "Tom's"])


AOSP = """dictionary=main:de,locale=de
 word=Haus,f=150,flags=,originalFreq=150
 word=haus,f=40,flags=,originalFreq=40
 word=Straße,f=130,flags=,originalFreq=130
 word=essen,f=140,flags=,originalFreq=140
 word=Essen,f=120,flags=,originalFreq=120
 word=Arsch,f=100,flags=possibly_offensive=true,originalFreq=100
 word=selten,f=50,flags=,originalFreq=50
 word=cafe,f=90,not_a_word=true
  shortcut=Café,f=whitelist
 word=Café,f=95,flags=,originalFreq=95
 word=façade,f=95,flags=,originalFreq=95
 word=ab-c,f=95,flags=,originalFreq=95
"""


class ParseDictTest(unittest.TestCase):
    de = langs.get("de")

    def build(self, text=AOSP, lang=None, min_freq=60, scan=None):
        lang = lang or self.de
        groups, whitelist = bd.parse(text.splitlines(), lang, min_freq, scan)
        return groups, whitelist, bd.entries_of(groups)

    def test_keys_are_lowercase_and_the_display_form_is_the_more_common_one(self):
        _, _, entries = self.build()
        by_key = {e[0].decode(): e for e in entries}
        self.assertEqual(sorted(by_key), ["arsch", "café", "essen", "haus", "straße"])
        self.assertEqual(by_key["haus"][1:], (150, False, "Haus"))       # no lowercase form at this cut-off
        self.assertEqual(by_key["essen"][1:], (140, False, None))        # the lowercase verb is the more common
        self.assertEqual(by_key["straße"][3], "Straße")

    def test_offensive_words_are_kept_and_flagged_never_dropped(self):
        _, _, entries = self.build(min_freq=60)
        self.assertEqual([e[2] for e in entries if e[0] == b"arsch"], [True])  # valid, but never suggested
        self.assertEqual([e[2] for e in entries if e[0] == b"haus"], [False])

    def test_not_a_word_entries_become_whitelist_typos_and_letters_must_fit_the_alphabet(self):
        groups, whitelist, _ = self.build()
        self.assertEqual(whitelist, {"cafe": "Café"})
        self.assertNotIn("façade", groups)   # ç is not German
        self.assertNotIn("ab-c", groups)     # hyphens end a word
        self.assertNotIn("selten", groups)   # below the cut-off

    def test_turkish_merges_dotted_capitals_into_one_key(self):
        text = " word=İstanbul,f=100,flags=,originalFreq=100\n word=istanbul,f=90,flags=,originalFreq=90\n"
        _, _, entries = self.build(text, langs.get("tr"))
        self.assertEqual([(e[0].decode(), e[1], e[3]) for e in entries], [("istanbul", 100, "İstanbul")])

    def test_romanian_cedilla_and_comma_spellings_are_one_word(self):
        text = " word=mulțumesc,f=95,flags=,originalFreq=95\n word=mulţumesc,f=93,flags=,originalFreq=93\n"
        _, _, entries = self.build(text, langs.get("ro"), 90)
        self.assertEqual([(e[0].decode(), e[1]) for e in entries], [("mulțumesc", 95)])

    def test_pack_round_trips_through_the_next_word_reader_and_sorts_by_utf8(self):
        groups, _, entries = self.build()
        data = bd.pack(entries)
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "de.bin"
            path.write_bytes(data)
            raw, keys, shown, offensive = bn.read_dict(path)
        self.assertEqual(raw, data)
        self.assertEqual(keys, ["arsch", "café", "essen", "haus", "straße"])
        self.assertEqual(keys, sorted(keys, key=lambda k: k.encode("utf-8")))
        self.assertEqual(shown, ["Arsch", "Café", "essen", "Haus", "Straße"])
        self.assertEqual(offensive, [True, False, False, False, False])
        self.assertTrue(data.startswith(b"KBD1"))


class FakeScan:
    """What corpus.Scan answers, for a handful of words."""
    def __init__(self, uses=None, lower=None, mid=None, names=()):
        self._uses, self.low, self.cap_mid = uses or {}, Counter(lower or {}), Counter(mid or {})
        self._names = set(names)

    def uses(self, key):
        return self._uses.get(key, 0)

    def written_lowercase(self, key):
        return self.low[key]


class RescueTest(unittest.TestCase):
    fr = langs.get("fr")
    text = ("dictionary=main:fr\n word=penses,f=54,flags=,originalFreq=54\n word=rare,f=54,flags=,originalFreq=54\n"
            " word=trop,f=20,flags=,originalFreq=20\n word=chat,f=120,flags=,originalFreq=120\n")

    def test_a_word_below_the_cut_is_kept_when_sentences_use_it_and_gets_a_frequency_from_them(self):
        scan = FakeScan(uses={"penses": 900, "rare": 1, "trop": 5000})
        groups, _ = bd.parse(self.text.splitlines(), self.fr, 80, scan)
        self.assertEqual(sorted(groups), ["chat", "penses"])  # "trop" is under the floor of 30: never rescued
        self.assertEqual(groups["penses"][0][1], bd.estimate_freq(900))
        self.assertEqual(groups["chat"][0][1], 120)

    def test_without_sentences_only_the_cut_decides(self):
        groups, _ = bd.parse(self.text.splitlines(), self.fr, 80, None)
        self.assertEqual(sorted(groups), ["chat"])

    def test_estimate_freq_rises_with_use_and_stays_on_the_aosp_scale(self):
        values = [bd.estimate_freq(n) for n in (1, 20, 1000, 100000, 10 ** 12)]
        self.assertEqual(values, sorted(values))
        self.assertEqual(values[0], 64)
        self.assertLessEqual(values[-1], 200)

    def test_words_missing_from_the_list_are_added_when_used_often_enough(self):
        scan = FakeScan(lower={"uomo": 1500, "vi": 8000, "raro": 19, "x": 900, "tom": 5000, "fuß": 900},
                        mid={"uomo": 0}, names={"tom"})
        scan.written_lowercase = lambda k: 0 if k == "tom" else scan.low[k]
        it = langs.get("it")
        found = bd.corpus_words(it, scan, {"già": []})
        self.assertEqual(sorted(found), ["uomo", "vi"])  # "raro" too rare, "x" one letter, "tom" a name, "fuß" not Italian
        self.assertEqual(found["vi"], ("vi", bd.estimate_freq(8000)))

    def test_german_words_with_eszett_come_from_the_aosp_list_only(self):
        scan = FakeScan(lower={"daß": 8000, "muß": 900, "dass": 9000})
        found = bd.corpus_words(langs.get("de"), scan, {"dass": []})
        self.assertEqual(found, {})  # "dass" is known already; the old spellings are not taken from the sentences

    def test_a_german_noun_is_added_capitalised(self):
        scan = FakeScan(lower={"überhaupt": 1800, "überraschung": 30}, mid={"überraschung": 700})
        scan.written_lowercase = lambda k: scan.low[k] + scan.cap_mid[k]
        found = bd.corpus_words(langs.get("de"), scan, {})
        self.assertEqual(found["überhaupt"][0], "überhaupt")
        self.assertEqual(found["überraschung"][0], "Überraschung")


class ScanTest(unittest.TestCase):
    def scan(self, lang_id, lines, holdout=0):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "x.tsv.bz2"
            rows = "".join(f"{i}\tzzz\t{text}\n" for i, text in enumerate(lines, 1))
            path.write_bytes(bz2.compress(rows.encode("utf-8")))
            return corpus.Scan(langs.get(lang_id), path, holdout)

    def test_counts_by_how_a_word_is_written_and_where(self):
        s = self.scan("fr", ["Tom aime le chat.", "Le chat dort. Mais Tom non !", "Je vois Tom et le chat"])
        self.assertEqual((s.low["chat"], s.cap_start["tom"], s.cap_mid["tom"]), (3, 1, 2))
        self.assertEqual((s.cap_start["le"], s.low["le"], s.cap_start["mais"]), (1, 2, 1))

    def test_a_capital_after_a_full_stop_or_a_question_mark_starts_a_sentence(self):
        s = self.scan("es", ["¿Dónde? Aquí. Tom: Sí"])
        self.assertEqual((s.cap_start["aquí"], s.cap_start["sí"], s.cap_mid["aquí"]), (1, 1, 0))

    def test_a_name_is_capitalised_in_the_middle_of_sentences_nine_times_in_ten(self):
        lines = [f"Hoy vi a Boston {i}" for i in range(25)] + ["la boston"] + [f"el rio {i}" for i in range(30)]
        s = self.scan("es", lines)
        self.assertTrue(s.is_name("boston"))
        self.assertFalse(s.is_name("rio"))
        self.assertEqual(s.uses("boston"), 0)
        self.assertEqual(s.uses("rio"), 30)
        self.assertEqual(s.names(), {"boston"})

    def test_a_german_noun_is_told_from_a_name_by_the_articles_before_it(self):
        lines = [f"Ich sehe den Hund {i}" for i in range(30)] + [f"Ich sehe Tom {i}" for i in range(30)]
        s = self.scan("de", lines)
        self.assertEqual(s.names(), {"tom"})
        self.assertEqual(s.written_lowercase("hund"), 30)  # a noun counts in any case
        self.assertEqual(s.written_lowercase("tom"), 0)

    def test_the_sites_own_name_is_never_a_word(self):
        s = self.scan("fr", ["je lis tatoeba"] * 30)
        self.assertEqual(s.uses("tatoeba"), 0)
        self.assertEqual(s.written_lowercase("tatoeba"), 0)

    def test_suffixed_turkish_names_are_not_counted(self):
        s = self.scan("tr", ["Tom'un evi", "tom'un"])
        self.assertEqual(sum(s.low.values()) + sum(s.cap_start.values()), 1)  # only "evi"

    def test_held_out_sentences_are_left_out(self):
        s = self.scan("fr", ["le chat"] * 40, holdout=20)  # ids 20 and 40
        self.assertEqual(s.low["chat"], 38)
        self.assertTrue(corpus.is_held_out("40", 20) and not corpus.is_held_out("41", 20))
        self.assertFalse(corpus.is_held_out("40", 0) or corpus.is_held_out("abc", 20))


class FollowerTest(unittest.TestCase):
    keys = ["tom", "paris", "chat", "i", "i'm", "nasa", "bite"]
    shown = ["Tom", "Paris", "chat", "I", "I'm", "NASA", "bite"]
    off = [False, False, False, False, False, False, True]

    def test_english_keeps_i_and_the_rest_leave_capitalised_words_out(self):
        en = bn.follower_ok_flags(langs.ENGLISH, self.keys, self.shown, self.off)
        self.assertEqual(en, [False, False, True, True, True, False, False])
        fr = bn.follower_ok_flags(langs.get("fr"), self.keys, self.shown, self.off)
        self.assertEqual(fr, [False, False, True, False, False, False, False])

    def test_german_nouns_may_follow_but_names_and_acronyms_may_not(self):
        keys = ["haus", "tom", "nasa", "ich", "x"]
        shown = ["Haus", "Tom", "NASA", "ich", "X"]
        flags = bn.follower_ok_flags(langs.get("de"), keys, shown, [False] * 5, stop={"tom"})
        self.assertEqual(flags, [True, False, False, True, True])

    def test_a_lowercase_word_that_is_also_a_stock_name_is_left_out(self):
        flags = bn.follower_ok_flags(langs.get("cs"), ["tom", "je"], ["tom", "je"], [False, False], stop={"tom"})
        self.assertEqual(flags, [False, True])

    def test_next_word_hits_counts_only_suggestible_followers(self):
        by_prev = {bn.START: (1, 2, bn.NONE), 1: (2, bn.NONE, bn.NONE)}
        follow_ok = [True, True, True, False]
        sentences = [[1, 2], [1, 3], [0, 2], [None, 1]]
        text = bn.next_word_hits(by_prev, sentences, follow_ok)
        # counted: (start,1) (1,2) (start,1) (start,0) (0,2); not: (1,3) may not be suggested, nothing follows an unknown word
        self.assertEqual(text, "5 pairs, context has a row 80.0%, word among the 3 suggested 60.0%")


if __name__ == "__main__":
    unittest.main()
