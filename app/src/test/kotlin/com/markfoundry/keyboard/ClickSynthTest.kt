package com.markfoundry.keyboard

import com.markfoundry.keyboard.ui.ClickSynth
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClickSynthTest {
    @Test fun eachClickIsShortLoudEnoughAndDies() {
        for (kind in 0..2) {
            val s = ClickSynth.pcm(kind)
            val ms = s.size * 1000.0 / ClickSynth.RATE
            assertTrue("kind $kind lasts $ms ms", ms in 25.0..60.0)
            val peak = s.maxOf { abs(it.toInt()) }
            assertTrue("kind $kind peak $peak", peak in 15_000..25_000)
            assertTrue("starts quietly", abs(s.first().toInt()) < 2_000)
            assertEquals("ends silent", 0, s.last().toInt())
            // Most of the energy is in the first third: a tick, not a ring.
            val head = s.take(s.size / 3).sumOf { it.toDouble() * it }
            val all = s.sumOf { it.toDouble() * it }
            assertTrue("kind $kind energy ${head / all}", head / all > 0.9)
        }
    }

    @Test fun wavHeaderDescribesTheSamples() {
        val s = ClickSynth.pcm(ClickSynth.LETTER)
        val w = ClickSynth.wav(s)
        assertEquals(44 + s.size * 2, w.size)
        assertEquals("RIFF", String(w, 0, 4))
        assertEquals("WAVE", String(w, 8, 4))
        assertEquals("data", String(w, 36, 4))
    }

    @Test fun thePitchesDiffer() {
        val a = ClickSynth.pcm(0).toList()
        val b = ClickSynth.pcm(1).toList()
        val c = ClickSynth.pcm(2).toList()
        assertTrue(a != b && b != c && a != c)
    }
}
