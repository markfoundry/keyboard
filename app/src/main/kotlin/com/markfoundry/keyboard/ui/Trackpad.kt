package com.markfoundry.keyboard.ui

/**
 * The space bar trackpad: finger travel in, cursor steps (characters) and lines out. Lines take more travel than
 * characters, and a step on one axis wears down what has built up on the other, so the slow drift of a sideways sweep
 * never jumps a line (and the reverse). Plain numbers in pixels, no allocation per move.
 */
class Trackpad(private val stepX: Float, private val stepY: Float) {
    private var accX = 0f
    private var accY = 0f

    /** Characters to move after the last [move]: negative is left. */
    var steps = 0
        private set

    /** Lines to move after the last [move]: negative is up. */
    var lines = 0
        private set

    fun reset() {
        accX = 0f; accY = 0f; steps = 0; lines = 0
    }

    fun move(dx: Float, dy: Float) {
        accX += dx
        accY += dy
        steps = (accX / stepX).toInt()
        lines = (accY / stepY).toInt()
        if (steps != 0) { accX -= steps * stepX; if (lines == 0) accY *= DAMP }
        if (lines != 0) { accY -= lines * stepY; if (steps == 0) accX *= DAMP }
    }

    private companion object {
        const val DAMP = 0.3f
    }
}
