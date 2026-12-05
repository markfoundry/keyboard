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

    /** An older build ran again after the move and wrote the old file anew: both hold words, and none are lost. */
    @Test fun anEnglishFileThatAlreadyExistsIsNeverOverwrittenByTheOldOne() {
        val dir = tempDir()
        UserWords(File(dir, "user_words_en_US.txt")).apply {
            learn("newer", 2); learn("both", 5)
            repeat(2) { noteNext("hello", "newer") }
            repeat(4) { noteNext("see", "both") }
            save()
        }
        UserWords(File(dir, UserWordStore.LEGACY_FILE)).apply {
            learn("older", 3); learn("both", 2)
            repeat(3) { noteNext("dear", "older") }
            repeat(2) { noteNext("see", "both") }
            save()
        }
        val english = UserWordStore(dir).of("en_US")
        assertTrue(english.isKnown("newer"))
        assertTrue("the old file's words were merged in, not dropped", english.isKnown("older"))
        assertEquals(6, english.count("older"))
        assertEquals("the larger count wins", 9, english.count("both"))
        assertEquals(3, english.pairCount("dear", "older"))
        assertEquals(2, english.pairCount("hello", "newer"))
        assertEquals(4, english.pairCount("see", "both"))
        assertEquals("the old file went only after the merged one was written", listOf("user_words_en_US.txt"), dir.names())
        val reread = UserWordStore(dir).of("en_US")
        for (w in listOf("newer", "older", "both")) assertTrue(w, reread.isKnown(w))
        assertEquals(3, reread.pairCount("dear", "older"))
    }

    @Test fun whenTheMergedFileCannotBeWrittenTheOldOneStays() {
        val dir = tempDir()
        UserWords(File(dir, "user_words_en_US.txt")).apply { learn("newer", 2); save() }
        UserWords(File(dir, UserWordStore.LEGACY_FILE)).apply { learn("older", 2); save() }
        // The save writes a .tmp beside the file; a folder squatting on that name makes it fail.
        File(dir, "user_words_en_US.txt.tmp").mkdirs()
        val english = UserWordStore(dir).of("en_US")
        assertTrue("both are known for this run", english.isKnown("newer") && english.isKnown("older"))
        assertTrue("and the old file is still there for the next try", File(dir, UserWordStore.LEGACY_FILE).exists())
        File(dir, "user_words_en_US.txt.tmp").delete()
        assertTrue(UserWordStore(dir).of("en_US").isKnown("older"))
        assertFalse(File(dir, UserWordStore.LEGACY_FILE).exists())
    }

    @Test fun aFileSystemThatRefusesTheRenameGetsACopyInstead() {
        val dir = tempDir()
        UserWords(File(dir, UserWordStore.LEGACY_FILE)).apply { learn("priyanshu", 2); save() }
        val refusedOnce = UserWordStore(dir) { from, to -> from.name != UserWordStore.LEGACY_FILE && from.renameTo(to) }
        assertTrue(refusedOnce.of("en_US").isKnown("priyanshu"))
        assertEquals("copied, then the old file removed", listOf("user_words_en_US.txt"), dir.names())
    }

    @Test fun whenNeitherRenameNorCopyWorksEnglishGoesOnUsingTheOldFile() {
        val dir = tempDir()
        UserWords(File(dir, UserWordStore.LEGACY_FILE)).apply { learn("priyanshu", 2); save() }
        val stuck = UserWordStore(dir) { _, _ -> false }
        val english = stuck.of("en_US")
        assertTrue("nothing was lost", english.isKnown("priyanshu"))
        assertEquals("no half-made English file is left behind", listOf(UserWordStore.LEGACY_FILE), dir.names())
        english.learn("zorblax", 2)
        stuck.save()
        assertEquals("what is learned meanwhile goes to the old file", listOf(UserWordStore.LEGACY_FILE), dir.names())
        // The next start, on a file system that behaves, moves everything.
        val later = UserWordStore(dir).of("en_US")
        assertTrue(later.isKnown("priyanshu") && later.isKnown("zorblax"))
        assertEquals(listOf("user_words_en_US.txt"), dir.names())
    }

    @Test fun forgettingWhileEnglishIsStillInTheOldFileClearsThatFile() {
        val dir = tempDir()
        UserWords(File(dir, UserWordStore.LEGACY_FILE)).apply { learn("priyanshu", 2); save() }
        val stuck = UserWordStore(dir) { _, _ -> false }
        stuck.of("en_US")
        stuck.clear()
        assertFalse(UserWordStore(dir).of("en_US").isKnown("priyanshu"))
    }

    @Test fun forgettingAlsoRemovesHalfWrittenCopies() {
        val dir = tempDir()
        UserWordStore(dir).apply { of("en_US").learn("priyanshu", 2); save() }
        File(dir, "user_words_de.txt.tmp").writeText("#v2\t1\ngeheim\t2\t1\n")
        File(dir, "user_words_en_US.txt.tmp").writeText("#v2\t1\nsecret\t2\t1\n")
        File(dir, "replacements.txt").writeText("omw\tOn my way!\n")
        val store = UserWordStore(dir)
        store.of("en_US")
        store.clear()
        assertEquals("only learned-word files are touched", listOf("replacements.txt", "user_words_en_US.txt"), dir.names())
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
