package com.markfoundry.keyboard

import com.markfoundry.keyboard.ui.ClickFiles
import com.markfoundry.keyboard.ui.ClickSynth
import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test fun clickFilesAreWrittenOnceAndReused() {
        val dir = Files.createTempDirectory("clicks").toFile()
        try {
            val first = ClickFiles.ensure(File(dir, "clicks"))!!
            assertEquals(3, first.size)
            for ((kind, f) in first.withIndex()) assertArrayEquals(ClickSynth.wav(ClickSynth.pcm(kind)), f.readBytes())
            // Mark the files: a second call that rewrote them would reset the date.
            first.forEach { it.setLastModified(1_000_000L) }
            val again = ClickFiles.ensure(File(dir, "clicks"))!!
            again.forEach { assertEquals("${it.name} was rewritten", 1_000_000L, it.lastModified()) }
            // A damaged file is replaced, and no temporary file is left behind.
            first[1].writeBytes(ByteArray(10))
            val fixed = ClickFiles.ensure(File(dir, "clicks"))!!
            assertArrayEquals(ClickSynth.wav(ClickSynth.pcm(1)), fixed[1].readBytes())
            assertEquals(listOf("click0.wav", "click1.wav", "click2.wav"), File(dir, "clicks").list()!!.sorted())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun anUnwritablePlaceGivesNoFilesAndDoesNotThrow() {
        val dir = Files.createTempDirectory("clicks").toFile()
        try {
            val blocker = File(dir, "file").apply { writeText("x") }
            assertNull(ClickFiles.ensure(File(blocker, "clicks")))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun thePitchesDiffer() {
        val a = ClickSynth.pcm(0).toList()
        val b = ClickSynth.pcm(1).toList()
        val c = ClickSynth.pcm(2).toList()
        assertTrue(a != b && b != c && a != c)
    }
}
