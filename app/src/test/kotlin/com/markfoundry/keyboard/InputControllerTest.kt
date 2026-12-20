package com.markfoundry.keyboard

import android.view.inputmethod.EditorInfo
import com.markfoundry.keyboard.engine.Emoji
import com.markfoundry.keyboard.engine.EmojiIndex
import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import com.markfoundry.keyboard.ime.FieldConfig
import com.markfoundry.keyboard.ime.FieldRules
import com.markfoundry.keyboard.ime.InputController
import com.markfoundry.keyboard.ime.TextReplacements
import com.markfoundry.keyboard.ime.TypingPrefs
import com.markfoundry.keyboard.ui.Shift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class InputControllerTest {
    private companion object {
        val dict = Assets.dict
        val emojiIndex = EmojiIndex(listOf(listOf(
            Emoji("😀", "grinning face", "happy|smile|joy", emptyList()),
            Emoji("😂", "face with tears of joy", "laugh|lol", emptyList()),
            Emoji("❤️", "red heart", "love|valentine", emptyList()),
        )))
    }

    private val editor = FakeEditor()
    private val ui = FakeUi()
    private var now = 1_000L
    private val user = UserWords(null)
    private val suggester = Suggester(dict, Assets.whitelist, user, Assets.next)
    private val replacements = TextReplacements(null).apply { add("omw", "On my way!"); add("brb", "be right back") }
    private val sync = SyncScheduler()
    private lateinit var controller: InputController
    private val smart = FieldConfig(suggest = true, learn = true, autoCap = true, autocorrect = true, doubleSpace = true, action = 0)

    @Before fun setUp() {
        controller = InputController(editor, ui, { suggester }, { GlideMatcher(dict, Assets.next) }, { emojiIndex }, user, sync, { now }, replacements)
        open(smart)
    }

    private fun runDelayed() = sync.runDelayed()

    private fun open(config: FieldConfig) {
        editor.text.setLength(0); editor.cursor = 0
        controller.startInput(config, 0, 0)
    }

    /** Types like a person: letters, space, and the app echoing the cursor position after each key. */
    private fun type(s: String) {
        for (ch in s) {
            now += 120
            if (ch == ' ') controller.onSpace() else controller.onText(ch.toString())
            controller.onUpdateSelection(editor.cursor, editor.cursor)
        }
    }

    private fun del() { now += 120; controller.onDelete(false); controller.onUpdateSelection(editor.cursor, editor.cursor) }

    /** Instagram's message box asks for auto-correct and for no suggestions: it is corrected, a revert sticks, nothing is expanded. */
    @Test fun aBoxThatAsksForAutoCorrectOutrightIsCorrectedButNeverExpanded() {
        open(realField(0x2ac001))
        type("so teh omw ")
        assertEquals("So the omw ", editor.text.toString())
        type("teh ")
        del() // takes the correction back
        assertEquals("So the omw teh", editor.text.toString())
        type(" ")
        assertEquals("a reverted correction is not made again", "So the omw teh ", editor.text.toString())
    }

    @Test fun autocorrectsOnSpace() {
        type("teh ")
        assertEquals("The ", editor.text.toString()) // first letter capitalised by auto-capital
    }

    @Test fun autocorrectKeepsLowercaseMidSentence() {
        type("so teh ")
        assertEquals("So the ", editor.text.toString())
    }

    @Test fun leavesRealWordsAlone() {
        type("hello world ")
        assertEquals("Hello world ", editor.text.toString())
    }

    /** Auto-capital looks past quotes and brackets, so a capital there may be its own: "Hte" is still fixed. */
    @Test fun aQuoteOrBracketKeepsTheSentenceStart() {
        type("(Hte ")
        assertEquals("(The ", editor.text.toString())
        open(smart)
        type("Go.\" (")
        now += 1_000; runDelayed() // typing paused: the field is read again
        type("Hte ")
        assertEquals("Go.\" (The ", editor.text.toString())
    }

    /** A field that capitalises every word: those capitals are automatic, so a slip is fixed as at a sentence start. */
    @Test fun anAutomaticCapitalMidFieldIsStillCorrected() {
        editor.capWords = true
        type("go withb hte th")
        now += 1_000; runDelayed() // typing paused: the field is read again, the word being typed is still the same one
        type("gis ")
        assertEquals("Go With The This ", editor.text.toString())
    }

    /** A capital the user asked for mid-sentence says a name was meant: "Sagar" is not "Sugar", "Withb" stays too. */
    @Test fun aCapitalTheUserChoseMidSentenceIsKept() {
        type("so ")
        controller.onShift(); type("sagar ")
        controller.onShiftHold(true); type("w"); controller.onShiftHold(false); type("ithb ")
        assertEquals("So Sagar Withb ", editor.text.toString())
    }

    @Test fun aGermanOrFrenchOpeningQuoteKeepsTheSentenceStart() {
        for (quote in listOf("Go. „", "«\u00A0", "Go. «\u202F")) {
            open(smart)
            type(quote)
            now += 1_000; runDelayed() // typing paused: the field is read again
            type("Hte ")
            assertEquals(quote + "The ", editor.text.toString())
        }
    }

    @Test fun deleteRightAfterACorrectionRestoresTheTypedWord() {
        type("so teh ")
        del()
        assertEquals("So teh", editor.text.toString())
        type(" ")
        assertEquals("So teh ", editor.text.toString()) // not corrected a second time
    }

    @Test fun wordsRunTogetherAreSplitOnSpaceAndDeleteRestoresThem() {
        type("so helloworld ")
        assertEquals("So hello world ", editor.text.toString())
        del()
        assertEquals("So helloworld", editor.text.toString())
    }

    @Test fun contractionsAndStandaloneI() {
        type("so dont ")
        assertEquals("So don't ", editor.text.toString())
        type("i ")
        assertEquals("So don't I ", editor.text.toString())
    }

    @Test fun autoCapitalisesAtStartAndAfterAFullStop() {
        assertEquals(Shift.ONCE, ui.current)
        type("hi")
        assertEquals("Hi", editor.text.toString())
        assertEquals(Shift.OFF, ui.current)
        type(". ")
        assertEquals(Shift.ONCE, ui.current)
    }

    @Test fun doubleSpaceInsertsAFullStop() {
        type("hello")
        type("  ")
        assertEquals("Hello. ", editor.text.toString())
        assertEquals(Shift.ONCE, ui.current)
    }

    @Test fun doubleSpaceNeedsToBeQuick() {
        type("hello ")
        now += 2_000
        controller.onSpace()
        assertEquals("Hello  ", editor.text.toString())
    }

    @Test fun shiftTapsCycleOnceLockOff() {
        open(smart.let { FieldConfig(true, true, autoCap = false, autocorrect = true, doubleSpace = true, action = 0) })
        assertEquals(Shift.OFF, ui.current)
        now += 1_000; controller.onShift(); assertEquals(Shift.ONCE, ui.current)
        now += 100; controller.onShift(); assertEquals(Shift.LOCK, ui.current)
        now += 1_000; controller.onShift(); assertEquals(Shift.OFF, ui.current)
        now += 1_000; controller.onShift(); now += 1_000; controller.onShift(); assertEquals(Shift.OFF, ui.current)
    }

    @Test fun withCapsLockOffADoubleTapJustTurnsShiftOff() {
        open(FieldConfig(true, true, autoCap = false, autocorrect = true, doubleSpace = true, action = 0, capsLock = false))
        now += 1_000; controller.onShift(); assertEquals(Shift.ONCE, ui.current)
        now += 100; controller.onShift(); assertEquals(Shift.OFF, ui.current)
    }

    @Test fun capsLockKeepsTyping() {
        open(FieldConfig(true, true, autoCap = false, autocorrect = false, doubleSpace = false, action = 0))
        now += 1_000; controller.onShift(); now += 100; controller.onShift()
        type("ab")
        assertEquals("AB", editor.text.toString())
        assertEquals(Shift.LOCK, ui.current)
    }

    @Test fun returnPerformsTheFieldAction() {
        open(FieldConfig(true, true, autoCap = true, autocorrect = true, doubleSpace = true, action = 3))
        type("hello")
        controller.onReturn()
        assertEquals(3, editor.lastAction)
        assertEquals("Hello", editor.text.toString())
    }

    @Test fun returnInsertsANewLineWhenThereIsNoAction() {
        type("hello")
        controller.onReturn()
        assertEquals("Hello\n", editor.text.toString())
    }

    @Test fun tappingASuggestionCompletesTheWordWithASpace() {
        type("so hel")
        val shown = ui.bar[1]
        assertNotNull(shown)
        controller.onSuggestion(1)
        assertEquals("So $shown ", editor.text.toString())
        assertTrue(shown!!.lowercase().startsWith("hel"))
    }

    @Test fun suggestionBarShowsQuotedLiteralForUnknownWords() {
        type("so xqzvkw")
        assertEquals("“xqzvkw”", ui.bar[1] ?: ui.bar[0])
    }

    @Test fun passwordLikeFieldsAreLeftExactlyAsTyped() {
        open(FieldConfig.PLAIN)
        type("teh ")
        assertEquals("teh ", editor.text.toString())
    }

    @Test fun dotComIsTypedAsItIsEvenWithShiftOn() {
        open(FieldConfig.PLAIN)
        now += 1_000; controller.onShift()
        controller.onText(".com")
        assertEquals(".com", editor.text.toString())
    }

    @Test fun deleteByWordRemovesTheWholeWord() {
        type("so big world")
        controller.onDelete(true)
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        assertEquals("So big ", editor.text.toString())
    }

    @Test fun movingTheCursorRereadsTheWord() {
        editor.text.append("hel"); editor.cursor = 3
        controller.startInput(smart, 3, 3)
        val shown = ui.bar[1]
        assertNotNull(shown)
        assertTrue(shown!!.lowercase().startsWith("hel"))
    }

    @Test fun learnsAWordTypedTwiceAndStopsCorrectingIt() {
        type("so zorblax ")
        assertEquals("So zorblax ", editor.text.toString()) // nothing close enough to correct to
        type("zorblax ")
        type("zorblax ")
        assertEquals("So zorblax zorblax zorblax ", editor.text.toString())
    }

    // ------------------------------------------------------------------ start-up, smart space, next word

    @Test fun startupRecheckFixesShiftAndWordWhenTheConnectionWasNotReady() {
        editor.text.setLength(0); editor.text.append("hello"); editor.cursor = 5
        editor.ready = false
        controller.startInput(smart, 5, 5)
        assertEquals("nothing could be read yet, and a failed read is not a new sentence", Shift.OFF, ui.current)
        editor.ready = true
        runDelayed()
        assertEquals(Shift.OFF, ui.current)
        assertEquals("hello", ui.bar[1]?.lowercase()) // the word before the cursor is now known
    }

    @Test fun firstSameCursorUpdateAlsoTriggersTheRecheck() {
        editor.text.setLength(0); editor.text.append("hello"); editor.cursor = 5
        editor.ready = false
        controller.startInput(smart, 5, 5)
        editor.ready = true
        controller.onUpdateSelection(5, 5)
        assertEquals(Shift.OFF, ui.current)
    }

    @Test fun smartSpaceDropsTheSpaceAfterAPickedSuggestionBeforePunctuation() {
        type("so hel")
        val shown = ui.bar[1]!!
        controller.onSuggestion(1)
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        type(".")
        assertEquals("So $shown.", editor.text.toString())
    }

    @Test fun smartSpaceIsKeptWhenALetterFollows() {
        type("so hel")
        val shown = ui.bar[1]!!
        controller.onSuggestion(1)
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        type("a")
        assertEquals("So $shown a", editor.text.toString())
    }

    @Test fun emptyFieldOffersSentenceStarters() {
        assertEquals(suggester.predictNext(null, true).map { it.replaceFirstChar { c -> c.uppercaseChar() } }, ui.bar.toList())
    }

    @Test fun afterAWordTheBarOffersWordsThatFollowIt() {
        type("thank ")
        assertEquals(suggester.predictNext("thank", false), ui.bar.toList())
        assertTrue(ui.bar.toString(), ui.bar.contains("you"))
    }

    @Test fun nextWordContextIsReadBackWhenTheCursorLandsAfterAWord() {
        editor.text.setLength(0); editor.text.append("Thank "); editor.cursor = 6
        controller.startInput(smart, 6, 6)
        assertEquals(suggester.predictNext("thank", false), ui.bar.toList())
    }

    @Test fun afterAFullStopTheBarOffersSentenceStartersAgain() {
        type("hello. ")
        assertEquals(suggester.predictNext(null, true).map { it.replaceFirstChar { c -> c.uppercaseChar() } }, ui.bar.toList())
    }

    // ------------------------------------------------------------------ emoji

    @Test fun emojiSearchTypesIntoTheQueryNotTheField() {
        controller.onEmojiSearch(true)
        assertTrue(ui.searching)
        type("smi")
        assertEquals("smi", ui.query)
        assertEquals("", editor.text.toString())
        assertEquals(listOf("😀"), ui.matches)
    }

    @Test fun pickingASearchResultInsertsItAndDeleteEditsTheQuery() {
        controller.onEmojiSearch(true)
        type("lol")
        assertEquals("the pick is reported so it can join the recents", "😂", controller.onEmojiResult(0))
        assertEquals("😂", editor.text.toString())
        assertEquals(null, controller.onEmojiResult(7)) // no such result
        del()
        assertEquals("lo", ui.query)
        assertEquals("😂", editor.text.toString())
    }

    @Test fun deleteOnAnEmptyQueryClosesTheSearch() {
        controller.onEmojiSearch(true)
        del()
        assertFalse(ui.searching)
    }

    @Test fun anOpenSearchSurvivesARestartOfTheSameField() {
        controller.onEmojiSearch(true)
        type("lo")
        controller.startInput(smart, 0, 0, restarting = true)
        type("v")
        assertEquals("lov", ui.query)
        assertEquals("", editor.text.toString())
    }

    @Test fun aNewFieldDropsTheSearchAndTypesNormally() {
        controller.onEmojiSearch(true)
        type("lo")
        open(smart)
        type("a")
        assertEquals("A", editor.text.toString())
    }

    @Test fun anEmojiPickedFromTheGridIsInsertedAfterTheWordBeingTyped() {
        type("so hi")
        controller.onEmoji("😀")
        assertEquals("So hi😀", editor.text.toString())
    }

    // ------------------------------------------------------------------ smart punctuation

    private val curly = FieldConfig(true, true, autoCap = true, autocorrect = true, doubleSpace = true, action = 0, smartPunct = true)
    private val curlyNoCaps = FieldConfig(true, true, autoCap = false, autocorrect = true, doubleSpace = true, action = 0, smartPunct = true)

    @Test fun autocorrectedContractionsGetACurlyApostrophe() {
        open(curly)
        type("so dont ")
        assertEquals("So don’t ", editor.text.toString())
        type("i'm ")
        assertEquals("So don’t I’m ", editor.text.toString())
    }

    @Test fun aCurlyApostropheFromTheAccentStripStaysInTheWord() {
        open(curly)
        type("so i")
        controller.onText("’")
        type("m ")
        assertEquals("So I’m ", editor.text.toString())
    }

    @Test fun deleteAfterACurlyCorrectionRestoresTheTypedWord() {
        open(curly)
        type("so dont ")
        del()
        assertEquals("So dont", editor.text.toString())
        type(" ")
        assertEquals("So dont ", editor.text.toString())
    }

    @Test fun aWordWithACurlyApostropheIsReadBackStraight() {
        open(curly)
        editor.text.append("I don’t"); editor.cursor = 7
        controller.onUpdateSelection(7, 7)
        val shown = ui.bar[1]
        assertNotNull(shown)
        controller.onSuggestion(1)
        assertEquals("I $shown ", editor.text.toString()) // the whole word was replaced, not just the "t" after ’
        // Landing just after the apostrophe reads "don'" as the word being typed, and finishing it keeps it whole.
        editor.text.setLength(0); editor.text.append("so don’"); editor.cursor = 7
        controller.onUpdateSelection(7, 7)
        type("t ")
        assertEquals("so don’t ", editor.text.toString())
    }

    @Test fun quotesCurlOpenAndClosed() {
        open(curlyNoCaps)
        type("\"hi\" 'yo' it's (\"x\")")
        assertEquals("“hi” ‘yo’ it’s (“x”)", editor.text.toString())
    }

    @Test fun aQuotedWordIsStillCorrectedAndKeepsItsClosingQuote() {
        open(curlyNoCaps)
        type("'teh' ")
        assertEquals("‘the’ ", editor.text.toString())
    }

    @Test fun deleteRightAfterACurlyQuoteGivesTheStraightOne() {
        open(curlyNoCaps)
        type("\"")
        del()
        assertEquals("\"", editor.text.toString())
        del()
        assertEquals("", editor.text.toString())
    }

    @Test fun twoHyphensMakeAnEmDashAndDeleteSplitsThemAgain() {
        open(curlyNoCaps)
        type("wait--")
        assertEquals("wait—", editor.text.toString())
        del()
        assertEquals("wait--", editor.text.toString())
        type("x")
        assertEquals("wait--x", editor.text.toString())
    }

    @Test fun threeDotsMakeAnEllipsisAndDeleteBringsThemBack() {
        open(curlyNoCaps)
        type("so...")
        assertEquals("so…", editor.text.toString())
        del()
        assertEquals("so...", editor.text.toString())
    }

    @Test fun doubleSpaceFullStopWorksAfterAClosingQuote() {
        open(curlyNoCaps)
        type("\"hi\"")
        type("  ")
        assertEquals("“hi”. ", editor.text.toString())
    }

    @Test fun smartPunctuationWorksWithoutPredictiveOrAutocorrect() {
        open(FieldConfig(suggest = false, learn = false, autoCap = false, autocorrect = false, doubleSpace = false, action = 0, smartPunct = true))
        type("it's \"x\" a--b")
        assertEquals("it’s “x” a—b", editor.text.toString())
    }

    @Test fun withoutSmartPunctuationCharactersStayStraight() {
        type("so dont \"x\" a--b...")
        assertEquals("So don't \"x\" a--b...", editor.text.toString())
    }

    // ------------------------------------------------------------------ text replacement

    private val replacing = FieldConfig(true, true, autoCap = true, autocorrect = true, doubleSpace = true, action = 0, textReplace = true)

    @Test fun aShortcutIsTypedOutOnSpace() {
        open(replacing)
        type("omw ")
        assertEquals("On my way! ", editor.text.toString())
    }

    @Test fun aLowercasePhraseTakesTheSentenceCapital() {
        open(replacing)
        type("brb ok brb ")
        assertEquals("Be right back ok be right back ", editor.text.toString())
    }

    @Test fun aShortcutIsTypedOutOnPunctuation() {
        open(replacing)
        type("so omw,")
        assertEquals("So On my way!,", editor.text.toString())
    }

    @Test fun deleteRightAfterAReplacementBringsTheShortcutBackWithoutLearningIt() {
        open(replacing)
        type("so omw ")
        del()
        assertEquals("So omw", editor.text.toString())
        type(" ")
        assertEquals("So omw ", editor.text.toString())
        assertFalse(suggester.suggest("omw").typedValid)
    }

    @Test fun replacementWorksWithoutPredictiveOrAutocorrect() {
        open(FieldConfig(suggest = false, learn = false, autoCap = false, autocorrect = false, doubleSpace = false, action = 0, textReplace = true))
        type("omw ")
        assertEquals("On my way! ", editor.text.toString())
    }

    @Test fun noReplacementWhereTheFieldDoesNotAllowIt() {
        open(FieldConfig.PLAIN)
        type("omw ")
        assertEquals("omw ", editor.text.toString())
    }

    // ------------------------------------------------------------------ glide

    private fun glide(word: String) {
        val p = Qwerty.clean(word)
        controller.onGlideEnd(p.xs, p.ys, p.n, Qwerty.geometry)
        controller.onUpdateSelection(editor.cursor, editor.cursor)
    }

    @Test fun glideTypesTheWordWithASpaceAndTheAutoCapital() {
        glide("hello")
        assertEquals("Hello ", editor.text.toString())
        assertEquals(Shift.OFF, ui.current)
    }

    /** Chrome's address bar drops the trailing space of a single "word "; as its own commit the space stays. */
    @Test fun aGlidedWordAndItsSpaceAreSeparateCommits() {
        glide("hello")
        assertEquals(listOf("Hello", " "), editor.commits)
    }

    @Test fun aPickedGuessAndItsSpaceAreSeparateCommits() {
        type("so teh")
        editor.commits.clear()
        controller.onSuggestion(1)
        assertEquals(listOf("the", " "), editor.commits)
    }

    @Test fun deleteAfterAGlideRemovesTheWholeWord() {
        type("so ")
        glide("world")
        assertEquals("So world ", editor.text.toString())
        del()
        assertEquals("So ", editor.text.toString())
    }

    @Test fun deleteAfterAGlideRemovesOneCharacterWhenDeleteByWordIsOff() {
        open(FieldConfig(true, true, autoCap = true, autocorrect = true, doubleSpace = true, action = 0, glideDeleteByWord = false))
        type("so ")
        glide("world")
        del()
        assertEquals("So world", editor.text.toString())
    }

    @Test fun punctuationAfterAGlideTakesTheSpaceBack() {
        type("so ")
        glide("world")
        type(".")
        assertEquals("So world.", editor.text.toString())
    }

    @Test fun glideFinishesTheWordTypedBeforeIt() {
        type("so teh")
        glide("world")
        assertEquals("So the world ", editor.text.toString())
    }

    @Test fun aGlideAfterACommaGetsItsOwnSpace() {
        type("so,")
        glide("world")
        assertEquals("So, world ", editor.text.toString())
    }

    @Test fun aGlideAfterAnEmojiGetsItsOwnSpaceAndDeleteTakesBothBack() {
        type("so ")
        controller.onEmoji("😀")
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        glide("world")
        assertEquals("So 😀 world ", editor.text.toString())
        del()
        assertEquals("So 😀", editor.text.toString())
    }

    @Test fun aGlideAfterAnOpeningBracketStaysAttached() {
        type("so (")
        glide("world")
        assertEquals("So (world ", editor.text.toString())
    }

    @Test fun aCancelledGlideTypesNothing() {
        val p = Qwerty.clean("hello")
        controller.onGlideProgress(p.xs, p.ys, p.n, Qwerty.geometry)
        assertEquals("hello", ui.bar[1]?.lowercase())
        controller.onGlideCancel()
        assertEquals("", editor.text.toString())
    }

    @Test fun noGlideWhereTheFieldIsPrivate() {
        open(FieldConfig.PLAIN)
        val p = Qwerty.clean("hello")
        controller.onGlideProgress(p.xs, p.ys, p.n, Qwerty.geometry)
        assertEquals(null, ui.bar[1])
        glide("hello")
        assertEquals("", editor.text.toString())
    }

    @Test fun glideWithoutPredictiveTypesButShowsNoCandidates() {
        open(FieldConfig(suggest = false, learn = true, autoCap = true, autocorrect = true, doubleSpace = true, action = 0))
        val p = Qwerty.clean("hello")
        controller.onGlideProgress(p.xs, p.ys, p.n, Qwerty.geometry)
        assertEquals(null, ui.bar[1])
        glide("hello")
        assertEquals("Hello ", editor.text.toString())
    }

    /** A field as Chrome and other apps really report it, run through the same rules the service uses. */
    private fun realField(inputType: Int, imeOptions: Int = 0) = FieldRules.config(inputType, imeOptions, TypingPrefs())

    @Test fun glideWorksInAFieldThatAsksForNoSuggestions() {
        open(realField(0x840a1)) // <input autocomplete=off spellcheck=false>, like Google's search box
        glide("hello")
        assertEquals("Hello ", editor.text.toString())
        glide("world")
        assertEquals("Hello world ", editor.text.toString())
        del()
        assertEquals("Hello ", editor.text.toString())
    }

    @Test fun glideWorksInTheAddressBar() {
        open(realField(0x80011, 0x12000002)) // URI and no suggestions
        glide("best")
        glide("pizza")
        assertEquals("best pizza ", editor.text.toString())
    }

    @Test fun whatAttachesToAGlidedWordTakesItsSpaceBackInTheAddressBar() {
        open(realField(0x80011))
        glide("hello")
        type(".")
        type("com")
        assertEquals("hello.com", editor.text.toString())
        open(realField(0x80011))
        glide("hello")
        controller.onText(".com")
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        assertEquals("hello.com", editor.text.toString())
        open(realField(0x80011))
        glide("hello")
        type("/")
        glide("world")
        assertEquals("hello/world ", editor.text.toString())
    }

    @Test fun aPickedSuggestionLosesItsSpaceToASlashInTheAddressBar() {
        open(realField(0x80011))
        type("hel")
        val shown = ui.bar[1]!!
        controller.onSuggestion(1)
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        type("/")
        assertEquals("$shown/", editor.text.toString())
    }

    @Test fun whatAttachesToAGlidedWordTakesItsSpaceBackWhereWordsAreNotTracked() {
        open(FieldConfig(suggest = false, learn = false, autoCap = false, autocorrect = false, doubleSpace = false, action = 0))
        glide("hello")
        type(".")
        type("com")
        assertEquals("hello.com", editor.text.toString())
        open(FieldConfig(suggest = false, learn = false, autoCap = false, autocorrect = false, doubleSpace = false, action = 0))
        glide("hello")
        controller.onText(".com")
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        assertEquals("hello.com", editor.text.toString())
        open(FieldConfig(suggest = false, learn = false, autoCap = false, autocorrect = false, doubleSpace = false, action = 0))
        glide("hello")
        type("/")
        glide("world")
        assertEquals("hello/world ", editor.text.toString())
    }

    @Test fun aLetterTypedAfterAGlideInAnUntrackedFieldKeepsItsSpace() {
        open(FieldConfig(suggest = false, learn = false, autoCap = false, autocorrect = false, doubleSpace = false, action = 0))
        glide("hello")
        type("x")
        assertEquals("hello x", editor.text.toString())
    }

    @Test fun theBarOffersCompletionsAndNextWordsInFieldsThatAskForNoSuggestions() {
        for (type in listOf(0x2ac001, 0x840a1, 0x80011)) { // an Instagram message, a page input with autocomplete off, the address bar
            open(realField(type))
            type("so hel")
            val shown = ui.bar[1]
            assertNotNull("completion in 0x${type.toString(16)}", shown)
            assertTrue(shown!!.lowercase().startsWith("hel"))
            controller.onSuggestion(1)
            controller.onUpdateSelection(editor.cursor, editor.cursor)
            assertEquals("0x${type.toString(16)}", "so ${shown.lowercase()} ", editor.text.toString().lowercase())
            open(realField(type))
            type("thank ")
            assertTrue("next word in 0x${type.toString(16)}: ${ui.bar}", ui.bar.contains("you"))
        }
    }

    @Test fun theBarNeverChangesOrLearnsWhatIsTypedWhereTheFieldAskedForNoSuggestions() {
        for (type in listOf(0x840a1, 0x880a1, 0x8c0a1, 0x80011)) { // web boxes with autocomplete off carry auto-correct too
            open(realField(type))
            type("so teh omw xqzvkw ")
            assertEquals("0x${type.toString(16)}", "so teh omw xqzvkw ", editor.text.toString().lowercase())
            assertEquals(0, user.count("xqzvkw"))
            assertEquals(0, user.pairCount("so", "teh"))
        }
    }

    @Test fun theOtherReadingsOfAGlideAreOfferedInAFieldThatAsksForNoSuggestions() {
        open(realField(0x80011))
        type("so ")
        glide("hello")
        val shown = ui.bar[0] ?: ui.bar[2]
        assertNotNull("the glide offers another reading", shown)
        controller.onSuggestion(if (ui.bar[0] != null) 0 else 2)
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        assertEquals("so " + shown!!.lowercase(), editor.text.toString().trimEnd().lowercase())
    }

    @Test fun noBarInAnEmailField() {
        open(realField(0xd1))
        type("hel")
        assertEquals(null, ui.bar[1])
        assertEquals(null, ui.bar[0])
    }

    @Test fun glideInAnEmailFieldTypesNoSpacesAndDeleteTakesBackExactlyTheWord() {
        open(realField(0xd1))
        glide("hello")
        glide("world")
        assertEquals("helloworld", editor.text.toString())
        del()
        assertEquals("hello", editor.text.toString())
        type("@")
        glide("world")
        assertEquals("hello@world", editor.text.toString())
        del()
        assertEquals("hello@", editor.text.toString())
    }

    @Test fun anotherReadingOfAGlideReplacesTheWordWithoutAddingASpaceWhereThereIsNone() {
        open(FieldConfig(suggest = true, learn = true, autoCap = false, autocorrect = false, doubleSpace = false, action = 0, glideSpaces = false))
        type("so ")
        glide("hello")
        val shown = ui.bar[0] ?: ui.bar[2]
        assertNotNull("the glide offers another reading", shown)
        val slot = if (ui.bar[0] != null) 0 else 2
        controller.onSuggestion(slot)
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        assertEquals("so " + shown!!.lowercase(), editor.text.toString().lowercase())
    }

    @Test fun noGlideInPasswordFields() {
        for (type in listOf(0x81, 0x91, 0xe1)) {
            open(realField(type))
            glide("hello")
            assertEquals("0x${type.toString(16)}", "", editor.text.toString())
        }
    }

    @Test fun nothingIsLearnedFromGlidingWhereTheFieldAsksForNoSuggestionsOrNoLearning() {
        for (field in listOf(realField(0x840a1), realField(0x40a1, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))) {
            open(field)
            glide("hello")
            glide("world")
            assertEquals(0, user.count("hello") + user.count("world"))
            assertEquals(0, user.pairCount("hello", "world") + user.pairCount("", "hello"))
        }
    }

    @Test fun aTooShortGlideTypesNothing() {
        val p = Qwerty.clean("hello")
        controller.onGlideEnd(floatArrayOf(p.xs[0], p.xs[0] + 1f), floatArrayOf(p.ys[0], p.ys[0]), 2, Qwerty.geometry)
        assertEquals("", editor.text.toString())
    }

    // ---- review round 1 ----

    @Test fun capsLockSurvivesARestartOfTheSameField() {
        type("a ")
        controller.onShift(); now += 100; controller.onShift()
        assertEquals(Shift.LOCK, controller.shift)
        type("H")
        controller.startInput(smart, editor.cursor, editor.cursor, restarting = true)
        assertEquals(Shift.LOCK, controller.shift)
        type("i")
        assertEquals("A HI", editor.text.toString())
        // A different field starts without it.
        controller.startInput(smart, editor.cursor, editor.cursor)
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test fun deleteByWordNeverCutsAnEmojiInHalf() {
        editor.text.append("😀".repeat(30) + "!") // no space within reach, and the look back starts mid-emoji
        editor.cursor = editor.text.length
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        controller.onDelete(true)
        val left = editor.text.toString()
        assertTrue("half an emoji left behind: ${left.length} chars", left.isNotEmpty() && !left.last().isHighSurrogate())
    }

    @Test fun aNewViewIsToldAboutCapsLockAndLosesTheEmojiSearch() {
        type("a ")
        controller.onShift(); now += 100; controller.onShift()
        controller.onEmojiSearch(true)
        ui.current = Shift.OFF; ui.bar = arrayOfNulls(3) // what a freshly made view shows
        controller.onNewView()
        controller.startInput(smart, editor.cursor, editor.cursor, restarting = true)
        assertEquals(Shift.LOCK, ui.current)
        assertNotNull(ui.bar[1])
        type("ok")
        assertEquals("A OK", editor.text.toString())
    }

    // ------------------------------------------------------------------ shift held, trackpad lines

    private val noCaps = FieldConfig(true, true, autoCap = false, autocorrect = false, doubleSpace = false, action = 0)

    @Test fun holdingShiftCapitalisesEveryLetterUntilItLifts() {
        open(noCaps)
        type("a")
        controller.onShiftHold(true)
        assertEquals(Shift.ONCE, ui.current)
        type("bcd")
        assertEquals("shift stays on while the finger is down", Shift.ONCE, ui.current)
        controller.onShiftHold(false)
        assertEquals(Shift.OFF, ui.current)
        type("e")
        assertEquals("aBCDe", editor.text.toString())
    }

    @Test fun holdingShiftAtASentenceStartDoesNotLeaveACapitalBehind() {
        assertEquals(Shift.ONCE, ui.current) // automatic, the field is empty
        controller.onShiftHold(true)
        type("ok")
        controller.onShiftHold(false)
        assertEquals("the automatic capital was used by the first letter", Shift.OFF, ui.current)
        type("a")
        assertEquals("OKa", editor.text.toString())
    }

    @Test fun holdingShiftWithCapsLockOnGivesCapsLockBack() {
        open(noCaps)
        now += 1_000; controller.onShift(); now += 100; controller.onShift()
        assertEquals(Shift.LOCK, ui.current)
        controller.onShiftHold(true)
        type("ab")
        controller.onShiftHold(false)
        assertEquals(Shift.LOCK, ui.current)
        type("c")
        assertEquals("ABC", editor.text.toString())
    }

    @Test fun autoCapitalDoesNotTurnShiftOffDuringAHold() {
        controller.onShiftHold(true)
        type("hi there")
        assertEquals("mid-sentence, but the finger is still on shift", Shift.ONCE, ui.current)
        type(". ok")
        assertEquals("HI THERE. OK", editor.text.toString())
        controller.onShiftHold(false)
        assertEquals(Shift.OFF, ui.current)
    }

    @Test fun aShiftReleaseWithoutAHoldChangesNothing() {
        open(noCaps)
        now += 1_000; controller.onShift()
        controller.onShiftHold(false)
        assertEquals("a plain tap keeps today's behaviour", Shift.ONCE, ui.current)
    }

    @Test fun aNewFieldForgetsAHeldShift() {
        open(noCaps)
        controller.onShiftHold(true)
        open(noCaps)
        type("a")
        controller.onShiftHold(false) // the finger lifts late, after the field changed
        type("b")
        assertEquals("ab", editor.text.toString())
        assertEquals(Shift.OFF, ui.current)
    }

    @Test fun theTrackpadMovesByLinesAndForgetsTheUndo() {
        type("so teh ")
        controller.onCursorMoveLines(-2)
        controller.onCursorMoveLines(1)
        controller.onCursorMoveLines(0)
        assertEquals(-1, editor.lineMoves)
        del()
        assertEquals("a delete after moving is a plain delete", "So the", editor.text.toString())
    }

    // ------------------------------------------------------------------ settings changed while the field is open

    @Test fun turningAutocorrectOffAppliesToTheWordBeingTyped() {
        type("so teh")
        assertTrue(ui.boldCenter)
        controller.updateConfig(smart.copy(autocorrect = false))
        assertFalse(ui.boldCenter)
        type(" ")
        assertEquals("So teh ", editor.text.toString())
    }

    @Test fun turningSuggestionsOffClearsTheBarAndOnBringsItBack() {
        type("so hel")
        assertNotNull(ui.bar[1])
        controller.updateConfig(smart.copy(suggest = false))
        assertEquals(listOf(null, null, null), ui.bar.toList())
        controller.updateConfig(smart)
        assertTrue("the word was read again: ${ui.bar.toList()}", ui.bar[1]!!.startsWith("hel"))
        controller.onSuggestion(1)
        assertTrue(editor.text.toString(), editor.text.startsWith("So hel") && editor.text.endsWith(" "))
    }

    @Test fun turningAutoCapitalOffDropsTheAutomaticShift() {
        assertEquals(Shift.ONCE, ui.current)
        controller.updateConfig(smart.copy(autoCap = false, capSentences = false))
        assertEquals(Shift.OFF, ui.current)
        type("hi")
        assertEquals("hi", editor.text.toString())
    }

    @Test fun turningGlideOffStopsGlides() {
        controller.updateConfig(smart.copy(glide = false))
        glide("hello")
        assertEquals("", editor.text.toString())
    }

    @Test fun turningDoubleSpaceAndSmartPunctuationOnAppliesAtOnce() {
        open(FieldConfig(true, true, autoCap = false, autocorrect = true, doubleSpace = false, action = 0))
        type("hi")
        type("  ")
        assertEquals("hi  ", editor.text.toString())
        controller.updateConfig(FieldConfig(true, true, autoCap = false, autocorrect = true, doubleSpace = true, action = 0, smartPunct = true))
        type("it's")
        type("  ")
        assertEquals("hi  it’s. ", editor.text.toString())
    }

    /**
     * After a rotation the view is made again and the same field is handed back, by some apps with the cursor of 0,0
     * it had when it was empty. Text before the cursor proves that wrong: it is not the start of a sentence.
     */
    @Test fun aFieldHandedBackWithAStaleCursorOfZeroDoesNotTurnShiftOn() {
        for (restarting in listOf(true, false)) {
            open(smart)
            type("abc def")
            assertEquals("Abc def", editor.text.toString())
            controller.onNewView()
            controller.startInput(smart, 0, 0, restarting)
            assertEquals("restarting $restarting", Shift.OFF, ui.current)
            runDelayed() // the look a moment after the field opened
            assertEquals("restarting $restarting", Shift.OFF, ui.current)
            type("p")
            assertEquals("Abc defp", editor.text.toString())
        }
    }

    @Test fun anEmptyFieldHandedBackStillStartsWithACapital() {
        controller.onNewView()
        controller.startInput(smart, 0, 0, restarting = true)
        assertEquals(Shift.ONCE, ui.current)
    }

    @Test fun capsLockSurvivesAFieldHandedBackWithAStaleCursorOfZero() {
        type("abc ")
        controller.onShift(); now += 100; controller.onShift()
        assertEquals(Shift.LOCK, ui.current)
        controller.onNewView()
        controller.startInput(smart, 0, 0, restarting = true)
        runDelayed()
        assertEquals(Shift.LOCK, ui.current)
        type("de")
        assertEquals("Abc DE", editor.text.toString())
    }

    /** A shift the user tapped for the next letter is theirs: the same field coming back does not take it away. */
    @Test fun aTappedShiftSurvivesTheSameFieldComingBackAndIsUsedOnce() {
        type("abc ")
        now += 1_000
        controller.onShift()
        assertEquals(Shift.ONCE, ui.current)
        controller.onNewView()
        controller.startInput(smart, 0, 0, restarting = true)
        runDelayed()
        assertEquals(Shift.ONCE, ui.current)
        type("de")
        assertEquals("Abc De", editor.text.toString())
        assertEquals(Shift.OFF, ui.current)
    }
}
