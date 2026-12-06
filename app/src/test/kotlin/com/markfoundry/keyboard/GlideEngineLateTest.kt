package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import com.markfoundry.keyboard.ime.FieldConfig
import com.markfoundry.keyboard.ime.InputController
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * A glide finished before the word engine has loaded (the keyboard's process was just started). The scheduler runs
 * only when told to, so each test decides when the engine arrives: late, between two steps, or never.
 */
class GlideEngineLateTest {
    private val editor = FakeEditor()
    private val ui = FakeUi()
    private var now = 1_000L
    private val user = UserWords(null)
    private val suggester = Suggester(Assets.dict, Assets.whitelist, user, Assets.next)
    private val matcher = GlideMatcher(Assets.dict, Assets.next)
    /** What the service hands out: nothing until the loader is done. */
    private var engine: GlideMatcher? = null
    private val sched = ManualScheduler()
    private lateinit var controller: InputController
    private val field = FieldConfig(suggest = true, learn = true, autoCap = false, autocorrect = true, doubleSpace = true, action = 0)

    @Before fun setUp() {
        controller = InputController(editor, ui, { suggester.takeIf { engine != null } }, { engine }, { null }, user, sched, { now })
        controller.startInput(field, 0, 0)
        sched.settle()
    }

    private fun glide(word: String) {
        val p = Qwerty.clean(word)
        controller.onGlideEnd(p.xs, p.ys, p.n, Qwerty.geometry)
    }

    private fun engineLoads() {
        engine = matcher
        controller.onEngineReady()
    }

    private fun text() = editor.text.toString()

    @Test fun theGlideIsTypedWhenTheEngineArrives() {
        glide("hello")
        sched.settle()
        assertEquals("nothing can be typed yet", "", text())
        engineLoads()
        sched.settle()
        assertEquals("hello ", text())
    }

    @Test fun keysTypedWhileWaitingLandAfterTheWord() {
        glide("hello")
        sched.settle()
        controller.onText("x")
        controller.onText("y")
        controller.onSpace()
        assertEquals("the keys wait behind the word", "", text())
        engineLoads()
        sched.settle()
        assertEquals("hello xy ", text())
    }

    @Test fun aSecondGlideWhileWaitingIsTypedAfterTheFirst() {
        glide("hello")
        sched.settle()
        glide("world")
        sched.settle()
        engineLoads()
        sched.settle()
        assertEquals("hello world ", text())
    }

    @Test fun theEngineArrivingBetweenTheWorkersLookAndTheMainThreadIsNotMissed() {
        glide("hello")
        sched.runWorker() // the worker found no engine; the main thread has not heard yet
        engineLoads()     // and the ready call is already past
        sched.settle()
        assertEquals("hello ", text())
    }

    @Test fun anEngineThatNeverArrivesDropsTheGlideAndLetsTheKeysThrough() {
        glide("hello")
        sched.settle()
        controller.onText("x")
        assertEquals("", text())
        sched.runDelayed() // the timeout
        sched.settle()
        assertEquals("x", text())
        engineLoads()
        sched.settle()
        assertEquals("the dropped glide is not typed late, after the keys", "x", text())
    }

    @Test fun aNewFieldForgetsTheGlideThatWasWaiting() {
        glide("hello")
        sched.settle()
        controller.startInput(field, 0, 0)
        engineLoads()
        sched.settle()
        assertEquals("", text())
    }

    @Test fun theSameFieldRestartingKeepsTheGlideThatWasWaiting() {
        glide("hello")
        sched.settle()
        controller.startInput(field, 0, 0, restarting = true)
        engineLoads()
        sched.settle()
        assertEquals("hello ", text())
    }

    @Test fun withTheEngineLoadedAGlideIsTypedAtOnce() {
        engineLoads()
        sched.settle()
        glide("hello")
        sched.settle()
        assertEquals("hello ", text())
    }
}
