"""Per-language settings shared by build_dict.py and build_next.py: where a language's data comes from, which letters its
words may use, how to lowercase it, and how to split a sentence into words.

English (en_US) is the original, hand-tuned pipeline and keeps its own rules (legacy=True): nothing here may change what
it produces. Every other language goes through the same code with the letters and casing rules below.
"""
import re
import unicodedata
from dataclasses import dataclass
from string import ascii_lowercase

# A word is letters with single apostrophes between them: "l'eau", "dell'anno", "auto's". Hyphens end a word, because
# the keyboard's own word rule (letters and apostrophes) does too: "peut-être" is typed, and looked up, as two words.
_LETTER = r"[^\W\d_]"
TOKEN = re.compile(f"{_LETTER}+(?:'{_LETTER}+)*")
_ENGLISH_TOKEN = re.compile(r"[a-z]+(?:'[a-z]+)?")


@dataclass(frozen=True)
class Lang:
    id: str                  # asset name: dict/<id>.bin, <id>.next.bin
    aosp: str                # AOSP LatinIME dictionaries/<aosp>_wordlist.combined.gz
    iso3: str                # Tatoeba per_language/<iso3>/<iso3>_sentences.tsv.bz2
    min_freq: int            # lowest AOSP frequency (0..255) a word needs to be kept
    letters: str = ""        # lowercase letters beyond a-z that words may use
    apostrophes: bool = False  # word-internal apostrophes are spelling here (l'eau, dell'anno, auto's)
    max_bytes: int = 40      # longest key in UTF-8 bytes
    single_letters: str = None  # if set, the only one-letter words (the Romanian list has most of its alphabet)
    legacy: bool = False     # the English rules, untouched
    turkish: bool = False    # I -> dotless i, dotted capital I -> i
    cedilla_to_comma: bool = False  # Romanian: s/t with cedilla are written s/t with comma below
    capitals: bool = False   # every noun is capitalised (German): capitalised words are not all names
    name_margin: int = 50    # how much more frequent the capitalised form must be to make a word a name
    rescue_floor: int = 30   # an AOSP word below min_freq but at least this frequent is kept when sentences use it ...
    rescue_uses: int = 4     # ... at least this many times (see corpus.Scan.uses)
    corpus_uses: int = 20    # a word missing from the AOSP list is added when sentences use it this many times
    corpus_skip: str = ""    # ... unless it has one of these letters (German: the sentences keep the old "daß", "muß")
    min_prev: int = 4        # next-word table: a word seen fewer times than this has no row
    min_pair: int = 2        # ... and a follower seen fewer times than this is not listed
    probes: tuple = ()       # words whose next-word predictions are printed as a spot-check
    determiners: frozenset = frozenset()  # capitals language: words right before a noun, to tell nouns from names
    flag_freq: int = 100     # an AOSP "possibly offensive" mark is cleared on a word at least this frequent ...
    vulgar: frozenset = frozenset()  # ... or used a lot in sentences (see build_dict.clear_flags), unless it is one of these
    harmless: frozenset = frozenset()  # a mark on one of these is cleared at any frequency: rare ordinary words the thresholds miss
    keep_english: frozenset = frozenset()  # English words (ENGLISH_WORDS) that are also words of this language

    @property
    def alphabet(self) -> frozenset:
        return frozenset(ascii_lowercase + self.letters)

    def normalise(self, text: str) -> str:
        """NFC, typographic apostrophes straightened, Romanian cedillas turned into commas below."""
        if self.legacy:
            return text
        text = unicodedata.normalize("NFC", text).replace("’", "'").replace("ʼ", "'")
        if self.cedilla_to_comma:
            text = text.translate(_CEDILLA)
        return text

    def lower(self, text: str) -> str:
        """Lowercase [text] the way this language does: Python's own rules, except Turkish (İ -> i, I -> ı)."""
        if self.turkish:
            text = text.replace("İ", "i").replace("I", "ı")
        return text.lower()

    def upper_first(self, word: str) -> str:
        """[word] with its first letter capitalised the way this language does (Turkish i -> İ, ı -> I)."""
        if self.turkish and word[:1] in ("i", "ı"):
            return ("İ" if word[0] == "i" else "I") + word[1:]
        return word[:1].upper() + word[1:]

    def key(self, word: str) -> str:
        return self.lower(self.normalise(word))

    def keep(self, word: str) -> bool:
        """Can this AOSP word (already normalised) be typed on this language's keyboard and stored as a key?"""
        if self.legacy:
            letters = word.replace("'", "")
            return bool(letters) and letters.isalpha() and len(word.encode("utf-8")) <= 40
        if len(word.encode("utf-8")) > self.max_bytes:
            return False
        w = self.lower(word)
        if len(w) == 1 and self.single_letters is not None and w not in self.single_letters:
            return False
        if "'" in w:
            if not self.apostrophes or w.startswith("'") or w.endswith("'") or "''" in w or w.count("'") > 2:
                return False
            w = w.replace("'", "")
        return bool(w) and all(c in self.alphabet for c in w)

    def tokens(self, text: str):
        """The lowercase words of a sentence, in order. Words in other scripts stay in the list (the dictionary will not
        know them, which breaks the context there); digits and punctuation end a word."""
        if self.legacy:
            return _ENGLISH_TOKEN.findall(text.lower().replace("’", "'"))
        return TOKEN.findall(self.key(text))

    def cased_tokens(self, text: str):
        """The words of a sentence as written, capitals kept."""
        return TOKEN.findall(self.normalise(text))


_CEDILLA = str.maketrans({"ş": "ș", "ţ": "ț", "Ş": "Ș", "Ţ": "Ț"})

_DE_DETERMINERS = frozenset("""der die das den dem des ein eine einen einem einer eines kein keine keinen keinem keiner mein meine
meinen meinem meiner dein deine deinen deinem deiner sein seine seinen seinem seiner ihr ihre ihren ihrem ihrer unser unsere
unseren unserem euer eure diese dieser dieses diesen diesem jede jeder jedes jeden jedem alle allen viele vielen einige
manche welche welcher welches zwei drei vier fünf zehn""".split())

def _words(text: str) -> frozenset:
    return frozenset(text.split())


# English words the AOSP lists of other languages carry (they were built from text with English in it). build_dict.py drops
# one when the language's own sentences do not use it english_support() times on its own (not as a piece of "T-shirt").
# Words that are also ordinary words elsewhere (man, men, will, her, last, over, even, still, just, most, must, live, show,
# top, one only where common) are left out of the list on purpose.
def english_support(sentences: int) -> int:
    """
    How often a language's sentences must use an English word on its own for the word to stay: 50 in a large corpus, 15 in a
    small one (the 18,000 Norwegian sentences use "time", the hour, 26 times; the 700,000 Turkish ones use "and" 36 times,
    all of it English text).
    """
    return max(15, min(50, sentences // 15_000))


ENGLISH_WORDS = _words("""the and of for with from are were been have has his him its their they them these those which who whom
would could should can may not but than then there what when where this that she you your our also only very much many more some
any each both other such about after into out off down back one time life love city east south home house game games play player
line free day way power high short great old well first new nice sure common family country business group food check shirt
once came made took part""")

ENGLISH = Lang("en_US", "en_US", "eng", 60, apostrophes=True, legacy=True)

LANGS = {l.id: l for l in [
    ENGLISH,
    Lang("es", "es", "spa", 80, "áéíóúüñ", min_prev=8, min_pair=2, vulgar=_words("mierda trío puta perra culo pene anal ano erección erótica porno pornografía penetración joder"), probes=("gracias", "buenos", "por", "no", "me")),
    Lang("fr", "fr", "fra", 80, "àâäçéèêëîïôöùûüÿœæ", apostrophes=True, min_prev=12, min_pair=3, keep_english=_words("once"), vulgar=_words("cul con cons chatte foutre fout putain bite bordel connard connerie pute salope pisse merde pénis pénétration pornographique érotique hardcore tournante"), probes=("merci", "je", "c'est", "bonne", "s'il")),
    Lang("de", "de", "deu", 80, "äöüßé", capitals=True, corpus_skip="ß", name_margin=20, determiners=_DE_DETERMINERS, min_prev=12, min_pair=3, harmless=_words("jüdisch bisexuell sinnlich stöhnen lecken blasen geblasen latte"), vulgar=_words("scheiße dreier"), probes=("danke", "ich", "guten", "wie", "bitte")),
    Lang("pt_BR", "pt_BR", "por", 80, "áàâãçéêíóôõúü", min_prev=8, min_pair=2, harmless=_words("nudez testículos faciais"), vulgar=_words("penetração anal pornô vagina merda cadela"), probes=("obrigado", "eu", "bom", "você", "muito")),
    Lang("it", "it", "ita", 80, "àèéìíòóùú", apostrophes=True, min_prev=16, min_pair=3, keep_english=_words("once"), harmless=_words("impotente mutande facciale"), vulgar=_words("cazzo merda culo puttana pene penetrazione anale erotico porno bastardo marocchino"), probes=("grazie", "buon", "io", "non", "come")),
    Lang("nl", "nl", "nld", 80, "áâäçéèêëíîïóôöúûüñ", apostrophes=True, min_prev=4, min_pair=2, harmless=_words("zuigen spuiten minderjarigen racistisch geschoren achterdeur stout naaktheid handboeien likt likken snee strippen"), probes=("dank", "ik", "goede", "hoe", "wat")),
    Lang("tr", "tr", "tur", 80, "âçğıîöşüû", turkish=True, min_prev=12, min_pair=3, keep_english=_words("of"), harmless=_words("bebekler dudak kalkma heybetli"), vulgar=_words("am porno erotik pornografik anal sperm bok fahişe zenci"), probes=("teşekkür", "ben", "çok", "bu", "nasıl")),
    Lang("pl", "pl", "pol", 80, "ąćęłńóśźż", min_prev=4, min_pair=2, harmless=_words("kakao dzięcioł uczennica laski nago naga laska apartament czarni"), vulgar=_words("gówno kurwa"), probes=("dziękuję", "ja", "dzień", "jak", "nie")),
    Lang("sv", "sv", "swe", 80, "åäöéü", min_prev=3, min_pair=2, harmless=_words("tjur spruta lesbisk"), vulgar=_words("samlag hardcore pornografi pornografisk penis säd skit"), probes=("tack", "jag", "god", "hur", "vad")),
    Lang("ro", "ro", "ron", 90, "ăâîșț", cedilla_to_comma=True, single_letters="aeio", min_prev=3, min_pair=2, probes=("mulțumesc", "eu", "bună", "cum", "nu")),
    Lang("cs", "cs", "ces", 85, "áéěíóúůýčďňřšťž", min_prev=3, min_pair=2, probes=("děkuji", "já", "dobrý", "jak", "to")),
    Lang("da", "da", "dan", 80, "æøåéèöäü", min_prev=3, min_pair=2, probes=("tak", "jeg", "god", "hvad", "hvordan")),
    Lang("nb", "nb", "nob", 80, "æøåéèêôóü", min_prev=3, min_pair=2, probes=("takk", "jeg", "god", "hva", "hvordan")),
    Lang("fi", "fi", "fin", 85, "äöåšž", min_prev=4, min_pair=2, probes=("kiitos", "minä", "hyvää", "mitä", "miten")),
]}


def get(lang_id: str) -> Lang:
    try:
        return LANGS[lang_id]
    except KeyError:
        raise SystemExit(f"unknown language {lang_id!r}; known: {', '.join(LANGS)}")
