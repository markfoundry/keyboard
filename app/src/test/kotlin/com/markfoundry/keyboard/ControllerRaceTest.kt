package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.Emoji
import com.markfoundry.keyboard.engine.EmojiIndex
import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import com.markfoundry.keyboard.ime.FieldConfig
import com.markfoundry.keyboard.ime.InputController
import com.markfoundry.keyboard.ime.TextReplacements
import com.markfoundry.keyboard.ui.Shift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * The controller against a worker thread and an app that do not keep up: lookups finish when the test says so, and
 * the field reports its cursor late, merged or not at all, refuses characters and holds selections.
 */
class ControllerRaceTest {
    private val dict = Assets.dict
    private val editor = FakeEditor()
    private val ui = FakeUi()
    private var now = 1_000L
    private val user = UserWords(null)
    private val english = Suggester(dict, Assets.whitelist, user, Assets.next)
    private var active: Suggester? = english
    private val matcher = GlideMatcher(dict, Assets.next)
    private var glideLookups = 0
    private var wordLookups = 0
    private val replacements = TextReplacements(null).apply { add("omw", "On my way!") }
    private val sched = ManualScheduler()
    private lateinit var controller: InputController

    private val plain = FieldConfig(suggest = true, learn = true, autoCap = false, autocorrect = true, doubleSpace = true, action = 0)
    private val caps = FieldConfig(suggest = true, learn = true, autoCap = true, autocorrect = true, doubleSpace = true, action = 0)
    private val replacing = FieldConfig(true, true, autoCap = true, autocorrect = true, doubleSpace = true, action = 0, textReplace = true)
    private val noAutocorrect = FieldConfig(suggest = true, learn = true, autoCap = false, autocorrect = false, doubleSpace = true, action = 0)

    @Before fun setUp() {
        controller = InputController(editor, ui, { wordLookups++; active }, { glideLookups++; matcher }, { null }, user, sched, { now }, replacements)
        open(plain)
    }

    private fun open(config: FieldConfig, text: String = "", at: Int = text.length) {
        editor.text.setLength(0); editor.text.append(text); editor.cursor = at
        editor.dropUpdates()
        controller.startInput(config, at, at)
        sched.settle()
    }

    private fun key(ch: Char) = if (ch == ' ') controller.onSpace() else controller.onText(ch.toString())

    /** Slow typing: after every key the app reports the cursor and the worker catches up. */
    private fun type(s: String) {
        for (ch in s) { now += 120; key(ch); echo() }
    }

    /** Fast typing: neither the app nor the worker has answered by the time the next key comes. */
    private fun burst(s: String) {
        for (ch in s) { now += 30; key(ch) }
    }

    private fun echo() { editor.deliver(controller::onUpdateSelection); sched.settle() }
    private fun del() { now += 120; controller.onDelete(false); echo() }
    private fun text() = editor.text.toString()

    private fun glideEnd(word: String) {
        val p = Qwerty.clean(word)
        controller.onGlideEnd(p.xs, p.ys, p.n, Qwerty.geometry)
    }

    private fun glideProgress(word: String) {
        val p = Qwerty.clean(word)
        controller.onGlideProgress(p.xs, p.ys, p.n, Qwerty.geometry)
    }

    // ------------------------------------------------------------------ C.1 digits and symbols inside a word

    @Test fun aDigitAfterAWordDoesNotAutocorrectIt() {
        type("teh2 ")
        assertEquals("teh2 ", text())
    }

    @Test fun aWordWithADigitInsideIsLeftAlone() {
        type("h3llo wrld9 ")
        assertEquals("h3llo wrld9 ", text())
    }

    @Test fun namesWithUnderscoresAndAtSignsAreLeftAlone() {
        type("user_nmae @teh a@teh ")
        assertEquals("user_nmae @teh a@teh ", text())
    }

    @Test fun aWordThatStartsWithADigitIsLeftAlone() {
        type("2teh ")
        assertEquals("2teh ", text())
    }

    @Test fun aTokenWithADigitIsReadBackWhole() {
        open(plain, "so 2teh")
        type(" ")
        assertEquals("so 2teh ", text())
    }

    @Test fun tokensWithDigitsOrSymbolsAreNeverLearned() {
        type("zorb1 zorb1 zorb_x zorb_x ")
        for (w in listOf("zorb1", "zorb", "zorb_x", "x")) assertEquals(w, 0, user.count(w))
    }

    @Test fun aNumberBeingTypedShowsNothingInTheBar() {
        type("so 2024")
        assertEquals(listOf(null, null, null), ui.bar.toList())
        type(" ")
        assertEquals("so 2024 ", text())
    }

    @Test fun plainWordsAreStillCorrectedNextToDigits() {
        type("teh 2 teh ")
        assertEquals("the 2 the ", text())
    }

    // ------------------------------------------------------------------ C.2 the bold suggestion tells the truth

    @Test fun aRealWordIsNotShownInBold() {
        type("so hello")
        assertFalse("space will not change hello", ui.boldCenter)
    }

    @Test fun theBoldWordIsWhatSpaceWillType() {
        type("so teh")
        assertTrue(ui.boldCenter)
        assertEquals("the", ui.bar[1])
        assertEquals("“teh”", ui.bar[0])
        type(" ")
        assertEquals("so the ", text())
    }

    @Test fun wordsRunTogetherShowTheSplitInBold() {
        type("so helloworld")
        assertEquals("hello world", ui.bar[1])
        assertTrue(ui.boldCenter)
        controller.onSuggestion(1)
        echo()
        assertEquals("so hello world ", text())
        assertEquals("the word before the cursor is world, not the phrase", english.predictNext("world", false), ui.bar.toList())
    }

    @Test fun standaloneIIsShownInBold() {
        type("so i")
        assertEquals("I", ui.bar[1])
        assertTrue(ui.boldCenter)
    }

    @Test fun aShortcutShowsItsPhraseInBold() {
        open(replacing)
        type("so omw")
        assertEquals("On my way!", ui.bar[1])
        assertTrue(ui.boldCenter)
    }

    @Test fun nothingIsBoldWhenAutocorrectIsOff() {
        open(noAutocorrect)
        type("so teh")
        assertFalse(ui.boldCenter)
    }

    @Test fun aWordTheUserTookBackIsNotBoldAgain() {
        type("so teh ")
        del()
        assertEquals("so teh", text())
        assertFalse("space will keep teh this time", ui.boldCenter)
    }

    @Test fun nothingIsBoldForAWordWithADigit() {
        type("so teh2")
        assertFalse(ui.boldCenter)
    }

    // ------------------------------------------------------------------ C.3 glide ordering

    @Test fun aKeyTappedBeforeTheGlideMatchReturnsLandsAfterTheWord() {
        glideEnd("hello")
        controller.onText(".")
        sched.settle()
        assertEquals("hello.", text())
    }

    @Test fun spaceAndLettersTappedDuringTheMatchFollowTheWord() {
        glideEnd("hello")
        burst("ok")
        sched.settle()
        assertEquals("hello ok", text())
    }

    @Test fun deleteTappedDuringTheMatchTakesTheGlidedWordBack() {
        type("so ")
        glideEnd("hello")
        controller.onDelete(false)
        sched.settle()
        assertEquals("so ", text())
    }

    @Test fun aSecondGlideStartedDuringTheMatchDoesNotDropTheFirst() {
        glideEnd("hello")
        glideProgress("wor")
        glideEnd("world")
        sched.settle()
        assertEquals("hello world ", text())
    }

    @Test fun supersededProgressMatchesAreSkipped() {
        glideLookups = 0
        for (part in listOf("he", "hel", "hell", "hello", "hello")) glideProgress(part)
        sched.settle()
        assertEquals("only the newest finger path is worth matching", 1, glideLookups)
        assertEquals("hello", ui.bar[1])
    }

    @Test fun progressMatchesQueuedBeforeTheLiftDoNotRun() {
        for (part in listOf("he", "hel", "hell")) glideProgress(part)
        glideLookups = 0
        glideEnd("hello")
        sched.settle()
        assertEquals(1, glideLookups)
        assertEquals("hello ", text())
    }

    @Test fun afterAGlideTheOtherMatchesStayInTheBarAndReplaceTheWord() {
        type("so ")
        val p = Qwerty.clean("hello")
        val matches = matcher.match(p.xs, p.ys, p.n, Qwerty.geometry, "so")
        assumeTrue("the path has a second reading", matches.size >= 2)
        glideEnd("hello")
        echo()
        assertEquals("so ${matches[0]} ", text())
        assertEquals(matches[1], ui.bar[0])
        controller.onSuggestion(0)
        echo()
        assertEquals("so ${matches[1]} ", text())
        assertTrue("the first reading can be had back: ${ui.bar.toList()}", ui.bar.contains(matches[0]))
        type("x")
        assertFalse("typing on drops the other readings", ui.bar.contains(matches[0]) && ui.bar[0] == matches[0])
    }

    @Test fun aGlideWaitingForItsMatchSurvivesARestartOfTheSameField() {
        glideEnd("hello")
        controller.onText("x")
        controller.startInput(plain, 0, 0, restarting = true)
        sched.settle()
        assertEquals("hello x", text())
    }

    @Test fun aGlideWaitingForItsMatchIsDroppedByANewField() {
        glideEnd("hello")
        controller.onText("x")
        controller.startInput(plain, 0, 0)
        sched.settle()
        assertEquals("", text())
    }

    @Test fun keysAreLetThroughWhenTheWorkerNeverAnswersAGlide() {
        glideEnd("hello")
        burst("ok")
        assertEquals("", text())
        sched.worker.clear() // the worker is gone
        sched.runDelayed()
        assertEquals("ok", text())
        type("a")
        assertEquals("oka", text())
    }

    @Test fun aSuggestionTapWhileAGlideIsOnItsWayIsIgnored() {
        type("so hel")
        glideEnd("world")
        controller.onSuggestion(1)
        sched.settle()
        assertEquals("so hel world ", text())
    }

    @Test fun aLookupThatThrowsDoesNotLoseTheKeysBehindIt() {
        active = null
        val broken = InputController(editor, ui, { error("lookup broke") }, { error("matcher broke") }, { null }, user, sched, { now }, replacements)
        broken.startInput(plain, 0, 0)
        sched.settle()
        val p = Qwerty.clean("hello")
        broken.onGlideEnd(p.xs, p.ys, p.n, Qwerty.geometry)
        broken.onText("a")
        broken.onSpace()
        sched.settle()
        assertEquals("a ", text())
    }

    // ------------------------------------------------------------------ C.4 language switch seen from the controller

    @Test fun lookupsQueuedBeforeALanguageSwitchDoNotShowTheOldLanguage() {
        val otherUser = UserWords(null).apply { learn("zzqx", 2) }
        val other = Suggester(dict, Assets.whitelist, otherUser, Assets.next)
        burst("zzqx")
        active = other
        controller.onEngineReady()
        ui.history.clear()
        sched.settle()
        assertTrue("the bar was refreshed", ui.history.isNotEmpty())
        for (bar in ui.history) assertFalse("old language shown: $bar", bar.contains("“zzqx”"))
    }

    @Test fun lookupsForLettersAlreadyTypedOverAreSkipped() {
        wordLookups = 0
        burst("hello")
        sched.settle()
        assertEquals("only the word as it stands now is looked up", 1, wordLookups)
        assertEquals("hello", ui.bar[1])
    }

    @Test fun spaceRightAfterASwitchUsesTheNewLanguage() {
        val otherUser = UserWords(null).apply { learn("teh", 2) }
        val other = Suggester(dict, Assets.whitelist, otherUser, Assets.next)
        type("teh")
        active = other
        controller.onEngineReady()
        controller.onSpace()
        assertEquals("teh is a word in the new language", "teh ", text())
    }

    // ------------------------------------------------------------------ C.5 typos are not learned

    @Test fun aTypoLeftUncorrectedIsNotLearned() {
        open(noAutocorrect)
        type("teh teh teh ")
        assertEquals("teh teh teh ", text())
        assertEquals(0, user.count("teh"))
    }

    @Test fun aNearMissThatWasNotConfidentEnoughToCorrectIsNotLearned() {
        val candidates = listOf("thw", "adn", "wrok", "taht", "hte", "fo", "nto", "yuo", "si", "wsa", "tge", "bal", "cna", "eht")
        val typo = candidates.firstOrNull { w ->
            val r = english.suggest(w)
            !r.typedValid && r.autocorrect == null && r.split == null && r.items.any { it.length == w.length && it.lowercase() != w }
        }
        assumeTrue("no such typo in this dictionary", typo != null)
        type("$typo $typo ")
        assertEquals("$typo $typo ", text())
        assertEquals(0, user.count(typo!!))
    }

    @Test fun aWordWithNothingCloseIsStillLearned() {
        type("zorblax ")
        assertEquals(1, user.count("zorblax"))
    }

    @Test fun pickingTheTypedWordFromTheBarLearnsIt() {
        type("so teh")
        controller.onSuggestion(0)
        assertEquals("so teh ", text())
        assertTrue(user.isKnown("teh"))
    }

    @Test fun takingAnAutocorrectBackLearnsTheWord() {
        type("so teh ")
        del()
        assertTrue(user.isKnown("teh"))
    }

    // ------------------------------------------------------------------ C.6 safety

    @Test fun aCursorMoveTheKeyboardNeverHeardAboutCannotMangleTheText() {
        open(plain, "the quick teh")
        editor.userMovesCursor(9)
        editor.dropUpdates()
        controller.onSpace()
        assertEquals("the quick  teh", text())
    }

    @Test fun aSuggestionIsNotAppliedToAWordThatIsNoLongerUnderTheCursor() {
        open(plain, "the quick teh")
        editor.userMovesCursor(3)
        editor.dropUpdates()
        controller.onSuggestion(1)
        assertEquals("the quick teh", text())
    }

    @Test fun deleteAfterACorrectionOnlyRestoresWhenTheCorrectionIsStillThere() {
        type("so teh ")
        assertEquals("so the ", text())
        editor.userMovesCursor(2)
        editor.dropUpdates()
        controller.onDelete(false)
        assertEquals("s the ", text())
    }

    @Test fun typingOverASelectionRereadsTheWord() {
        open(plain, "hello wor ld")
        editor.select(3, 9)
        controller.onUpdateSelection(3, 9)
        sched.settle()
        controller.onText("p")
        echo()
        assertEquals("help ld", text())
        val picked = ui.bar[1]!!
        assertTrue("the bar is about help, not p: $picked", picked.startsWith("help"))
        controller.onSuggestion(1)
        assertEquals("the pick uses the space that was there", "$picked ld", text())
    }

    @Test fun aRefusedCharacterDoesNotLeaveTheWordOneAhead() {
        editor.reject = { it == 'q' }
        type("so teqh ")
        assertEquals("so the ", text())
    }

    @Test fun aFullFieldDoesNotLeaveTheWordOneAhead() {
        editor.maxLength = 6
        type("so tehx")
        assertEquals("so teh", text())
        now += 1_000
        sched.runDelayed()
        sched.settle()
        assertEquals("the", ui.bar[1])
        editor.maxLength = 100
        type(" ")
        assertEquals("so the ", text())
    }

    @Test fun cursorReportsThatNeverComeDoNotHideALaterCursorMove() {
        burst("he hello")
        editor.dropUpdates()
        sched.settle()
        now += 1_000
        sched.runDelayed()
        sched.settle()
        editor.userMovesCursor(2)
        echo()
        val picked = ui.bar[1]!!
        assertNotEquals("the word under the cursor is he", "hello", picked)
        controller.onSuggestion(1)
        assertEquals("the pick uses the space that was there", "$picked hello", text())
    }

    /** A guess picked mid-line, then the bar's emoji tapped before the bar has caught up: the emoji does not stick to the word. */
    @Test fun aBarEmojiTappedRightAfterAMidLinePickTypesTheSpaceThePickLeftOut() {
        val hearts = EmojiIndex(listOf(listOf(Emoji("❤️", "red heart", "love|valentine", emptyList()))))
        controller = InputController(editor, ui, { active }, { matcher }, { hearts }, user, sched, { now }, replacements)
        open(plain.copy(emojiSuggest = true), "so love world", 7)
        assertEquals("love", ui.bar[1])
        assertEquals("❤️", ui.bar[2])
        controller.onSuggestion(1)
        editor.deliver(controller::onUpdateSelection) // the app answers, the worker has not
        controller.onSuggestion(2)
        assertEquals("so love ❤️  world", text())
    }

    /** The same late move, into the middle of a word: the bar is about nothing, and the word is left as it stands. */
    @Test fun cursorReportsThatNeverComeDoNotHideALaterCursorMoveIntoAWord() {
        burst("hello")
        editor.dropUpdates()
        sched.settle()
        now += 1_000
        sched.runDelayed()
        sched.settle()
        editor.userMovesCursor(2)
        echo()
        assertTrue("nothing is offered for the he of hello: ${ui.bar}", ui.bar.all { it == null })
        for (slot in 0..2) controller.onSuggestion(slot)
        assertEquals("hello", text())
        type(" ")
        assertEquals("he llo", text())
    }

    /** The cursor is moved into a word and the app says nothing: the space finds out by reading the field. */
    @Test fun aCursorMovedIntoAWordWithNoReportLeavesTheWordAlone() {
        type("tehran")
        editor.userMovesCursor(3)
        editor.dropUpdates()
        now += 120
        key(' ')
        echo()
        assertEquals("teh is not corrected, and nothing of tehran is replaced", "teh ran", text())
        assertFalse(user.count("teh") > 0)
    }

    @Test fun mergedCursorReportsAreStillRecognisedAsOurOwn() {
        burst("so teh ")
        editor.deliverLast(controller::onUpdateSelection)
        sched.settle()
        assertEquals("so the ", text())
        del()
        assertEquals("the correction can still be taken back", "so teh", text())
    }

    @Test fun lateCursorReportsAreStillRecognisedAsOurOwn() {
        burst("so teh ")
        sched.settle()
        echo()
        del()
        assertEquals("so teh", text())
    }

    @Test fun aFailedReadIsNotTakenForTheStartOfASentence() {
        editor.text.setLength(0); editor.text.append("hello"); editor.cursor = 5
        editor.ready = false
        controller.startInput(caps, 5, 5)
        sched.settle()
        assertEquals("there is text before the cursor, it just could not be read", Shift.OFF, ui.current)
    }

    @Test fun anUnreadableFieldAtPositionZeroIsStillASentenceStart() {
        editor.ready = false
        controller.startInput(caps, 0, 0)
        sched.settle()
        assertEquals(Shift.ONCE, ui.current)
    }

    @Test fun afterAReplacementPhraseTheContextIsReadFromThePhrase() {
        open(replacing)
        type("omw ")
        assertEquals("On my way! ", text())
        assertEquals(english.predictNext(null, true).map { it.replaceFirstChar { c -> c.uppercaseChar() } }, ui.bar.toList())
    }
}
