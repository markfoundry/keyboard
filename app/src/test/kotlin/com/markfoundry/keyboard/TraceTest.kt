package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.EmojiIndex
import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import com.markfoundry.keyboard.ime.FieldConfig
import com.markfoundry.keyboard.ime.InputController
import com.markfoundry.keyboard.ime.TextReplacements
import java.io.File
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The diagnostic log: silent until switched on, and its lines hold counts and feature names, never what was typed. */
class TraceTest {
    private companion object {
        val real: EmojiIndex = EmojiIndex.parse(File("src/main/assets/emoji/emoji.tsv").readLines().asSequence()) { true }
        val sourceRoot = File("src/main/kotlin")
    }

    private val lines = ArrayList<String>()
    private val editor = FakeEditor()
    private val ui = FakeUi()
    private val user = UserWords(null)
    private val suggester = Suggester(Assets.dict, Assets.whitelist, user, Assets.next)
    private val controller = InputController(
        editor, ui, { suggester }, { GlideMatcher(Assets.dict, Assets.next) }, { real }, user, SyncScheduler(), { 1_000L }, TextReplacements(null),
    )
    private val field = FieldConfig(suggest = true, learn = true, autoCap = false, autocorrect = true, doubleSpace = true, action = 0, emojiShortcode = true)

    @Before fun capture() {
        Trace.sink = { lines += it }
    }

    @After fun restore() {
        Trace.on = false
        Trace.sink = { android.util.Log.i(Trace.TAG, it) }
    }

    private fun open(config: FieldConfig = field) {
        editor.text.setLength(0); editor.cursor = 0
        controller.startInput(config, 0, 0)
    }

    private fun type(s: String) {
        for (ch in s) {
            if (ch == ' ') controller.onSpace() else controller.onText(ch.toString())
            controller.onUpdateSelection(editor.cursor, editor.cursor)
        }
    }

    @Test fun nothingIsWrittenWhileItIsOff() {
        Trace.on = false
        open()
        type("hello :lol:")
        controller.onReturn()
        assertTrue(lines.isEmpty())
    }

    @Test fun switchedOnItWritesFeatureLinesButNeverWhatWasTyped() {
        Trace.on = true
        open()
        type("hello wor :lol")
        controller.onSuggestion(1)
        type(":fire:")
        type("zebra")
        assertTrue("shortcode lines: $lines", lines.any { it.startsWith("shortcode offered") })
        assertTrue(lines.any { it.startsWith("shortcode tap") })
        assertTrue(lines.any { it.startsWith("shortcode closing colon") })
        val typed = listOf("hello", "wor", "lol", "fire", "zebra", "😂", "🔥")
        for (line in lines) for (t in typed) assertTrue("'$t' in log line: $line", t !in line)
    }

    @Test fun theSendKeyAndAnEmptiedFieldAreWritten() {
        Trace.on = true
        open(field.copy(action = 4))
        type("hi")
        controller.onReturn()
        assertTrue(lines.toString(), lines.any { it == "letters again: action key 4" })
        lines.clear()
        open()
        type("hi")
        editor.text.setLength(0); editor.cursor = 0
        controller.onUpdateSelection(0, 0)
        assertTrue(lines.toString(), lines.any { it.startsWith("app-clear check source=update") && it.endsWith("cleared=true") })
        assertTrue(lines.any { it == "letters again: app emptied the field (update)" })
    }

    @Test fun aRestartThatKeepsItsTextIsWrittenAsNotCleared() {
        Trace.on = true
        open()
        type("hi")
        controller.startInput(field, 0, 0, restarting = true)
        assertTrue(lines.toString(), lines.any { it == "startInput restarting=true hadText=true sel=0,0 track=true" })
    }

    // ------------------------------------------------------------------ what the source may put in a line

    /** Every value a trace line may show: a count, a length, a position, a flag or the name of a page. Typed text is never one. */
    private val allowed = Regex(
        """.*\.(size|length)|chip != null|e != null|cleared|colon|end|hadText|i|id|prefs\.autofill|reason|restarting|selEnd|selStart|slot|""" +
            """source|start|trackWord|sensitive|imageType != null|code != null|age / 1000|d\.timestamp == dismissedClip|""" +
            """SystemClock\.elapsedRealtime\(\) - (builtAt|android\.os\.Process\.getStartElapsedRealtime\(\))|if \(page == Page\.NUMBERS\) "numbers" else "symbols"|config\.(action|autocorrect|emojiShortcode|emojiSuggest|glide|password|suggest)|""" +
            """info\.initialSel(Start|End)|Integer\.toHexString\(info\.(imeOptions|inputType)\)""",
    )

    private fun traceBlocks(): List<Pair<String, String>> = sourceRoot.walkTopDown().filter { it.extension == "kt" && it.name != "Trace.kt" }.flatMap { f ->
        val s = f.readText()
        Regex("""Trace\.event \{""").findAll(s).map { m ->
            var i = m.range.last + 1
            var depth = 1
            while (depth > 0 && i < s.length) {
                if (s[i] == '{') depth++ else if (s[i] == '}') depth--
                i++
            }
            f.name to s.substring(m.range.last + 1, i - 1)
        }
    }.toList()

    @Test fun everyValueInATraceLineIsACountAPositionOrAFlag() {
        val blocks = traceBlocks()
        assertTrue("found the trace calls", blocks.size >= 12)
        for ((file, block) in blocks) {
            for (m in Regex("""\$\{([^}]*)\}|\$(\w+)""").findAll(block)) {
                val expr = m.groupValues[1].ifEmpty { m.groupValues[2] }
                assertTrue("$file: '$expr' is not a count, position or flag: $block", allowed.matches(expr))
            }
        }
    }

    @Test fun theReasonsPassedToLettersAgainAreFixedPhrases() {
        val calls = sourceRoot.walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            Regex("""\blettersAgain\("([^"]*)"\)""").findAll(f.readText()).map { f.name to it.groupValues[1] }
        }.toList()
        assertTrue("found the calls", calls.size >= 4)
        for ((file, reason) in calls) {
            val rest = reason.replace("\${field.action}", "")
            assertTrue("$file: '$reason' interpolates something", '$' !in rest)
        }
    }
}
