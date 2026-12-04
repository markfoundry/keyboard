package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.UserWords
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class UserWordsTest {
    /** Saving runs on the worker thread, where an exception would take the whole keyboard down. */
    @Test fun aFileThatCannotBeWrittenOrReadIsNotACrash() {
        val nowhere = File(System.getProperty("java.io.tmpdir"), "kb-missing-${System.nanoTime()}/user_words.txt")
        val words = UserWords(nowhere)
        words.learn("priyanshu", 2)
        words.save()
        words.clear()
        val dir = File(System.getProperty("java.io.tmpdir"), "kb-dir-${System.nanoTime()}").apply { mkdirs(); deleteOnExit() }
        UserWords(dir).load() // a directory where the file should be
        assertTrue(UserWords(nowhere).apply { load() }.count("priyanshu") == 0)
    }
}
