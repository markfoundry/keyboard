package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.UserWordStore
import com.markfoundry.keyboard.engine.UserWords
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Learned words are kept per language, and the single file from before languages becomes the English one. */
class UserWordStoreTest {
    private fun tempDir(): File =
        File(System.getProperty("java.io.tmpdir"), "kb-store-${System.nanoTime()}").apply { mkdirs(); deleteOnExit() }

    private fun File.names() = (list() ?: emptyArray()).sorted()

    @Test fun eachLanguageHasItsOwnWordsAndItsOwnFile() {
        val dir = tempDir()
        val store = UserWordStore(dir)
        store.of("de").learn("grüezi", 2)
        store.of("en_US").learn("priyanshu", 2)
        assertFalse("German typing taught English nothing", store.of("en_US").isKnown("grüezi"))
        assertFalse(store.of("de").isKnown("priyanshu"))
        assertSame("one language, one set of words", store.of("de"), store.of("de"))
        assertNotSame(store.of("de"), store.of("en_US"))
        store.save()
        assertEquals(listOf("user_words_de.txt", "user_words_en_US.txt"), dir.names())
        val again = UserWordStore(dir)
        assertTrue(again.of("de").isKnown("grüezi"))
        assertTrue(again.of("en_US").isKnown("priyanshu"))
        assertFalse(again.of("fr").isKnown("grüezi"))
    }

    @Test fun theOldSingleFileBecomesTheEnglishFileWithEverythingInIt() {
        val dir = tempDir()
        val old = UserWords(File(dir, UserWordStore.LEGACY_FILE))
        old.learn("priyanshu", 3)
        old.learn("zorblax")
        repeat(3) { old.noteNext("hello", "priyanshu") }
        old.save()
        val before = File(dir, UserWordStore.LEGACY_FILE).readText()

        val english = UserWordStore(dir).of("en_US")
        assertEquals("nothing but the name changed", before, File(dir, "user_words_en_US.txt").readText())
        assertEquals("the old file is gone, not left to be read twice", listOf("user_words_en_US.txt"), dir.names())
        assertEquals(6, english.count("priyanshu"))
        assertEquals(1, english.count("zorblax"))
        assertEquals(3, english.pairCount("hello", "priyanshu"))
    }

    @Test fun theMoveHappensWhicheverLanguageIsAskedForFirst() {
        val dir = tempDir()
        UserWords(File(dir, UserWordStore.LEGACY_FILE)).apply { learn("priyanshu", 2); save() }
        val store = UserWordStore(dir)
        assertFalse("the old words are English, not German", store.of("de").isKnown("priyanshu"))
        assertTrue(store.of("en_US").isKnown("priyanshu"))
        assertFalse(File(dir, UserWordStore.LEGACY_FILE).exists())
    }

    @Test fun anEnglishFileThatAlreadyExistsIsNeverOverwrittenByTheOldOne() {
        val dir = tempDir()
        UserWords(File(dir, "user_words_en_US.txt")).apply { learn("newer", 2); save() }
        UserWords(File(dir, UserWordStore.LEGACY_FILE)).apply { learn("older", 2); save() }
        val english = UserWordStore(dir).of("en_US")
        assertTrue(english.isKnown("newer"))
        assertFalse(english.isKnown("older"))
        assertEquals(listOf("user_words_en_US.txt"), dir.names())
    }

    @Test fun movingTwiceChangesNothing() {
        val dir = tempDir()
        UserWords(File(dir, UserWordStore.LEGACY_FILE)).apply { learn("priyanshu", 2); save() }
        UserWordStore(dir).of("en_US")
        val second = UserWordStore(dir)
        assertTrue(second.of("en_US").isKnown("priyanshu"))
        second.save()
        assertTrue(UserWordStore(dir).of("en_US").isKnown("priyanshu"))
    }

    @Test fun forgettingClearsEveryLanguageIncludingOnesNotOpenedYet() {
        val dir = tempDir()
        UserWordStore(dir).apply {
            of("en_US").learn("priyanshu", 2)
            of("de").learn("grüezi", 2)
            of("fr").learn("zut", 2)
            save()
        }
        val store = UserWordStore(dir)
        val english = store.of("en_US") // German and French were not used since the keyboard started
        store.clear()
        assertFalse(english.isKnown("priyanshu"))
        assertEquals("their files are gone too", listOf("user_words_en_US.txt"), dir.names())
        val after = UserWordStore(dir)
        for ((id, word) in listOf("en_US" to "priyanshu", "de" to "grüezi", "fr" to "zut")) assertFalse(id, after.of(id).isKnown(word))
    }

    @Test fun forgettingAlsoClearsWordsFromBeforeLanguages() {
        val dir = tempDir()
        UserWords(File(dir, UserWordStore.LEGACY_FILE)).apply { learn("priyanshu", 2); save() }
        UserWordStore(dir).clear()
        assertFalse(UserWordStore(dir).of("en_US").isKnown("priyanshu"))
        assertFalse(File(dir, UserWordStore.LEGACY_FILE).exists())
    }

    @Test fun withoutAFolderNothingIsWrittenAndNothingBreaks() {
        val store = UserWordStore(null)
        store.of("de").learn("grüezi", 2)
        store.save()
        store.clear()
        assertFalse(store.of("de").isKnown("grüezi"))
    }

    @Test fun aFolderThatCannotBeWrittenIsNotACrash() {
        val nowhere = File(System.getProperty("java.io.tmpdir"), "kb-missing-${System.nanoTime()}")
        val store = UserWordStore(nowhere)
        store.of("en_US").learn("priyanshu", 2)
        store.save()
        store.clear()
    }

    @Test fun onlyLanguagesThatChangedAreWritten() {
        val dir = tempDir()
        val store = UserWordStore(dir)
        store.of("de")
        store.of("en_US").learn("priyanshu", 2)
        store.save()
        assertEquals(listOf("user_words_en_US.txt"), dir.names())
    }
}
