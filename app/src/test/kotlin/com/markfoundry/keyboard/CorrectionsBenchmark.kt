package com.markfoundry.keyboard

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
    @Test fun report() {
        val dict = Assets.dict
        val s = Suggester(dict, Assets.whitelist, UserWords(null))
        val out = StringBuilder()
        val sample = CorrectionBench.sample()
        out.appendLine(CorrectionBench.score("sample", s, sample.filter { ' ' !in it.target }))
        val public = CorrectionBench.public(dict)
        if (public != null) {
            for ((source, cases) in public.groupBy { it.source }) out.appendLine(CorrectionBench.score(source, s, cases))
            out.appendLine(CorrectionBench.score("public", s, public))
        }
        val guard = CorrectionBench.guard()
        val oov = guard.filter { dict.indexOf(it.lowercase()) < 0 }
        val over = CorrectionBench.overCorrections(s, guard)
        out.appendLine("guard      n=${guard.size} (not in dictionary ${oov.size})  over-corrected=${over.size}" +
            "  (%.1f%% of all, %.1f%% of the out-of-dictionary ones)".format(100.0 * over.size / guard.size, 100.0 * over.size / oov.size))
        out.appendLine("  $over")
        val words = sample.map { it.typo } + (public?.map { it.typo } ?: emptyList()) + guard
        out.appendLine("latency    suggest() p99 = %.2f ms over 1-12 letter prefixes".format(CorrectionBench.latencyP99(s, words)))
        print(out)
        File("../tmp").takeIf { it.isDirectory }?.let { File(it, "corrections-report.txt").writeText(out.toString()) }
    }
}
