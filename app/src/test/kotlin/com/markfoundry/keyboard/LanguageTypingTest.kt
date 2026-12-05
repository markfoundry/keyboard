package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.Dictionary
import com.markfoundry.keyboard.engine.Emoji
import com.markfoundry.keyboard.engine.EmojiIndex
import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.LanguageSpec
import com.markfoundry.keyboard.engine.Languages
import com.markfoundry.keyboard.engine.Quotes
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWordStore
import com.markfoundry.keyboard.engine.UserWords
import com.markfoundry.keyboard.ime.FieldConfig
import com.markfoundry.keyboard.ime.InputController
import com.markfoundry.keyboard.ime.SmartPunctuation
import com.markfoundry.keyboard.ime.TextReplacements
import com.markfoundry.keyboard.ui.Shift
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Typing in languages other than English: accents, elision, quotes, capitals, and where learned words go. */
class LanguageTypingTest {
    private val french = Fixtures.wordList(
        "le" to 230, "la" to 228, "de" to 232, "je" to 220, "est" to 225, "homme" to 180, "ai" to 200, "école" to 170, "été" to 175,
        "café" to 172, "aujourd'hui" to 185, "eau" to 160, "ami" to 170, "il" to 215, "Italie" to 150, "un" to 226, "très" to 190,
        "élève" to 150, "où" to 180, "ou" to 200, "côte" to 120, "côté" to 150,
    )
    private val italian = Fixtures.wordList("i" to 220, "anno" to 190, "amico" to 180, "di" to 230, "che" to 228, "non" to 225, "perché" to 200, "città" to 180)
    private val spanish = Fixtures.wordList("niño" to 190, "año" to 200, "cómo" to 195, "como" to 205, "estás" to 180, "qué" to 210, "que" to 230, "mañana" to 185, "hola" to 190)
    private val german = Fixtures.wordList("für" to 210, "über" to 200, "schön" to 190, "schon" to 195, "straße" to 170, "ich" to 220, "zeit" to 185, "und" to 230, "grüße" to 150)
    private val turkish = Fixtures.wordList("ışık" to 180, "çünkü" to 200, "üçüncü" to 170, "iyi" to 210, "için" to 220, "bir" to 230, "görüşürüz" to 160, "şey" to 205)
    private val czech = Fixtures.wordList("příliš" to 180, "řízení" to 160, "že" to 220, "se" to 230, "být" to 200, "děkuji" to 190)
    private val polish = Fixtures.wordList("i" to 230, "się" to 225, "żółty" to 150, "łódź" to 140, "nie" to 232)

    private fun suggester(id: String, words: Dictionary, user: UserWords = UserWords(null)) =
        Suggester(words, emptyMap(), user, null, Languages.byId(id))

    // ------------------------------------------------------------------ accents in the engine

    @Test fun aWordTypedWithoutItsAccentsGetsThem() {
        assertEquals("niño", suggester("es", spanish).suggest("nino").autocorrect)
        assertEquals("mañana", suggester("es", spanish).suggest("manana").autocorrect)
        assertEquals("für", suggester("de", german).suggest("fur").autocorrect)
        assertEquals("über", suggester("de", german).suggest("uber").autocorrect)
        assertEquals("perché", suggester("it", italian).suggest("perche").autocorrect)
        assertEquals("école", suggester("fr", french).suggest("ecole").autocorrect)
    }

    /** The fix is cased like the typed word, and only Turkish lowercasing finds "Işık" or "İyi" in the list again. */
    @Test fun aCapitalisedTurkishSlipIsFixedAtASentenceStart() {
        val tr = suggester("tr", turkish)
        assertEquals("İyi", tr.suggest("İiy", null, true).autocorrect)
        assertEquals("Işık", tr.suggest("Işkı", null, true).autocorrect)
        assertEquals("ışık", tr.suggest("ışkı").autocorrect)
        val shipped = Dictionary.load(File("src/main/assets/dict/tr.bin").inputStream())
        assertEquals("İstanbul", suggester("tr", shipped).suggest("İstabnul", null, true).autocorrect)
        assertEquals("Zeit", suggester("de", german).suggest("Zeti", null, true).autocorrect)
        assertEquals("The", Suggester(Assets.dict, Assets.whitelist, UserWords(null), Assets.next).suggest("Hte", null, true).autocorrect)
    }

    @Test fun moreAccentsThanAShortWordAllowsEditsAreStillPutBack() {
        val tr = suggester("tr", turkish)
        assertEquals("ışık", tr.suggest("isik").autocorrect)
        assertEquals("çünkü", tr.suggest("cunku").autocorrect)
        assertEquals("üçüncü", tr.suggest("ucuncu").autocorrect)
        assertEquals("görüşürüz", tr.suggest("gorusuruz").autocorrect)
        val cs = suggester("cs", czech)
        assertEquals("příliš", cs.suggest("prilis").autocorrect)
        assertEquals("řízení", cs.suggest("rizeni").autocorrect)
        assertEquals("żółty", suggester("pl", polish).suggest("zolty").autocorrect)
        assertEquals("the capital the word was typed with is kept", "Çünkü", tr.suggest("Cunku").autocorrect)
    }

    @Test fun aWordThatIsRightWithoutAccentsIsLeftAlone() {
        val es = suggester("es", spanish)
        for (w in listOf("como", "que", "cómo", "qué")) {
            val r = es.suggest(w)
            assertTrue(w, r.typedValid)
            assertNull(w, r.autocorrect)
        }
        assertNull("schon and schön are both words", suggester("de", german).suggest("schon").autocorrect)
    }

    @Test fun twoWordsThatDifferOnlyByAccentAreOfferedNotForced() {
        val r = suggester("fr", french).suggest("cote")
        assertFalse(r.typedValid)
        assertTrue("côte" in r.items && "côté" in r.items)
    }

    @Test fun englishIsNotGivenAccentSearches() {
        // English has no accents of its own, so the search never runs; the benchmark numbers prove nothing moved.
        assertTrue(Languages.ENGLISH.accents.isEmpty() && Languages.HINGLISH.accents.isEmpty())
    }

    @Test fun turkishWordsAreLookedUpWithTurkishCapitals() {
        val tr = suggester("tr", turkish)
        for (w in listOf("İyi", "IŞIK", "Işık", "İÇİN")) assertTrue(w, tr.suggest(w).typedValid)
        assertEquals("the suggestion keeps the capital, with its dot", "İyi", tr.suggest("İyi").items.first())
        assertEquals("IŞIK", tr.suggest("IŞIK").items.first())
    }

    @Test fun twoWordsRunTogetherAreSplitWhenTheyHaveAccentsToo() {
        val words = Fixtures.wordList("está" to 220, "aquí" to 210, "muy" to 215, "bien" to 220)
        assertEquals("está" to "aquí", Suggester(words, emptyMap(), UserWords(null), null, Languages.byId("es")).suggest("estáaquí").split)
    }

    // ------------------------------------------------------------------ elision

    @Test fun whatFollowsAnElisionIsLookedUpOnItsOwn() {
        val fr = suggester("fr", french)
        val ok = fr.suggest("l'homme")
        assertTrue(ok.typedValid)
        assertNull(ok.autocorrect)
        val typo = fr.suggest("l'hmme")
        assertFalse(typo.typedValid)
        assertEquals("l'homme", typo.autocorrect)
        assertTrue(typo.items.all { it.startsWith("l'") })
        assertEquals("L'homme", fr.suggest("L'hmme").autocorrect)
        assertEquals("j'ai", fr.suggest("j'ai").items.first())
        assertNull(fr.suggest("j'ai").autocorrect)
        assertEquals("the accent is put back after an elision too", "l'école", fr.suggest("l'ecole").autocorrect)
        assertEquals("a name after an elision is offered with its capital", "d'Italie", fr.suggest("d'italie").items.first())
    }

    @Test fun anElidedWordIsNeverCorrectedAsOneWord() {
        val fr = suggester("fr", french)
        // Without the rule "c'est" is one unknown word, one edit from "est".
        for (w in listOf("c'est", "l'eau", "l'ami", "qu'il", "d'un", "jusqu'où")) {
            val r = fr.suggest(w)
            assertTrue("$w is flagged", r.typedValid)
            assertNull("$w became ${r.autocorrect}", r.autocorrect)
        }
        val it = suggester("it", italian)
        assertTrue(it.suggest("l'anno").typedValid)
        assertEquals("dell'anno", it.suggest("dell'ano").autocorrect)
        assertEquals("un'amico", it.suggest("un'amcio").autocorrect)
    }

    @Test fun aWordListedWholeWithItsApostropheWins() {
        val fr = suggester("fr", french)
        assertTrue(fr.suggest("aujourd'hui").typedValid)
        assertEquals("aujourd'hui", fr.suggest("aujourd'hiu").autocorrect)
        assertTrue("the bare elided word is fine while it is being typed", fr.suggest("l'").typedValid)
    }

    @Test fun englishContractionsAreNotTreatedAsElisions() {
        val s = Suggester(Assets.dict, Assets.whitelist, UserWords(null), Assets.next)
        assertTrue(s.suggest("don't").typedValid)
        assertEquals("don't", s.suggest("dont").autocorrect)
        assertEquals("I'm", s.suggest("im").autocorrect)
        // "l'homme" means nothing to English: it is one unknown word there, as it always was.
        assertFalse(s.suggest("l'hmme").typedValid)
        assertTrue(s.suggest("l'hmme").items.none { it.startsWith("l'h") && it != "l'hmme" })
    }

    // ------------------------------------------------------------------ the controller, typing

    private var now = 1_000L
    private val editor = FakeEditor()
    private val ui = FakeUi()
    private val plain = FieldConfig(suggest = true, learn = true, autoCap = false, autocorrect = true, doubleSpace = true, action = 0)
    private val smart = plain.copy(smartPunct = true)
    private val caps = FieldConfig(suggest = true, learn = true, autoCap = true, autocorrect = true, doubleSpace = true, action = 0)
    private var lang: LanguageSpec = Languages.ENGLISH
    private var user = UserWords(null)
    private var engine: Suggester? = null
    private var emoji: EmojiIndex? = null
    private val controller = InputController(
        editor, ui, { engine }, { null as GlideMatcher? }, { emoji }, { user }, SyncScheduler(), { now }, TextReplacements(null), { lang },
    )

    private fun open(id: String, words: Dictionary, config: FieldConfig = plain) {
        lang = Languages.byId(id)
        engine = Suggester(words, if (lang.english) Assets.whitelist else emptyMap(), user, null, lang)
        editor.text.setLength(0); editor.cursor = 0
        controller.startInput(config, 0, 0)
    }

    private fun type(s: String) {
        for (ch in s) {
            now += 120
            if (ch == ' ') controller.onSpace() else controller.onText(ch.toString())
            controller.onUpdateSelection(editor.cursor, editor.cursor)
        }
    }

    private fun text() = editor.text.toString()

    @Test fun accentedLettersArePartOfTheWord() {
        open("fr", french)
        type("café ")
        assertEquals("café ", text())
        type("ecole ")
        assertEquals("the whole word was replaced, accents and all", "café école ", text())
        type("tres")
        assertEquals("très", ui.bar[1])
        assertTrue(ui.boldCenter)
    }

    @Test fun aWordStartingWithAnAccentIsOneWord() {
        open("fr", french)
        type("été ")
        assertEquals("été ", text())
        type("élève")
        assertEquals("élève", ui.bar[1])
    }

    @Test fun elisionIsTypedAndCorrectedAsOneToken() {
        open("fr", french)
        type("l'hmme ")
        assertEquals("l'homme ", text())
        type("c'est ")
        assertEquals("l'homme c'est ", text())
        type("j'ai ")
        assertEquals("l'homme c'est j'ai ", text())
    }

    @Test fun takingBackACorrectionAfterAnElisionRestoresWhatWasTyped() {
        open("fr", french)
        type("l'hmme ")
        now += 120
        controller.onDelete(false)
        assertEquals("l'hmme", text())
    }

    @Test fun italianKeepsItsLowercaseI() {
        open("it", italian)
        type("i ")
        assertEquals("i ", text())
        open("pl", polish)
        type("i ")
        assertEquals("i ", text())
    }

    @Test fun englishStillCapitalisesI() {
        open("en_US", Assets.dict)
        type("i ")
        assertEquals("I ", text())
        open("hi_Latn", Assets.dict)
        type("i ")
        assertEquals("Hinglish is typed with English mixed in", "I ", text())
    }

    @Test fun autoCapitalisationWorksOnAccentedLetters() {
        open("fr", french, caps)
        assertEquals(Shift.ONCE, ui.current)
        type("été")
        assertEquals("Été", text())
        assertEquals(Shift.OFF, ui.current)
        type(". ")
        assertEquals(Shift.ONCE, ui.current)
        type("école ")
        assertEquals("Été. École ", text())
    }

    @Test fun doubleSpaceAfterAnAccentedLetterMakesAFullStop() {
        open("fr", french, caps)
        type("café")
        now += 120; controller.onSpace()
        now += 120; controller.onSpace()
        assertEquals("Café. ", text())
        assertEquals(Shift.ONCE, ui.current)
    }

    @Test fun aSentenceThatOpensWithAnInvertedMarkStartsWithACapital() {
        // The fake field, like many apps, has no opinion once a character is in: the keyboard's own rule decides.
        open("es", spanish, caps)
        type("¿")
        assertEquals(Shift.ONCE, ui.current)
        type("como estás? ¡")
        assertEquals(Shift.ONCE, ui.current)
        type("hola")
        assertEquals("¿Como estás? ¡Hola", text())
        type(", ¿")
        assertEquals("no capital in the middle of a sentence", Shift.OFF, ui.current)
    }

    @Test fun turkishShiftTypesTheDottedCapital() {
        open("tr", turkish, caps)
        type("iyi ")
        assertEquals("İyi ", text())
        controller.onShift()
        type("ı")
        assertEquals("İyi I", text())
    }

    @Test fun aTurkishWordWithoutAccentsIsCorrectedWhileTyping() {
        open("tr", turkish)
        type("cunku ")
        assertEquals("çünkü ", text())
    }

    @Test fun emojiAreOnlySuggestedWhileTypingEnglish() {
        emoji = EmojiIndex(listOf(listOf(Emoji("\uD83C\uDF55", "pizza", "food", emptyList()))))
        val words = Fixtures.wordList("pizza" to 200, "und" to 220)
        val on = plain.copy(emojiSuggest = true)
        open("de", words, on)
        type("pizza")
        assertTrue("German got an emoji: ${ui.bar.toList()}", ui.bar.none { it == "🍕" })
        open("en_US", words, on)
        type("pizza")
        assertEquals("🍕", ui.bar[2])
    }

    @Test fun wordsAreLearnedInTheLanguageBeingTyped() {
        val store = UserWordStore(null)
        user = store.of("de")
        open("de", german)
        type("grüezi ")
        type("grüezi ")
        assertTrue(store.of("de").isKnown("grüezi"))
        assertFalse("English learned nothing", store.of("en_US").isKnown("grüezi"))
        user = store.of("en_US")
        open("en_US", Assets.dict)
        type("grüezi")
        assertTrue("unknown in English, so shown as typed, in quotes: ${ui.bar.toList()}", ui.bar.any { it == "“grüezi”" })
    }

    @Test fun noLearningFieldsLearnNothingInAnyLanguage() {
        open("de", german, plain.copy(learn = false))
        type("grüezi grüezi grüezi ")
        assertEquals(0, user.count("grüezi"))
    }

    // ------------------------------------------------------------------ quotes

    @Test fun germanQuotesOpenLowAndCloseHigh() {
        open("de", german, smart)
        type("\"zeit\" ")
        assertEquals("„zeit“ ", text())
        type("ich hab's")
        assertEquals("„zeit“ ich hab’s", text())
    }

    @Test fun frenchQuotesAreGuillemetsAndTheApostropheIsCurly() {
        open("fr", french, smart)
        type("\"café\" ")
        assertEquals("«café» ", text())
        type("l'hmme ")
        assertEquals("the word is still found and fixed behind its curly apostrophe", "«café» l’homme ", text())
    }

    @Test fun otherLanguagesKeepStraightQuotes() {
        for ((id, words) in listOf("es" to spanish, "it" to italian, "tr" to turkish, "pl" to polish, "cs" to czech)) {
            open(id, words, smart)
            type("\"que\" l'anno")
            assertEquals(id, "\"que\" l'anno", text())
        }
    }

    @Test fun dashesAndEllipsesAreTheSameInEveryLanguage() {
        open("es", spanish, smart)
        type("hola--que...")
        assertEquals("hola—que…", text())
    }

    @Test fun englishQuotesAreUnchanged() {
        open("en_US", Assets.dict, smart)
        type("\"hello\" it's 'so' ")
        assertEquals("“hello” it’s ‘so’ ", text())
    }

    @Test fun theQuoteRulesByLanguage() {
        fun q(typed: String, before: String, quotes: Quotes) = SmartPunctuation.convert(typed, before, quotes)?.text
        assertEquals("“", q("\"", "", Quotes.CURLY)); assertEquals("”", q("\"", "a", Quotes.CURLY))
        assertEquals("„", q("\"", " ", Quotes.GERMAN)); assertEquals("“", q("\"", "a", Quotes.GERMAN))
        assertEquals("«", q("\"", "(", Quotes.FRENCH)); assertEquals("»", q("\"", "a", Quotes.FRENCH))
        assertNull(q("\"", "", Quotes.STRAIGHT)); assertNull(q("'", "a", Quotes.STRAIGHT))
        // An apostrophe after a letter is curly wherever quotes are; a single quote that opens is only guessed in English.
        for (style in listOf(Quotes.CURLY, Quotes.GERMAN, Quotes.FRENCH)) assertEquals("’", q("'", "l", style))
        assertEquals("‘", q("'", " ", Quotes.CURLY))
        assertNull(q("'", " ", Quotes.GERMAN)); assertNull(q("'", " ", Quotes.FRENCH))
        for (style in Quotes.entries) { assertEquals("—", q("-", "a-", style)); assertEquals("…", q(".", "..", style)) }
        assertEquals("l’homme", SmartPunctuation.curl("l'homme", Quotes.FRENCH))
        assertEquals("l'anno", SmartPunctuation.curl("l'anno", Quotes.STRAIGHT))
        assertEquals("„so“", SmartPunctuation.quote("so", Quotes.GERMAN))
        assertEquals("«so»", SmartPunctuation.quote("so", Quotes.FRENCH))
        assertEquals("\"so\"", SmartPunctuation.quote("so", Quotes.STRAIGHT))
        assertEquals("a quote after a German opening quote opens too", "„", q("\"", "„", Quotes.GERMAN))
    }

    @Test fun anUnknownWordIsShownInTheLanguagesOwnQuotes() {
        open("de", german, smart)
        type("zzqx")
        assertTrue(ui.bar.toList().toString(), ui.bar.any { it == "„zzqx“" })
        open("es", spanish, smart)
        type("zzqx")
        assertTrue(ui.bar.any { it == "\"zzqx\"" })
    }
}
