package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.DeleteIndex
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import org.junit.Test
import java.io.File

/**
 * Prints autocorrect quality on the committed sample and guard set, plus the public misspelling lists when they have
 * been downloaded into tmp/typos. The report also goes to tmp/corrections-report.txt. Measures only, asserts nothing:
 * the gates live in CorrectionsTest.
 */
class CorrectionsBenchmark {
    private val dict = Assets.dict

    @Test fun report() {
        val out = StringBuilder()
        val t0 = System.nanoTime()
        val s = Suggester(dict, Assets.whitelist, UserWords(null), Assets.next)
        out.appendLine("engine     first Suggester (index build, cold unless another test built it) %.0f ms".format((System.nanoTime() - t0) / 1e6))
        out.appendLine(indexFootprint())
        val sample = CorrectionBench.sample()
        out.appendLine(CorrectionBench.score("sample", s, sample.filter { ' ' !in it.target }))
        val runOns = sample.filter { ' ' in it.target }
        val splitHits = runOns.count { c -> s.suggest(c.typo).split?.let { "${it.first} ${it.second}" }.equals(c.target, ignoreCase = true) }
        out.appendLine("run-ons    n=${runOns.size}  split proposed correctly=$splitHits")
        val public = CorrectionBench.public(dict)
        if (public != null) {
            for ((source, cases) in public.groupBy { it.source }) out.appendLine(CorrectionBench.score(source, s, cases))
            out.appendLine(CorrectionBench.score("public", s, public))
            out.appendLine("  public typos given a split instead: ${public.count { s.suggest(it.typo).split != null }}")
        }
        val guard = CorrectionBench.guard()
        val oov = guard.filter { dict.indexOf(it.lowercase()) < 0 }
        val over = CorrectionBench.overCorrections(s, guard)
        out.appendLine("guard      n=${guard.size} (not in dictionary ${oov.size})  over-corrected=${over.size}" +
            "  (%.1f%% of all, %.1f%% of the out-of-dictionary ones)".format(100.0 * over.size / guard.size, 100.0 * over.size / oov.size))
        out.appendLine("  $over")
        out.appendLine("  capitalised at a sentence start: over-corrected=${CorrectionBench.overCorrections(s, guard, atStart = true).size}")
        for (held in listOf(false, true)) out.appendLine("  ${if (held) "held out" else "tuned on"}: " +
            CorrectionBench.score("", s, CorrectionBench.split(sample.filter { ' ' !in it.target }, held)) +
            "  guard over-corrected=${CorrectionBench.overCorrections(s, CorrectionBench.split(guard, held)).size}")
        val splits = guard.mapNotNull { w -> s.suggest(w).split?.let { "$w -> ${it.first} ${it.second}" } }
        out.appendLine("  splits proposed on guard words: ${splits.size} $splits")
        val words = sample.map { it.typo } + (public?.map { it.typo } ?: emptyList()) + guard
        out.appendLine("latency    suggest() p99 = %.2f ms over 1-12 letter prefixes".format(CorrectionBench.latencyP99(s, words)))
        print(out)
        File("../tmp").takeIf { it.isDirectory }?.let { File(it, "corrections-report.txt").writeText(out.toString()) }
    }

    /** Retained size of the delete index, heap growth while building it, and warm build times. */
    private fun indexFootprint(): String {
        val rt = Runtime.getRuntime()
        System.gc()
        val before = rt.totalMemory() - rt.freeMemory()
        val times = (1..5).map {
            val t0 = System.nanoTime()
            DeleteIndex.build(dict)
            (System.nanoTime() - t0) / 1e6
        }
        System.gc()
        val idx = DeleteIndex.build(dict)
        System.gc()
        val retained = rt.totalMemory() - rt.freeMemory() - before
        return "index      entries=%d arrays=%.1f MB measured retained=%.1f MB builds=%s ms".format(
            idx.entries, idx.bytes / 1e6, retained / 1e6, times.joinToString("/") { "%.0f".format(it) })
    }
}
