package com.markfoundry.keyboard

import com.markfoundry.keyboard.ime.ChipBatches
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Autofill chips arrive one by one and out of order, and a newer answer or a new field can overtake an older one. */
class ChipBatchesTest {
    private val batches = ChipBatches<String>()

    @Test fun anAnswerIsHandedOverOnlyWhenItsLastChipArrives() {
        val id = batches.start(3)
        assertNull(batches.arrive(id, 0, "a"))
        assertNull(batches.arrive(id, 2, "c"))
        assertEquals(listOf("a", "b", "c"), batches.arrive(id, 1, "b"))
    }

    @Test fun chipsComeOutInTheServicesOrderNoMatterWhenTheyArrived() {
        val id = batches.start(2)
        assertNull(batches.arrive(id, 1, "second"))
        assertEquals(listOf("first", "second"), batches.arrive(id, 0, "first"))
    }

    @Test fun aChipThatCouldNotBeMadeIsLeftOutAndTheRestStillShow() {
        val id = batches.start(2)
        assertNull(batches.arrive(id, 0, null))
        assertEquals(listOf("b"), batches.arrive(id, 1, "b"))
    }

    @Test fun anAnswerWhoseChipsAllFailGivesAnEmptyList() {
        val id = batches.start(1)
        assertEquals(emptyList<String>(), batches.arrive(id, 0, null))
    }

    @Test fun aLateChipOfAnOvertakenAnswerNeverReachesTheBar() {
        val old = batches.start(2)
        assertNull(batches.arrive(old, 0, "old-a"))
        val new = batches.start(1)
        assertNull(batches.arrive(old, 1, "old-b")) // the old answer would have been complete now
        assertEquals(listOf("new"), batches.arrive(new, 0, "new"))
    }

    @Test fun leavingAFieldGivesUpOnWhatIsStillBeingMade() {
        val id = batches.start(2)
        batches.arrive(id, 0, "a")
        batches.cancel()
        assertNull(batches.arrive(id, 1, "b"))
        assertFalse(batches.expire(id))
    }

    @Test fun aChipCountsOnceEvenIfTheServiceCallsBackTwice() {
        val id = batches.start(2)
        assertNull(batches.arrive(id, 0, "a"))
        assertNull(batches.arrive(id, 0, "a again"))
        assertEquals(listOf("a", "b"), batches.arrive(id, 1, "b"))
    }

    @Test fun anIndexOutsideTheAnswerIsIgnored() {
        val id = batches.start(1)
        assertNull(batches.arrive(id, 5, "x"))
        assertNull(batches.arrive(id, -1, "x"))
        assertEquals(listOf("a"), batches.arrive(id, 0, "a"))
    }

    @Test fun anAnswerTakingTooLongIsGivenUpButADoneOrOvertakenOneIsNot() {
        val slow = batches.start(2)
        batches.arrive(slow, 0, "a")
        assertTrue(batches.expire(slow))
        assertNull(batches.arrive(slow, 1, "b"))

        val done = batches.start(1)
        batches.arrive(done, 0, "a")
        assertFalse(batches.expire(done))

        val overtaken = batches.start(1)
        batches.start(1)
        assertFalse(batches.expire(overtaken))
    }

    @Test fun anAnswerWithNoChipsHasNothingToWaitFor() {
        val id = batches.start(0)
        assertFalse(batches.expire(id))
        assertNull(batches.arrive(id, 0, "x"))
    }
}
