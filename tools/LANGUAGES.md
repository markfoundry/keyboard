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
python3 -I -B -m unittest discover -s tools -p 'test_*.py'   # the tools' tests; -B keeps __pycache__ out of tools/
LANGUAGE_BENCH=1 ./gradlew testDebugUnitTest --tests '*LanguageBenchmark.typoBenchmark' --no-build-cache   # typo benchmark -> tmp/language-bench.txt
python3 -I -B tools/language_report.py --write  # refreshes the tables below (reads tmp/language-bench.txt)
```

The benchmark command needs `--no-build-cache`: `LANGUAGE_BENCH` is not an input of the Gradle test task, so a cached result of an
earlier run is replayed and nothing is measured (the log then says `FROM-CACHE`). If no file changed since the last run, Gradle
also calls the task up to date and skips it; add `--rerun` then. Gradle needs a JDK: set
`JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"` when the shell has none. The report tool does not run
the benchmark, it reads the file it wrote.

Per-language settings (alphabet, apostrophes, cut-off, table thresholds, spot-check words) are in `tools/langs.py`. The English
files are still built exactly as before: `sha256` of `en_US.bin`, `en_US.whitelist.tsv` and `en_US.next.bin` is unchanged.

## Measurements

<!-- tables:start -->

| Language | Words | From sentences | .bin KB | .next.bin KB | Known tokens | AOSP list alone | Next word in top 3 | Typo top-1 | Typo top-3 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| es | 42,420 | 7,113 | 654 | 202 | 95.0% (96.8%) | 93.1% | 24.3% | 89.1% | 97.9% |
| fr | 47,820 | 9,245 | 765 | 188 | 97.7% (98.0%) | 94.4% | 27.2% | 87.6% | 97.2% |
| de | 48,656 | 13,727 | 1,017 | 185 | 96.7% (96.9%) | 91.3% | 22.1% | 87.3% | 96.9% |
| pt_BR | 42,993 | 5,600 | 673 | 205 | 97.9% (98.0%) | 93.1% | 25.6% | 88.9% | 97.5% |
| it | 52,460 | 8,636 | 836 | 156 | 98.3% (98.5%) | 94.1% | 28.5% | 88.5% | 97.5% |
| nl | 38,575 | 1,750 | 635 | 112 | 97.6% (97.7%) | 96.0% | 26.2% | 88.5% | 97.4% |
| tr | 70,170 | 10,860 | 1,171 | 186 | 86.6% (90.1%) | 81.0% | 23.8% | 88.6% | 97.5% |
| pl | 70,505 | 2,068 | 1,161 | 117 | 92.2% (92.1%) | 86.9% | 21.6% | 91.7% | 98.3% |
| sv | 48,102 | 334 | 796 | 57 | 96.5% (96.5%) | 95.6% | 27.5% | 88.7% | 97.4% |
| ro | 55,236 | 1,056 | 859 | 63 | 94.0% (94.4%) | 89.5% | 25.1% | 88.7% | 97.3% |
| cs | 56,777 | 1,317 | 903 | 81 | 91.6% (92.7%) | 88.3% | 22.0% | 89.9% | 97.7% |
| da | 43,844 | 626 | 721 | 77 | 95.9% (95.9%) | 94.1% | 28.4% | 87.4% | 96.7% |
| nb | 40,571 | 73 | 657 | 32 | 96.5% (96.4%) | 95.9% | 25.6% | 86.4% | 96.8% |
| fi | 64,933 | 3,149 | 1,128 | 128 | 84.6% (87.4%) | 80.4% | 23.2% | 90.0% | 97.8% |
| **total** | | | 11,974 | 1,790 | | | | | |

Added in total: 14.09 MB (13.44 MiB).

Known tokens: share of the words of held-out Tatoeba sentences that the dictionary has; in brackets the same with the stock names (Tom, Mary, Boston...) left out. AOSP list alone: the same (names left out) for the AOSP list cut at the same frequency, without the words the sentences add. Next word: of the words that follow a known word in those sentences (and may be suggested), how often the real one is among the table's three.

English words dropped and offensive marks (`build_dict.clear_flags`: cleared on a word at least 100 frequent in the AOSP list, used once in 20,000 sentences or on the language's `harmless` list, unless it is on its `vulgar` list). Left: marks still on the list, with the 15 most frequent and their AOSP frequency.

| Language | English words dropped | Marks cleared | Marks left | 15 most frequent marks left |
|---|---:|---:|---:|---|
| es | 5 | 40 | 95 | trío 117, mierda 114, porno 113, penetración 111, culo 107, puta 106, pene 104, anal 103, pornografía 100, perra 100, erótica 100, erección 100, ano 100, erótico 98, violar 97 |
| fr | 20 | 31 | 115 | merde 119, cul 119, con 116, chatte 114, foutre 111, putain 109, pénétration 108, bordel 106, bite 106, érotique 105, pornographique 105, cons 105, connard 104, hardcore 103, fout 103 |
| de | 42 | 28 | 13 | scheiße 112, dreier 108, vergewaltigt 98, penis 93, homo 91, geil 88, fetisch 86, farbiger 85, erotisch 85, vergewaltigen 84, schwuler 83, bastard 80, pervers 78 |
| pt_BR | 34 | 29 | 53 | penetração 111, pornô 103, anal 103, vagina 101, merda 100, pornografia 99, estupro 98, erótico 98, pica 97, erótica 97, ânus 96, suástica 96, orgasmo 96, pedofilia 95, masturbação 95 |
| it | 31 | 34 | 88 | cazzo 122, merda 116, pene 114, culo 112, penetrazione 111, anale 106, puttana 105, porno 101, marocchino 101, erotico 101, bastardo 100, ritardato 98, pornografia 98, dannazione 98, cazzata 98 |
| nl | 37 | 36 | 13 | bordeel 93, erotisch 91, pornografie 90, swastika 87, porno 84, penetratie 84, tepel 83, reet 82, ontucht 82, sodomie 81, lesbienne 80, godverdomme 80, slipje 78 |
| tr | 14 | 43 | 53 | porno 117, am 117, erotik 109, zenci 108, pornografik 106, anal 105, sperm 101, bok 101, fahişe 100, penis 99, kahretsin 97, vajina 95, striptiz 95, yollu 94, sokma 94 |
| pl | 37 | 24 | 30 | porno 99, erotyczne 95, seksualny 92, gwałt 92, kurwa 90, gówno 90, pedał 88, homo 88, erotyczny 88, zgwałcona 87, gwałty 87, prostytutka 86, spust 85, dojrzała 84, amatorzy 84 |
| sv | 37 | 26 | 42 | samlag 108, säd 104, pornografi 104, hardcore 104, penis 103, pornografisk 102, skit 96, orgasm 96, våldtäkter 94, anus 94, erotisk 93, klitoris 92, incest 92, våldtagen 89, sperma 89 |
| ro | 5 | 0 | 0 | (none: the AOSP list has no marks) |
| cs | 19 | 0 | 0 | (none: the AOSP list has no marks) |
| da | 33 | 0 | 0 | (none: the AOSP list has no marks) |
| nb | 29 | 0 | 0 | (none: the AOSP list has no marks) |
| fi | 15 | 0 | 0 | (none: the AOSP list has no marks) |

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
|  | guten | Tag, morgen, Abend |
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
accent-dropped spelling), skipping typos that are themselves words; 5,700 to 6,500 typos per language. English scores 88.0% / 97.3%
on the same test, so the new languages are within a few points of it. Accent-dropped spellings (top-1, top-3):
es 100 / 100, fr 97 / 100, nl 100 / 100, pl 98 / 100, tr 100 / 100, cs 97 / 100, but da 91 / 95 and nb 93 / 96, the two with the
weakest accent handling.

Until 2026-12-05 evening this test built the Suggester without its language, so it measured QWERTY costs, no accent search and
English lowercasing, not what ships. The columns above now come from the engine as it ships (Suggester given `Languages.byId`): each
language is 0.5 to 4.2 points better than the figures written here before (tr 84.4 / 94.6 then, 88.6 / 97.5 now) and the
accent-dropped spellings are far better (they read pl 76 / 93, tr 75 / 81, cs 69 / 83, da 70 / 90, nb 74 / 92 then). The floors
were recomputed from the new figures by the same rule.

Each word has its own seed. With one seed for the whole run, taking a single word out of a list moved the typos of every word
after it, and scores shifted by up to 0.7 points for no reason (the fix round of 2026-12-05 first read tr top-1 84.7 to 84.0, sv
87.4 to 87.0, it 87.2 to 86.8, pt_BR top-3 97.7 to 97.2). With per-word seeds the lists before and after that round score (measured before the change above) within
0.1 point of each other, top-1 and top-3, in every language (es 88.8 / 97.8 to 88.7 / 97.7, tr 84.5 / 94.7 to 84.4 / 94.6).

The floors in the test (top-1 minus 5 points, top-3 minus 3, of the whole numbers measured) guard the engine and its key handling, not the
data: the targets are the dictionary's own most frequent words, so a damaged dictionary moves the targets instead of failing the test (a
French list with scrambled frequencies still passed). `everyShippedDictionaryLoadsAndItsNextWordTableMatches` runs in the default suite
and checks the files themselves.

## Offensive marks

The AOSP lists mark some words `possibly_offensive`; the keyboard keeps such a word valid but never suggests it and never
corrects to it. Many marks sit on everyday words (German `kommen`, `böse`, French `sein`, `bande`, Spanish `perro`, `serie`,
Swedish `svart`, Turkish `açtı`), so people lost ordinary suggestions. `build_dict.clear_flags` clears a mark on a word that

- is at least 100 frequent in the AOSP list (`Lang.flag_freq`), or
- the sentences use once in 20,000 sentences (8 times at least: 37 times in the 750,000 German sentences), or
- is on the language's `harmless` list in `langs.py`: rare ordinary words no threshold reaches (German `jüdisch`, `bisexuell`,
  `lecken`; Dutch `racistisch`; Polish `kakao`, `dzięcioł`; Swedish `tjur`, `lesbisk`; Turkish `dudak`; 13 or fewer words per language,
  43 in all, picked by reading the marks that were left),

unless the word is on the language's `vulgar` list (the really vulgar words and the slurs, 21 or fewer per language). Both lists
are written from my own knowledge of each language and a test keeps them valid and apart. Cleared: es 40, fr 31, de 28, pt_BR 29, it 34,
nl 36, tr 43, pl 24, sv 26, 291 in all. cs, da, nb, fi and ro have no marks in their lists. The table above gives the 15 most
frequent marks that remain (all of them when there are fewer: de and nl have 13).

What remains, read by me once after the `harmless` lists were added (I know es, fr, de, it and pt_BR better than nl, sv, tr and pl):

- **es, fr, de, it, pt_BR:** vulgar, sexual or a slur, with the ones I am unsure of: es `perra` (a female dog, also the insult), `ano`,
  `violar`; fr `con` (it looks ordinary and is the vulgar "idiot"), `hardcore`, `érotique`; de `penis`, `erotisch`, `vergewaltigen`
  (plain words about sex), `farbiger` (a dated term, offensive today); it `marocchino` (a slur and also a coffee drink), `dannazione`
  (a mild curse); pt_BR `pica`, `suástica` (a symbol).
- **nl, sv, tr, pl:** mostly sexual or vulgar. Probably ordinary and still hidden: nl `slipje` (panties), `lesbienne`; sv `sperma`,
  `våldtagen` (raped: a plain word); tr `sokma` (inserting), `yollu`; pl `spust` (a trigger), `dojrzała` (mature), `amatorzy`
  (amateurs), `prostytutka`. Mild curses: tr `kahretsin`, nl `godverdomme`, it `dannazione`.

Where I am less sure that clearing was right: es `paja`, `polvo`, `corrida`, `maldito`, `idiota`; fr `chienne`, `queue`, `pipe`,
`jouir`; pt_BR `negro` (a plain colour word, but an offence said of a person); tr `arap`, `aptal`, `meme`; nl `verdomme`, `jood`; sv
`helvete`, `suger`. Each has a vulgar sense, but in the sentences the ordinary one is far more frequent. Identity words are treated
alike: `jüdisch`, `jood`, `jude`, `ebreo`, `homosexual`, `lesbisk`, `bisexuell` are cleared; `homo`, `schwuler`, `pedał`, `zenci`
(slurs or near it) stay.

## How the lists were chosen

- **Source list.** AOSP `<id>_wordlist.combined.gz`. Keys are lowercase; a word that is normally capitalised keeps a display
  form (all German nouns, names), chosen as `build_dict.py` always did. `possibly_offensive` words are kept and flagged (valid, never
  suggested); `not_a_word` entries are not words. The AOSP list is encyclopedic and rates everyday spoken forms low (French `penses`
  62, Portuguese `é` 30, German `überhaupt` missing), so the Tatoeba sentences are used twice: an AOSP word under the cut-off but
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
  (26,549 entries in the French list, only 1,238 of them at or above the cut-off) are dropped, because the keyboard's own word rule is letters and apostrophes.
- **Apostrophes.** Kept, as whole words, only where they are spelling: French (`l'eau`, `aujourd'hui`, `qu'il`), Italian
  (`dell'anno`, `c'è`), Dutch (`auto's`, `zo'n`). The lists contain no bare `l'` or `d'`: elided forms exist only fused to the next
  word.
- **Casing.** Python's `lower()` except Turkish (`İ` to `i`, `I` to `ı`). Romanian `ş`/`ţ` (cedilla) are folded into `ș`/`ț`
  (comma below), which the list uses.
- **Capitals.** The AOSP list spells many words one way only: German nouns in lowercase (`auto`, `plan`, `chef`, `taxi`: a
  noun the list stores capitalised keeps its capital, these were stored lowercase), Turkish verbs as at a sentence start
  (`Yoruldum`), a real word in capitals (Spanish `OS` for `os`, Italian `USA` for `usa`), and names in lowercase (Italian `malta`).
  `build_dict.recase` puts them right with the sentences, counting only words inside a sentence. German: a word written
  capitalised more than 4 times as often as lowercase (and at least 5 times) is shown capitalised (`Auto` 3,949 to 0). Other
  languages: a name by the rule above (capitalised 9 times in 10, 20 times at least), so `malta`, `ucraina`, `argentina` become
  `Malta`... In every language: a word written lowercase at least 5 times and 4 times as often as capitalised or in capitals loses
  its capital (`yoruldum`, `düşünürüm`, `ışığı`, `os`, `usa`, `esco`). A capital the sentences do not contradict stays. Turkish capitals
  are dotted and dotless (`İstanbul`, `Işık`). The word list's frequency and mark are never touched by it.
- **Offensive marks.** See the next section. Marks are cleared on everyday words before the casing is decided.
- **English leaks.** The AOSP lists of the other languages contain English words at ordinary frequencies (`and`, `the`, `of`
  at 146 to 155 in de, pl, cs, sv, da, nb, fi), and the rescue of rare words would add `shirt` from "T-shirt". `build_dict.drop_english`
  removes the 100 words of `langs.ENGLISH_WORDS` (function words and a few common nouns; words that are ordinary words in some
  language, like `man`, `will`, `last`, `die`, `was`, are not on it) unless the language's own sentences use the word, on its
  own and not joined by a hyphen, once per 15,000 sentences (at least 15 times, at most 50: 49 for German, 15 for Norwegian; see
  `langs.english_support`), or the word is on the language's `keep_english` list (Turkish `of`, French and Italian `once`). That keeps Polish `one`, Danish `and` (the
  duck), Norwegian `time` (the hour), Spanish `has`, Romanian `are`, Dutch `of` and `been`. Dropped per language: es 5, fr 20, de 42,
  pt_BR 34, it 31, nl 37, tr 14, pl 37, sv 37, ro 5, cs 19, da 33, nb 29, fi 15 (table above).
- **Next-word tables.** One Tatoeba sentence in 20 (by id) is held out and used only to measure. Stock names (Tom, Mary, Boston and
  other words written capitalised in 9 of 10 uses) and capitalised words are never offered, except in German where every noun is
  capitalised: there a name is a capitalised word that follows an article less than 8 times in 100. German name flags are set for
  nearly every noun, so a lowercase `haus` is capitalised to `Haus`. A capital that only the sentences gave a word (German `Auto`,
  Italian `Malta`) sets the flag when the sentences capitalise it nearly always (`Scan.capital_level` 2: in a language with noun capitals 10 times
  as often as lowercase, elsewhere the name rule). Table thresholds follow the corpus size
  (`min_prev` 3 for under 100,000 sentences, 12 or 16 above 600,000).

## Size

Tier 1 (es, fr, de, pt_BR, it, nl, tr, pl, sv) and tier 2 (ro, cs, da, nb, fi) are all shipped: 14.09 MB (13.44 MiB) in total, of
which 12.26 MB word lists and 1.83 MB tables; tier 1 alone is 9.33 MB, tier 2 4.76 MB. The suggestion index the app builds in memory grows with the
word count (up to about 230 bytes a word), so 40,000 to 70,000 words per language was the target, not more.

Nothing was held back except the two whitelist files (below). The next-word tables of nb, ro and sv are thin (32, 63 and 57 KB) and
shipped anyway: they cost little and still offer the common pairs.

## Doubts and limits

Known limits (left as they are):

- **Vulgar words from the sentences.** Only the AOSP list marks words. A vulgar word the sentences add (a corpus-only or rescued
  word) or that the AOSP list does not mark is shown and suggested like any other.
- **Acronym and name clutter.** The lists hold acronyms, abbreviations, names and brands at ordinary frequencies (`dvd`, `bbc`, `nato`,
  `isbn`, `london`, `john`, `album`; some hundreds per language that the sentences never use). The English stoplist removes
  function words and a few common nouns only.
- **Missing words.** Dutch `doei` is not in the AOSP list and the sentences use it 8 times, under the 20 needed to add it; Swedish `hejdå` is
  not in the AOSP list and the sentences write it as two words (`hej då` twice, `hejdå` once).
- **Dutch `'t` and `'s`.** Not in the list: a word may not start with an apostrophe, so `'t` (`'t is`, 64 uses in the sentences) and `'s` (`'s avonds`, 417) are unknown.
- **Romanian `nu` -> `i`.** The next-word table offers `i` after `nu`: it comes from `nu-i` (342 uses in the sentences, against 51
  of `nu i`), which the hyphen splits into two words.

For the code that loads these:

- **Accent folding (fixed by the languages work).** `Letters.fold` maps each accented letter of the shipped alphabets to its plain letter and
  `TypingCost.substitution` prices the plain letter for an accented one as the cheapest slip there is, in every language; the
  Suggester's accent search puts accents back. Proximity follows each language's own layout (`LetterLayout`: AZERTY, QWERTZ, Turkish Q,
  Nordic), so `a`/`q` on AZERTY and `y`/`z` on QWERTZ are neighbours. Dropped accents are still not duplicated into the lists.
- **Turkish capital I (fixed).** The Suggester lowercases with the language's own rules (`lang.lower`) and a correction carries its
  dictionary id, so `Işık` at a sentence start is found as `ışık` and autocorrect applies (`LanguageTypingTest`).
- **Turkish apostrophes.** Names take suffixes after an apostrophe (`Tom'un`, `Boston'a`): 5,428 tokens in the held-out sentences,
  3% of their words, 3,256 with a known word after the apostrophe. None can be in a dictionary, so the keyboard sees unknown
  words. Stripping the suffix before the lookup would fix it. Much rarer in `fr` and `it`: elided forms the list lacks
  (`j'étudie`; 886 tokens in French held-out sentences, 471 with a known word after the apostrophe; Italian 269 and 187). Typed
  fused, they are unknown words too.
- **Completions and splits.** `Suggester.completions` charges `EXTRA_CHAR_PENALTY` per UTF-8 byte of the completion, so each accented
  letter counts double against a plain one; `split()` refuses any key outside a-z, so no accented language gets run-on proposals.
- **Hyphens.** `peut-être` is two words for the keyboard and none of the lists has hyphenated words.
- **Offensive flags.** The older AOSP lists (cs, da, nb, fi, ro) carry no `possibly_offensive` marks, so nothing is filtered there.
  Elsewhere the noise is reduced (section above), not removed: a rare ordinary word keeps its mark.
- **Two-letter entries.** The AOSP lists contain many acronyms and abbreviations (`bd`, `bf`, `bk`...) at ordinary frequencies.
  Left as they are; the engine never autocorrects words under three letters. Romanian is the exception: its list holds most of the
  alphabet as words, so only `a e i o` are kept as one-letter words.
- **Whitelists.** Not shipped: the lists have one typo shortcut each (French `re` -> `le`, Portuguese `atras` -> `atrás`), and the
  first is wrong. `build_dict.py --whitelist` writes them.
- **German compounds.** The list has 205,000 forms, 48,000 are kept; a compound that is not in it is an unknown word. Words over 40
  bytes are dropped and the suggestion index skips words of 32 letters or more. Old spellings in Tatoeba (`daß`, `muß`) are kept out.
  The AOSP German list lacks most words starting with an umlaut (`überhaupt`, `ändern`, `öffnen`); the sentences add about 190 (314 start with one in `de.bin`, 123 in the AOSP list at the same cut-off).

About the data:

- Tatoeba rewrites its per-language exports every week. The files here were built from the exports downloaded on 2026-12-05; a rebuild
  from a later export reads a few more sentences and can move a word or two across a threshold. Rebuilding from the same export is
  deterministic (the 28 files came out byte-identical twice).

- Tatoeba is short, simple, conversational sentences. Its numbers measure everyday vocabulary, not newspaper text, and "Tom" and
  "Mary" are 2 to 5% of its words in every language (counted separately above).
- The tables for the small corpora are thin: Norwegian (18,000 sentences, 1,500 rows), Romanian (40,000), Swedish (54,000),
  Danish (63,000), Czech (86,000), against 400,000 to 950,000 for es, fr, de, it, pt_BR, tr. They cover the common words only.
  Czech offers `tom` at a sentence start: `tom` is a real Czech word ("o tom") and also the name, and can't be told apart.
- Turkish (86.6% of held-out words known, 90.1% without names) and Finnish (84.6%, 87.4%) are the weakest dictionaries:
  agglutination, so many forms are missing even after the sentence-based additions.
