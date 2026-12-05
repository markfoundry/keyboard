package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.Dictionary
import com.markfoundry.keyboard.engine.Language
import com.markfoundry.keyboard.ime.LanguageEngines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The language switch: engines stand in as strings, and the loader thread runs when the test says so. */
class LanguageEnginesTest {
    private val builds = ArrayList<Language>()
    private val loader = ArrayDeque<() -> Unit>()
    private var changes = 0
    private var fail: Language? = null
    private val failures = ArrayList<Language>()

    private val engines = LanguageEngines(
        build = { lang -> builds += lang; if (lang == fail) error("no data") else "engine:${lang.id}:${builds.size}" },
        runBuild = { loader.addLast(it) },
        onActive = { changes++ },
        onFailure = { lang, _ -> failures += lang },
    )

    private fun load() { while (loader.isNotEmpty()) loader.removeFirst()() }

    @Test fun theFirstLanguageIsBuiltOnTheLoaderAndThenAnswers() {
        engines.use(Language.ENGLISH)
        assertNull("nothing is built on the calling thread", engines.active)
        assertTrue(builds.isEmpty())
        load()
        assertEquals("engine:en_US:1", engines.active)
        assertEquals(1, changes)
    }

    @Test fun theOldLanguageAnswersWhileTheNewOneIsBuilt() {
        engines.use(Language.ENGLISH); load()
        engines.use(Language.HINGLISH)
        assertEquals(Language.HINGLISH, engines.language)
        assertEquals("engine:en_US:1", engines.active)
        load()
        assertEquals("engine:hi_Latn:2", engines.active)
        assertEquals(2, changes)
    }

    @Test fun switchingBackAndForthNeverBuildsTwice() {
        engines.use(Language.ENGLISH); load()
        engines.use(Language.HINGLISH); load()
        repeat(5) {
            engines.use(Language.ENGLISH)
            assertEquals("the switch is instant", "engine:en_US:1", engines.active)
            engines.use(Language.HINGLISH)
            assertEquals("engine:hi_Latn:2", engines.active)
        }
        assertTrue("nothing was queued for the loader", loader.isEmpty())
        assertEquals(listOf(Language.ENGLISH, Language.HINGLISH), builds)
        assertEquals(12, changes)
    }

    @Test fun askingAgainForTheSameLanguageChangesNothing() {
        engines.use(Language.ENGLISH); load()
        repeat(3) { engines.use(Language.ENGLISH) }
        assertEquals(1, changes)
        assertEquals(1, builds.size)
    }

    @Test fun tappingTheGlobeTwiceWhileALanguageLoadsQueuesOneBuild() {
        engines.use(Language.ENGLISH); load()
        engines.use(Language.HINGLISH)
        engines.use(Language.ENGLISH)
        engines.use(Language.HINGLISH)
        assertEquals(1, loader.size)
    }

    @Test fun aLanguageThatFinishedLoadingAfterTheUserSwitchedAwayIsKeptButNotUsed() {
        engines.use(Language.ENGLISH); load()
        engines.use(Language.HINGLISH)
        engines.use(Language.ENGLISH)
        load()
        assertEquals("engine:en_US:1", engines.active)
        assertEquals(1, changes)
        engines.use(Language.HINGLISH)
        assertEquals("ready from the earlier build", "engine:hi_Latn:2", engines.active)
        assertTrue(loader.isEmpty())
    }

    @Test fun aLanguageThatCannotBeLoadedFallsBackToEnglish() {
        fail = Language.HINGLISH
        engines.use(Language.HINGLISH)
        load()
        assertEquals(listOf(Language.HINGLISH), failures)
        assertEquals("engine:en_US:2", engines.active)
        assertEquals("what the user asked for is not rewritten", Language.HINGLISH, engines.language)
        engines.use(Language.HINGLISH)
        load()
        assertEquals("it is not tried again on every key", 2, builds.size)
        assertEquals("engine:en_US:2", engines.active)
    }

    @Test fun aBrokenLanguageKeepsTheEnglishThatWasAlreadyThere() {
        engines.use(Language.ENGLISH); load()
        fail = Language.HINGLISH
        engines.use(Language.HINGLISH); load()
        assertEquals("engine:en_US:1", engines.active)
        assertEquals(1, changes)
    }

    @Test fun englishFailingIsTriedAgainNextTime() {
        fail = Language.ENGLISH
        engines.use(Language.ENGLISH); load()
        assertNull(engines.active)
        fail = null
        engines.use(Language.ENGLISH); load()
        assertEquals("engine:en_US:2", engines.active)
    }

    @Test fun manyThreadsAskingAtOnceBuildEachLanguageOnce() {
        val count = AtomicInteger()
        val pool = Executors.newFixedThreadPool(8)
        val loaderThread = Executors.newSingleThreadExecutor()
        val shared = LanguageEngines(
            build = { lang -> count.incrementAndGet(); Thread.sleep(5); lang.id },
            runBuild = { loaderThread.execute(it) },
            onActive = {},
        )
        val start = CountDownLatch(1)
        repeat(200) { i -> pool.execute { start.await(); shared.use(if (i % 2 == 0) Language.ENGLISH else Language.HINGLISH) } }
        start.countDown()
        pool.shutdown()
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS))
        shared.use(Language.HINGLISH)
        loaderThread.shutdown()
        assertTrue(loaderThread.awaitTermination(10, TimeUnit.SECONDS))
        assertEquals(2, count.get())
        assertEquals("hi_Latn", shared.active)
    }

    @Test fun hinglishPaddingWordsAreHinglishWords() {
        assertNull(LanguageEngines.padding(Language.ENGLISH))
        val dict = Dictionary.load(File("src/main/assets/dict/hi_Latn.bin").inputStream())
        val words = LanguageEngines.padding(Language.HINGLISH)!!
        assertEquals(3, words.size)
        for (w in words) assertTrue("$w is not in the Hinglish list", dict.indexOf(w) >= 0)
    }
}
