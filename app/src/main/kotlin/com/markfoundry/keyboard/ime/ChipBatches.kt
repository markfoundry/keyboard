package com.markfoundry.keyboard.ime

/**
 * Autofill chips are made one by one, in the autofill service's own time, and a newer answer or a new field can overtake an
 * older one. This keeps the chips of the newest answer and hands them over only once all of that answer's have arrived, in
 * the order the service gave them, so a late chip of a field already left never reaches the bar. Main thread only.
 */
class ChipBatches<T : Any> {
    private var current = 0
    private var chips = MutableList<T?>(0) { null }
    private var arrived = BooleanArray(0)
    private var missing = 0

    /** A new answer of [size] chips: whatever is still arriving for an earlier one is ignored from now on. Returns its id. */
    fun start(size: Int): Int {
        current++
        chips = MutableList(size) { null }
        arrived = BooleanArray(size)
        missing = size
        return current
    }

    /** Gives up on the answer in flight, if any. */
    fun cancel() {
        current++
        missing = 0
    }

    /**
     * Chip number [index] of answer [batch] is made ([chip] is null when it could not be). Returns all of the answer's chips,
     * those that could not be made left out, when this was the last one to arrive; null while others are missing, and for an
     * answer that has been overtaken.
     */
    fun arrive(batch: Int, index: Int, chip: T?): List<T>? {
        if (batch != current || index !in arrived.indices || arrived[index]) return null
        arrived[index] = true
        chips[index] = chip
        if (--missing > 0) return null
        return chips.filterNotNull()
    }

    /** The answer [batch] is taking too long: it is given up unless it is done or overtaken. True when it was given up. */
    fun expire(batch: Int): Boolean {
        if (batch != current || missing == 0) return false
        cancel()
        return true
    }
}
