package com.markfoundry.keyboard

import com.markfoundry.keyboard.SetupSteps.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupStepsTest {
    private fun state(enabled: Boolean, selected: Boolean, typed: Boolean) = SetupSteps.state(enabled, selected, typed)

    @Test fun theNextStepIsTheFirstOneNotDone() {
        assertEquals(Step.ENABLE, state(false, false, false).current)
        assertEquals(Step.CHOOSE, state(true, false, false).current)
        assertEquals(Step.TRY, state(true, true, false).current)
        assertNull(state(true, true, true).current)
    }

    @Test fun readyNeedsAllThreeIncludingTheTypedOnceFlag() {
        assertTrue(state(true, true, true).ready)
        assertFalse(state(true, true, false).ready) // set up but never typed: the Try it step is still there
        // The flag stays after the user moves to another keyboard, and then the Choose step comes back.
        assertEquals(Step.CHOOSE, state(true, false, true).current)
        // A selected keyboard that is not turned on is not a state the phone has; it must not count as chosen.
        assertFalse(state(false, true, true).done(Step.CHOOSE))
    }

    @Test fun anAlreadySetUpPhoneSkipsTheStepsOnlyTheFirstTimeSettingsLooks() {
        assertEquals(true, SetupSteps.firstLook(known = false, enabled = true, selected = true))
        assertEquals(false, SetupSteps.firstLook(known = false, enabled = false, selected = false))
        assertEquals(false, SetupSteps.firstLook(known = false, enabled = true, selected = false))
        // A new install that is now turned on and chosen was seen before, so its Try it step is not skipped.
        assertNull(SetupSteps.firstLook(known = true, enabled = true, selected = true))
    }

    @Test fun onlyTextAddedByTheSelectedKeyboardInTheFocusedFieldCountsAsTyping() {
        assertTrue(SetupSteps.countsAsTyped(typedAlready = false, selected = true, focused = true, added = 1))
        assertFalse(SetupSteps.countsAsTyped(false, selected = false, focused = true, added = 1)) // another keyboard
        assertFalse(SetupSteps.countsAsTyped(false, selected = true, focused = false, added = 5)) // restored, not typed
        assertFalse(SetupSteps.countsAsTyped(false, selected = true, focused = true, added = 0)) // a delete
        assertFalse(SetupSteps.countsAsTyped(true, selected = true, focused = true, added = 1))
    }

    @Test fun eachRowSaysItsPlaceAndStateToAScreenReader() {
        val s = state(true, false, false)
        assertEquals("Step 1 of 3. Turn on the keyboard. Done.", SetupSteps.describe(Step.ENABLE, s))
        assertEquals("Step 2 of 3. Choose it. Next. ${Step.CHOOSE.body}", SetupSteps.describe(Step.CHOOSE, s))
        assertEquals("Step 3 of 3. Try it. Not done yet.", SetupSteps.describe(Step.TRY, s))
    }
}
