package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.Dictionary
import com.markfoundry.keyboard.engine.LanguageSpec
import com.markfoundry.keyboard.engine.Languages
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
    private val builds = ArrayList<LanguageSpec>()
    private val loader = ArrayDeque<() -> Unit>()
    private var changes = 0
    private var fail: LanguageSpec? = null
    private val failures = ArrayList<LanguageSpec>()

    private val engines = LanguageEngines(
        build = { lang -> builds += lang; if (lang == fail) error("no data") else "engine:${lang.id}:${builds.size}" },
        runBuild = { loader.addLast(it) },
        onActive = { changes++ },
        onFailure = { lang, _ -> failures += lang },
    )

    private fun load() { while (loader.isNotEmpty()) loader.removeFirst()() }

    @Test fun theFirstLanguageIsBuiltOnTheLoaderAndThenAnswers() {
        engines.use(Languages.ENGLISH)
        assertNull("nothing is built on the calling thread", engines.active)
        assertTrue(builds.isEmpty())
        load()
        assertEquals("engine:en_US:1", engines.active)
        assertEquals(1, changes)
    }

    @Test fun theOldLanguageAnswersWhileTheNewOneIsBuilt() {
        engines.use(Languages.ENGLISH); load()
        engines.use(Languages.HINGLISH)
        assertEquals(Languages.HINGLISH, engines.language)
        assertEquals("engine:en_US:1", engines.active)
        load()
        assertEquals("engine:hi_Latn:2", engines.active)
        assertEquals(2, changes)
    }

    @Test fun switchingBackAndForthNeverBuildsTwice() {
        engines.use(Languages.ENGLISH); load()
        engines.use(Languages.HINGLISH); load()
        repeat(5) {
            engines.use(Languages.ENGLISH)
            assertEquals("the switch is instant", "engine:en_US:1", engines.active)
            engines.use(Languages.HINGLISH)
            assertEquals("engine:hi_Latn:2", engines.active)
        }
        assertTrue("nothing was queued for the loader", loader.isEmpty())
        assertEquals(listOf(Languages.ENGLISH, Languages.HINGLISH), builds)
        assertEquals(12, changes)
    }

    @Test fun askingAgainForTheSameLanguageChangesNothing() {
        engines.use(Languages.ENGLISH); load()
        repeat(3) { engines.use(Languages.ENGLISH) }
        assertEquals(1, changes)
        assertEquals(1, builds.size)
    }

    @Test fun tappingTheGlobeTwiceWhileALanguageLoadsQueuesOneBuild() {
        engines.use(Languages.ENGLISH); load()
        engines.use(Languages.HINGLISH)
        engines.use(Languages.ENGLISH)
        engines.use(Languages.HINGLISH)
        assertEquals(1, loader.size)
    }

    @Test fun aLanguageThatFinishedLoadingAfterTheUserSwitchedAwayIsKeptButNotUsed() {
        engines.use(Languages.ENGLISH); load()
        engines.use(Languages.HINGLISH)
        engines.use(Languages.ENGLISH)
        load()
        assertEquals("engine:en_US:1", engines.active)
        assertEquals(1, changes)
        engines.use(Languages.HINGLISH)
        assertEquals("ready from the earlier build", "engine:hi_Latn:2", engines.active)
        assertTrue(loader.isEmpty())
    }

    @Test fun aLanguageThatCannotBeLoadedFallsBackToEnglish() {
        fail = Languages.HINGLISH
        engines.use(Languages.HINGLISH)
        load()
        assertEquals(listOf(Languages.HINGLISH), failures)
        assertEquals("engine:en_US:2", engines.active)
        assertEquals("what the user asked for is not rewritten", Languages.HINGLISH, engines.language)
        engines.use(Languages.HINGLISH)
        load()
        assertEquals("it is not tried again on every key", 2, builds.size)
        assertEquals("engine:en_US:2", engines.active)
    }

    @Test fun aBrokenLanguageKeepsTheEnglishThatWasAlreadyThere() {
        engines.use(Languages.ENGLISH); load()
        fail = Languages.HINGLISH
        engines.use(Languages.HINGLISH); load()
        assertEquals("engine:en_US:1", engines.active)
        assertEquals(1, changes)
    }

    @Test fun englishFailingIsTriedAgainNextTime() {
        fail = Languages.ENGLISH
        engines.use(Languages.ENGLISH); load()
        assertNull(engines.active)
        fail = null
        engines.use(Languages.ENGLISH); load()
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
        repeat(200) { i -> pool.execute { start.await(); shared.use(if (i % 2 == 0) Languages.ENGLISH else Languages.HINGLISH) } }
        start.countDown()
        pool.shutdown()
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS))
        shared.use(Languages.HINGLISH)
        loaderThread.shutdown()
        assertTrue(loaderThread.awaitTermination(10, TimeUnit.SECONDS))
        assertEquals(2, count.get())
        assertEquals("hi_Latn", shared.active)
    }

    @Test fun hinglishPaddingWordsAreHinglishWords() {
        assertNull(Languages.ENGLISH.padding)
        val dict = Dictionary.load(File("src/main/assets/dict/hi_Latn.bin").inputStream())
        val words = Languages.HINGLISH.padding!!
        assertEquals(3, words.size)
        for (w in words) assertTrue("$w is not in the Hinglish list", dict.indexOf(w) >= 0)
    }

    // ------------------------------------------------------------------ more than two languages

    private val german = Languages.byId("de")
    private val french = Languages.byId("fr")

    @Test fun everyRegisteredLanguageGetsItsOwnEngine() {
        for (lang in Languages.all) { engines.use(lang); load() }
        assertEquals(Languages.all, builds)
        assertEquals(Languages.all.size, engines.builtCount)
        engines.use(german)
        assertTrue("switching to a built language is instant", (engines.active as String).startsWith("engine:de:"))
        assertTrue(loader.isEmpty())
    }

    @Test fun enginesOfLanguagesSwitchedOffAreLetGo() {
        for (lang in listOf(Languages.ENGLISH, german, french)) { engines.use(lang); load() }
        assertEquals(3, engines.builtCount)
        engines.keep(setOf("en_US", "fr"))
        assertEquals("German was switched off", 2, engines.builtCount)
        assertEquals("engine:fr:3", engines.active)
        engines.use(german); load()
        assertEquals("asked for again, it is built again", "engine:de:4", engines.active)
    }

    @Test fun theLanguageBeingTypedIsKeptEvenWhenItIsSwitchedOff() {
        engines.use(Languages.ENGLISH); load()
        engines.use(german); load()
        engines.keep(setOf("en_US"))
        assertEquals("still answering until the user moves on", "engine:de:2", engines.active)
        assertEquals(2, engines.builtCount)
        engines.use(Languages.ENGLISH)
        assertEquals("engine:en_US:1", engines.active)
        assertEquals("and then let go", 1, engines.builtCount)
    }

    @Test fun aLanguageBuiltAfterItWasSwitchedOffIsNotKept() {
        engines.keep(setOf("en_US", "de"))
        engines.use(Languages.ENGLISH); load()
        engines.use(german)
        engines.keep(setOf("en_US"))
        engines.use(Languages.ENGLISH)
        load()
        assertEquals("engine:en_US:1", engines.active)
        assertEquals(1, engines.builtCount)
    }

    @Test fun aBrokenLanguageFallsBackToEnglishEvenWhenEnglishIsSwitchedOff() {
        engines.keep(setOf("de", "fr"))
        fail = german
        engines.use(german); load()
        assertEquals(listOf(german), failures)
        assertEquals("engine:en_US:2", engines.active)
        assertEquals(german, engines.language)
        engines.use(french); load()
        assertEquals("engine:fr:3", engines.active)
        assertEquals("the stand-in is not kept once a real language answers", 1, engines.builtCount)
    }

    @Test fun aBrokenLanguageIsTriedAgainAfterBeingSwitchedOffAndOn() {
        fail = german
        engines.use(german); load()
        assertEquals("engine:en_US:2", engines.active)
        fail = null
        engines.keep(setOf("en_US"))
        engines.keep(setOf("en_US", "de"))
        engines.use(german); load()
        assertEquals("engine:de:3", engines.active)
    }
}
