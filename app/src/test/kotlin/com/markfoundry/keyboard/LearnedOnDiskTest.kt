package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import com.markfoundry.keyboard.ime.FieldConfig
import com.markfoundry.keyboard.ime.InputController
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * What reaches the learned-words file, typed through the controller. The privacy policy (docs/play/privacy-policy.md,
 * "Learned words and word pairs") describes exactly this: change one only together with the other.
 */
class LearnedOnDiskTest {
    @get:Rule val tmp = TemporaryFolder()

    private val editor = FakeEditor()
    private val ui = FakeUi()
    private var now = 1_000L
    private lateinit var file: File
    private lateinit var user: UserWords
    private lateinit var controller: InputController
    private val learning = FieldConfig(suggest = true, learn = true, autoCap = false, autocorrect = true, doubleSpace = true, action = 0)

    @Before fun setUp() {
        file = File(tmp.root, "user_words_en_US.txt")
        user = UserWords(file)
        val suggester = Suggester(Assets.dict, Assets.whitelist, user, Assets.next)
        controller = InputController(editor, ui, { suggester }, { GlideMatcher(Assets.dict, Assets.next) }, { null }, user, SyncScheduler(), { now })
    }

    private fun typeIn(config: FieldConfig, s: String) {
        editor.text.setLength(0); editor.cursor = 0
        controller.startInput(config, 0, 0)
        for (ch in s) {
            now += 120
            if (ch == ' ') controller.onSpace() else controller.onText(ch.toString())
            controller.onUpdateSelection(editor.cursor, editor.cursor)
        }
    }

    /** The saved lines without the header, as "key TAB count". */
    private fun saved(): Set<String> {
        user.save()
        if (!file.exists()) return emptySet()
        return file.readLines().filterNot { it.startsWith("#") }.mapTo(HashSet()) { it.substringBeforeLast('\t') }
    }

    @Test fun anUnknownWordIsOnDiskAfterOneUseButNotYetAWord() {
        typeIn(learning, "zorblax ")
        assertEquals(setOf("zorblax\t1"), saved())
        assertFalse("one use is saved, but not offered or trusted yet", user.isKnown("zorblax"))
        assertEquals(emptyList<Pair<String, Int>>(), user.withPrefix("zor", 3))
    }

    @Test fun theSecondUseMakesItAWord() {
        typeIn(learning, "zorblax zorblax ")
        assertTrue(user.isKnown("zorblax"))
        assertTrue("zorblax\t2" in saved())
    }

    @Test fun aPairOfOrdinaryWordsIsOnDiskAfterOneUseButNotYetSuggested() {
        typeIn(learning, "good morning ")
        assertEquals(setOf("good morning\t1"), saved())
        assertEquals(emptyList<String>(), user.followers("good"))
    }

    @Test fun nothingReachesDiskFromAFieldThatDoesNotLearn() {
        typeIn(learning.copy(learn = false), "zorblax good morning ")
        assertEquals(emptySet<String>(), saved())
        assertFalse(file.exists())
    }

    @Test fun onlyLettersAndApostrophesUpTo64AreSaved() {
        user.learn("a".repeat(64), 2)
        user.learn("a".repeat(65), 2)
        user.learn("h3llo", 2)
        user.learn("user_name", 2)
        user.learn("jane@example", 2)
        user.learn("", 2)
        user.noteNext("b".repeat(65), "good")
        assertEquals(setOf("a".repeat(64) + "\t2"), saved())
    }

    /** A whole address is never one word, but "." and "@" end a word, so its letter-only parts are words like any other. */
    @Test fun anAddressIsNeverSavedWholeButItsPartsCanBe() {
        typeIn(learning, "www.zorblaxsite.com ")
        val keys = saved().map { it.substringBefore('\t') }
        assertTrue(keys.none { '.' in it || '@' in it })
        assertTrue("zorblaxsite" in keys)
    }
}
