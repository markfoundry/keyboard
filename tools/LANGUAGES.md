# Languages beyond English

Word lists (`<id>.bin`, KBD1) and next-word tables (`<id>.next.bin`, KBN2, stamped with the CRC32 of the `.bin`) for fourteen
Latin-script languages, next to the English and Hinglish ones in `app/src/main/assets/dict/`. The app finds a language by
that file name; nothing here registers one. Sources and licences are in `NOTICE` (entries 7 and 8): AOSP LatinIME word
lists (Apache-2.0) and Tatoeba sentences (CC BY 2.0 FR).

Rebuild one language (downloads its two source files into `tmp/` on first use):

```
python3 -I -B tools/build_dict.py --lang fr     # tmp/fr_wordlist.combined.gz + tmp/fra_sentences.tsv.bz2 -> fr.bin
python3 -I -B tools/build_next.py --lang fr     # -> fr.next.bin, prints the held-out measurements and spot-checks
python3 -I -B tools/build_dict.py --lang fr --sweep 70,75,80,85   # words and size per cut-off, writes nothing
LANGUAGE_BENCH=1 ./gradlew testDebugUnitTest --tests '*LanguageBenchmark*'   # typo benchmark -> tmp/language-bench.txt
python3 -I -B tools/language_report.py --write  # refreshes the tables below
```

Per-language settings (alphabet, apostrophes, cut-off, table thresholds, spot-check words) are in `tools/langs.py`. The English
files are still built exactly as before: `sha256` of `en_US.bin`, `en_US.whitelist.tsv` and `en_US.next.bin` is unchanged.

## Measurements

<!-- tables:start -->

| Language | Words | From sentences | .bin KB | .next.bin KB | Known tokens | AOSP list alone | Next word in top 3 | Typo top-1 | Typo top-3 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| es | 42,425 | 7,118 | 654 | 202 | 95.0% (96.8%) | 93.1% | 24.4% | 88.5% | 97.8% |
| fr | 47,840 | 9,265 | 765 | 188 | 97.7% (98.0%) | 94.4% | 27.2% | 86.3% | 97.0% |
| de | 48,698 | 13,769 | 1,009 | 185 | 96.7% (96.9%) | 91.3% | 22.2% | 86.2% | 96.8% |
| pt_BR | 43,027 | 5,634 | 673 | 205 | 97.9% (98.0%) | 93.1% | 25.6% | 87.3% | 97.7% |
| it | 52,491 | 8,667 | 836 | 156 | 98.3% (98.5%) | 94.1% | 28.5% | 87.2% | 97.1% |
| nl | 38,612 | 1,787 | 635 | 112 | 97.6% (97.7%) | 96.0% | 26.3% | 87.9% | 97.2% |
| tr | 70,184 | 10,874 | 1,171 | 186 | 86.6% (90.1%) | 81.0% | 23.8% | 84.7% | 94.9% |
| pl | 70,542 | 2,105 | 1,161 | 117 | 92.2% (92.1%) | 86.9% | 21.6% | 89.1% | 97.5% |
| sv | 48,139 | 371 | 796 | 57 | 96.5% (96.5%) | 95.6% | 27.6% | 87.4% | 97.1% |
| ro | 55,241 | 1,061 | 859 | 63 | 94.0% (94.4%) | 89.5% | 25.1% | 87.3% | 96.5% |
| cs | 56,796 | 1,336 | 903 | 81 | 91.6% (92.7%) | 88.3% | 22.0% | 85.8% | 95.7% |
| da | 43,877 | 659 | 722 | 77 | 95.9% (95.9%) | 94.1% | 28.4% | 85.2% | 96.5% |
| nb | 40,600 | 102 | 658 | 32 | 96.5% (96.4%) | 95.9% | 25.6% | 86.1% | 96.8% |
| fi | 64,948 | 3,164 | 1,128 | 128 | 84.6% (87.4%) | 80.4% | 23.2% | 87.8% | 96.9% |
| **total** | | | 11,971 | 1,790 | | | | | |

Added in total: 14.09 MB (13.44 MiB).

Known tokens: share of the words of held-out Tatoeba sentences that the dictionary has; in brackets the same with the stock names (Tom, Mary, Boston...) left out. AOSP list alone: the same (names left out) for the AOSP list cut at the same frequency, without the words the sentences add. Next word: of the words that follow a known word in those sentences (and may be suggested), how often the real one is among the table's three. The words the sentences add come from
the same corpus (the held-out 5% is never read for that), so "AOSP list alone" is the conservative figure.

Spot-checks of the next-word tables (the three words offered after each word; `(start)` is a sentence start):

| Language | After | Offered |
|---|---|---|
| es | gracias | por, a, de |
|  | buenos | días, amigos, aires |
|  | por | qué, favor, la |
|  | no | es, me, se |
|  | me | gusta, gustaría, ha |
|  | (start) | no, el, la |
| fr | merci | de, pour, beaucoup |
|  | je | ne, suis, me |
|  | c'est | un, une, la |
|  | bonne | idée, santé, nuit |
|  | s'il | vous, te, y |
|  | (start) | je, il, elle |
| de | danke | für, dass, ich |
|  | ich | habe, bin, kann |
|  | guten | Tag, morgen, abend |
|  | wie | ein, viele, lange |
|  | bitte | nicht, die, das |
|  | (start) | ich, sie, er |
| pt_BR | obrigado | por, a, pela |
|  | eu | não, tenho, acho |
|  | bom | dia, em, para |
|  | você | não, está, é |
|  | muito | bem, tempo, de |
|  | (start) | eu, o, você |
| it | grazie | per, a, di |
|  | buon | lavoro, mercato, sapore |
|  | io | non, sono, ho |
|  | non | è, sono, ho |
|  | come | si, un, una |
|  | (start) | non, io, la |
| nl | dank | u, je, voor |
|  | ik | heb, ben, wil |
|  | goede | vrienden, dag, gezondheid |
|  | hoe | laat, je, ik |
|  | wat | is, ik, je |
|  | (start) | ik, hij, de |
| tr | teşekkür | ederim, etmek, etti |
|  | ben | bir, de, sadece |
|  | çok | iyi, fazla, daha |
|  | bu | kadar, gece, bir |
|  | nasıl | yapacağını, yapacağımı, bir |
|  | (start) | o, bu, ben |
| pl | dziękuję | za, że, ci |
|  | ja | też, nie, jestem |
|  | dzień | w, na, dobry |
|  | jak | to, się, długo |
|  | nie | jest, ma, mogę |
|  | (start) | nie, to, czy |
| sv | tack | för, så, det |
|  | jag | har, är, vill |
|  | god | jul, morgon, och |
|  | hur | många, mycket, länge |
|  | vad | är, jag, som |
|  | (start) | jag, det, han |
| ro | mulțumesc | pentru, că, foarte |
|  | eu | sunt, nu, am |
|  | bună | ziua, dimineața, metodă |
|  | cum | să, se, a |
|  | nu | este, i, am |
|  | (start) | nu, am, el |
| cs | děkuji | za, ti, vám |
|  | já | jsem, se, to |
|  | dobrý | nápad, den, v |
|  | jak | se, to, dlouho |
|  | to | je, co, tom |
|  | (start) | tom, je, to |
| da | tak | for, fordi, jeg |
|  | jeg | har, er, kan |
|  | god | til, tid, ide |
|  | hvad | er, der, jeg |
|  | hvordan | kan, man, har |
|  | (start) | jeg, han, det |
| nb | takk | for, skal |
|  | jeg | er, har, vil |
|  | god | natt, idé, til |
|  | hva | er, som, jeg |
|  | hvordan | man, kan, jeg |
|  | (start) | jeg, det, han |
| fi | kiitos | kun, että, paljon |
|  | minä | en, olen, haluan |
|  | hyvää | huomenta, yötä, päivää |
|  | mitä | sinä, hän, tapahtui |
|  | miten | sinä, se, olisi |
|  | (start) | hän, en, minä |

<!-- tables:end -->

Typo benchmark (`LanguageBenchmark.kt`, opt-in): for the 1,500 most frequent words of 4 to 12 letters of each dictionary, a
seeded set of typos (adjacent-key substitution, deletion, insertion of a neighbouring key, swap of two letters, and the
accent-dropped spelling), skipping typos that are themselves words; 5,700 to 6,500 typos per language. English scores 86.6% / 96.9%
on the same test, so the new languages are within a few points of it. Accent-dropped spellings are where they differ (top-1, top-3):
es 97 / 99, fr 97 / 99, nl 100 / 100, but pl 76 / 93, tr 74 / 81, cs 69 / 83, da 71 / 90, nb 74 / 92: the engine only knows that
`é` is close to `e` (see the list below), so `ł`, `ş`, `ø`, `č` and the like cost a full substitution.

The floors in the test (top-1 minus 5 points, top-3 minus 3, of the whole numbers measured) guard the engine and its key handling, not the
data: the targets are the dictionary's own most frequent words, so a damaged dictionary moves the targets instead of failing the test (a
French list with scrambled frequencies still passed). `everyShippedDictionaryLoadsAndItsNextWordTableMatches` runs in the default suite
and checks the files themselves.

## How the lists were chosen

- **Source list.** AOSP `<id>_wordlist.combined.gz`. Keys are lowercase; a word that is normally capitalised keeps a display
  form (all German nouns, names), chosen as `build_dict.py` always did. `possibly_offensive` words are kept and flagged (valid, never
  suggested); `not_a_word` entries are not words. The AOSP list is encyclopedic and rates everyday spoken forms low (French `penses`
  54, Portuguese `é` 30, German `überhaupt` missing), so the Tatoeba sentences are used twice: an AOSP word under the cut-off but
  at least 30 that the sentences use 4 times or more is kept, and a word the list lacks (Italian `uomo` and `vi`, Spanish `dime`) is
  added when the sentences write it in lowercase 20 times or more. Both get a frequency estimated from the count
  (`64 + 23 * log10(uses)`, fitted on the AOSP words of five languages). Between 0% (nb) and 28% (de) of a list comes from this
  (column "From sentences"), and the held-out words it knows rise by 0.5 (nb) to 9 (tr) points over the AOSP list cut at the same
  frequency. Names (written capitalised 9 times in 10) are never taken.
- **Cut-off.** 80 for most; the sweep (`--sweep`) shows known tokens rising slowly past it while the size grows quickly. Romanian
  frequencies come in steps (the next one down from 90 doubles the list). Czech (heavily inflected) and Finnish (agglutinative) have
  many forms per word and get 85. Dutch ends at 38,612 words, just under the 40,000 aimed at: its coverage is already 97.6%.
- **Alphabet.** A word must be made of `a-z` plus that language's own letters and the loan accents it keeps (`é` in German,
  Swedish, Dutch...). Greek, Cyrillic, other accents, digits and symbols are refused. At most 40 bytes per key. Hyphenated words
  (26,000 in the French list) are dropped, because the keyboard's own word rule is letters and apostrophes.
- **Apostrophes.** Kept, as whole words, only where they are spelling: French (`l'eau`, `aujourd'hui`, `qu'il`), Italian
  (`dell'anno`, `c'è`), Dutch (`auto's`, `zo'n`). The lists contain no bare `l'` or `d'`: elided forms exist only fused to the next
  word.
- **Casing.** Python's `lower()` except Turkish (`İ` to `i`, `I` to `ı`). Romanian `ş`/`ţ` (cedilla) are folded into `ș`/`ț`
  (comma below), which the list uses.
- **Next-word tables.** One Tatoeba sentence in 20 (by id) is held out and used only to measure. Stock names (Tom, Mary, Boston and
  other words written capitalised in 9 of 10 uses) and capitalised words are never offered, except in German where every noun is
  capitalised: there a name is a capitalised word that follows an article less than 8 times in 100. German name flags are set for
  nearly every noun, so a lowercase `haus` is capitalised to `Haus`. Table thresholds follow the corpus size
  (`min_prev` 3 for under 100,000 sentences, 12 or 16 above 600,000).

## Size

Tier 1 (es, fr, de, pt_BR, it, nl, tr, pl, sv) and tier 2 (ro, cs, da, nb, fi) are all shipped: 14.09 MB (13.44 MiB) in total, of
which 12.26 MB word lists and 1.83 MB tables; tier 1 alone is 9.33 MB, tier 2 4.76 MB. The suggestion index the app builds in memory grows with the
word count (up to about 230 bytes a word), so 40,000 to 70,000 words per language was the target, not more.

Nothing was held back except the two whitelist files (below). The next-word tables of nb, ro and sv are thin (32, 63 and 57 KB) and
shipped anyway: they cost little and still offer the common pairs.

## Doubts and limits

For the code that loads these:

- **Accent folding.** `TypingCost.base()` knows only `àáâäçèéêëîïñóôöùúûü`. Missing: `í ì ò ý ã õ å ø æ ß ł ą ę ś ź ż ć ń ğ ı ş ș ț ă č ě ř š ž ů ď ť ň`.
  Typing the plain letter for those costs a full substitution, and `ı`/`i` costs the same. Proximity is QWERTY only, so AZERTY
  `a`/`q` and QWERTZ `y`/`z` slips are priced as far keys. I did not add accent-stripped duplicates to the lists to hide this.
- **Turkish capital I.** `Suggester` lowercases with Kotlin's root-locale `lowercase()`: a capital `I` becomes `i`, so `Işık` at a
  sentence start is looked up as `işık`. The dictionary keys follow Turkish rules (`ışık`). A Turkish locale for `lowercase()` fixes it.
- **Turkish apostrophes.** Names take suffixes after an apostrophe (`Tom'un`, `Boston'a`): 5,428 tokens in the held-out sentences,
  3% of their words, 3,256 with a known word after the apostrophe. None can be in a dictionary, so the keyboard sees unknown
  words. Stripping the suffix before the lookup would fix it. Much rarer in `fr` and `it`: elided forms the list lacks
  (`j'étudie`; 886 tokens in French held-out sentences, 471 with a known word after the apostrophe; Italian 269 and 187). Typed
  fused, they are unknown words too.
- **Completions and splits.** `Suggester.completions` charges `EXTRA_CHAR_PENALTY` per UTF-8 byte of the completion, so each accented
  letter counts double against a plain one; `split()` refuses any key outside a-z, so no accented language gets run-on proposals.
- **Hyphens.** `peut-être` is two words for the keyboard and none of the lists has hyphenated words.
- **Offensive flags.** The older AOSP lists (cs, da, nb, fi, ro) carry no `possibly_offensive` marks, so nothing is filtered there,
  and the flag is noisy where it exists (Turkish `açtı`, German `böse`, French `amateurs` are marked). Not worked around.
- **Two-letter entries.** The AOSP lists contain many acronyms and abbreviations (`bd`, `bf`, `bk`...) at ordinary frequencies.
  Left as they are; the engine never autocorrects words under three letters. Romanian is the exception: its list holds most of the
  alphabet as words, so only `a e i o` are kept as one-letter words.
- **Whitelists.** Not shipped: the lists have one typo shortcut each (French `re` -> `le`, Portuguese `atras` -> `atrás`), and the
  first is wrong. `build_dict.py --whitelist` writes them.
- **German compounds.** The list has 205,000 forms, 48,000 are kept; a compound that is not in it is an unknown word. Words over 40
  bytes are dropped and the suggestion index skips words of 32 letters or more. Old spellings in Tatoeba (`daß`, `muß`) are kept out.
  The AOSP German list lacks most words starting with an umlaut (`überhaupt`, `ändern`, `öffnen`); the sentences add about 190 (314 start with one in `de.bin`, 123 in the AOSP list at the same cut-off).

About the data:

- Tatoeba is short, simple, conversational sentences. Its numbers measure everyday vocabulary, not newspaper text, and "Tom" and
  "Mary" are 2 to 5% of its words in every language (counted separately above).
- The tables for the small corpora are thin: Norwegian (18,000 sentences, 1,500 rows), Romanian (40,000), Swedish (54,000),
  Danish (63,000), Czech (86,000), against 400,000 to 950,000 for es, fr, de, it, pt_BR, tr. They cover the common words only.
  Czech offers `tom` at a sentence start: `tom` is a real Czech word ("o tom") and also the name, and can't be told apart.
- Turkish (86.6% of held-out words known, 90.1% without names) and Finnish (84.6%, 87.4%) are the weakest dictionaries:
  agglutination, so many forms are missing even after the sentence-based additions.
