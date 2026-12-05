package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.Languages
import com.markfoundry.keyboard.engine.LetterLayout
import com.markfoundry.keyboard.engine.Letters
import com.markfoundry.keyboard.engine.TypingCost
import com.markfoundry.keyboard.engine.UserWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which keys are neighbours comes from the layout being typed on, for typing costs and for glide alike. */
class KeyGeometryTest {
    private fun near(layout: LetterLayout, a: Char, b: Char) = TypingCost.of(layout).substitution(a, b) < TypingCost.SUBSTITUTION
    private fun far(layout: LetterLayout, a: Char, b: Char) = TypingCost.of(layout).substitution(a, b) == TypingCost.FAR_SUBSTITUTION

    /** The table the keyboard used while QWERTY was written into it: every one of the 26 x 26 costs is unchanged. */
    @Test fun qwertyCostsAreExactlyWhatTheyWereWhenQwertyWasHardCoded() {
        val rows = arrayOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        val indent = floatArrayOf(0.5f, 1f, 2f)
        val x = FloatArray(26)
        val y = FloatArray(26)
        for ((r, row) in rows.withIndex()) for ((i, c) in row.withIndex()) { x[c - 'a'] = i + indent[r]; y[c - 'a'] = r.toFloat() }
        val costs = TypingCost.QWERTY
        for (a in 0 until 26) for (b in 0 until 26) {
            val dx = x[a] - x[b]
            val dy = y[a] - y[b]
            val d2 = dx * dx + dy * dy
            val old = when {
                a == b -> 0f
                d2 <= 2f -> TypingCost.PROXIMITY + TypingCost.DISTANCE_WEIGHT_LENGTH * d2
                ('a' + a) in "aeiou" && ('a' + b) in "aeiou" -> TypingCost.SUBSTITUTION
                else -> TypingCost.FAR_SUBSTITUTION
            }
            assertEquals("${'a' + a} for ${'a' + b}", old, costs.substitution('a' + a, 'a' + b), 0f)
            assertEquals(x[a], LetterLayout.QWERTY.x(a), 0f)
            assertEquals(y[a], LetterLayout.QWERTY.y(a), 0f)
        }
    }

    @Test fun layoutsThatAreQwertyUnderAnotherNameCostTheSame() {
        val scratch = TypingCost.Scratch()
        for (id in listOf("hi_Latn", "pt_BR", "it", "nl", "pl", "ro", "es")) {
            val costs = TypingCost.of(Languages.byId(id).layout)
            for ((typed, meant) in listOf("wprld" to "world", "teh" to "the", "helo" to "hello", "qzerty" to "qwerty")) {
                assertEquals("$id $typed", TypingCost.QWERTY.cost(typed, meant, scratch), costs.cost(typed, meant, scratch), 0f)
            }
        }
    }

    @Test fun onQwertzYAndZHaveSwappedPlaces() {
        val q = LetterLayout.QWERTY
        val z = LetterLayout.QWERTZ
        assertTrue(near(q, 'y', 't') && near(q, 'y', 'u') && near(q, 'z', 'x') && near(q, 'z', 'a'))
        assertTrue(near(z, 'z', 't') && near(z, 'z', 'u') && near(z, 'y', 'x') && near(z, 'y', 'a'))
        assertTrue(far(z, 'y', 't') && far(z, 'z', 'x'))
        assertTrue(far(q, 'z', 't') && far(q, 'y', 'x'))
        assertEquals("the same slip, the other key", TypingCost.QWERTY.substitution('y', 't'), TypingCost.of(z).substitution('z', 't'), 0f)
    }

    @Test fun onAzertyAQZWAndMAreElsewhere() {
        val f = LetterLayout.AZERTY
        // a and z lead the top row, q starts the middle row under them, w the bottom row.
        assertTrue(near(f, 'a', 'z') && near(f, 'z', 'e') && near(f, 'q', 'a') && near(f, 'q', 's') && near(f, 'w', 'x'))
        assertTrue(far(f, 'q', 'w') && far(f, 'z', 'x'))
        assertTrue(near(LetterLayout.QWERTY, 'q', 'w') && near(LetterLayout.QWERTY, 'z', 'x'))
        // m closes the middle row, beside l and under p.
        assertTrue(near(f, 'm', 'l') && near(f, 'm', 'p') && far(f, 'm', 'n'))
        assertTrue(near(LetterLayout.QWERTY, 'm', 'n'))
    }

    @Test fun turkishAndNordicLettersHaveNeighboursOfTheirOwn() {
        val tr = LetterLayout.TURKISH
        assertTrue(near(tr, 'ı', 'u') && near(tr, 'ı', 'o') && near(tr, 'ğ', 'p') && near(tr, 'ğ', 'ü') && near(tr, 'ş', 'l') && near(tr, 'ç', 'ö'))
        assertTrue("dotted i sits at the end of the middle row on Turkish Q", near(tr, 'i', 'ş') && far(tr, 'i', 'k'))
        val sv = LetterLayout.SWEDISH
        assertTrue(near(sv, 'å', 'p') && near(sv, 'ö', 'l') && near(sv, 'ä', 'ö') && near(sv, 'å', 'ä'))
        assertTrue("Danish and Norwegian swap their two", near(LetterLayout.DANISH, 'æ', 'l') && near(LetterLayout.NORWEGIAN, 'ø', 'l'))
        assertTrue(near(LetterLayout.SPANISH, 'ñ', 'l') && near(LetterLayout.SPANISH, 'ñ', 'p'))
    }

    @Test fun widerRowsMoveTheLettersTheySitAbove() {
        // Eleven keys across put a on the left edge, where q is: on QWERTY it is half a key in.
        assertEquals(0.5f, LetterLayout.SWEDISH.x(LetterLayout.SWEDISH.slot('a')), 0f)
        assertEquals(1f, LetterLayout.QWERTY.x(LetterLayout.QWERTY.slot('a')), 0f)
        assertEquals(11, LetterLayout.SWEDISH.units)
        assertEquals(12, LetterLayout.TURKISH.units)
        assertEquals(10, LetterLayout.AZERTY.units)
        assertTrue(near(LetterLayout.SWEDISH, 'z', 's') && far(LetterLayout.SWEDISH, 'z', 'a'))
    }

    @Test fun theSameLetterUnderAnotherAccentIsTheCheapestSlip() {
        for (layout in listOf(LetterLayout.QWERTY, LetterLayout.TURKISH, LetterLayout.SWEDISH, LetterLayout.AZERTY)) {
            val costs = TypingCost.of(layout)
            for ((typed, meant) in listOf('e' to 'é', 'i' to 'ı', 'a' to 'å', 's' to 'ş', 'o' to 'ö', 'c' to 'č', 'z' to 'ż', 'l' to 'ł')) {
                assertEquals("${layout.name} $typed for $meant", TypingCost.PROXIMITY, costs.substitution(typed, meant), 0f)
                assertEquals(TypingCost.PROXIMITY, costs.substitution(meant, typed), 0f)
            }
            assertEquals("another letter altogether", TypingCost.SUBSTITUTION, costs.substitution('k', 'é'), 0f)
        }
        assertEquals('e', Letters.fold('ě'))
        assertEquals('s', Letters.fold('ș'))
        assertEquals('i', Letters.fold('ı'))
        assertEquals('x', Letters.fold('x'))
    }

    @Test fun aWrongAccentDoesNotCountAsAWrongFirstLetter() {
        val s = TypingCost.Scratch()
        assertEquals(TypingCost.PROXIMITY, TypingCost.of(LetterLayout.QWERTZ).cost("uber", "über", s), 1e-6f)
        assertEquals(TypingCost.PROXIMITY, TypingCost.of(LetterLayout.TURKISH).cost("ısık", "ışık", s), 1e-6f)
    }

    // ------------------------------------------------------------------ glide

    @Test fun everyLayoutGivesGlideAKeyForEachOfItsLetters() {
        for (lang in Languages.all) {
            val g = Fixtures.geometry(lang)
            assertTrue(lang.id, g.valid)
            assertEquals(lang.layout.slotCount, g.cx.size)
            for (row in lang.layout.rows) for (c in row) if (c.isLetter()) assertTrue("${lang.id} $c", g.cx[lang.layout.slot(c)] > 0f)
        }
    }

    @Test fun theQwertyGlideKeysAreWhereTheyAlwaysWere() {
        // Ten keys on a 1080 px phone at density 3: the pitch and the half-key steps of the lower rows.
        val g = Fixtures.geometry(Languages.ENGLISH)
        val pitch = (1080f - 2 * 9f + 18f) / 10f
        assertEquals(26, g.cx.size)
        assertEquals(9f + pitch * 0.5f - 9f, g.cx['q' - 'a'], 0.01f)
        assertEquals(g.cx['q' - 'a'] + pitch * 0.5f, g.cx['a' - 'a'], 0.01f)
        assertEquals(g.cx['q' - 'a'] + pitch * 1.5f, g.cx['z' - 'a'], 0.01f)
        assertEquals(pitch - 18f, g.keyW, 0.01f)
    }

    @Test fun glideFollowsTheLayoutOfTheLanguage() {
        val words = Fixtures.wordList("zeit" to 200, "yeti" to 120, "tier" to 150, "weit" to 180)
        val matcher = GlideMatcher(words, null)
        val german = Fixtures.geometry(Languages.byId("de"))
        val p = Fixtures.path("zeit", german)
        assertEquals("zeit", matcher.match(p.xs, p.ys, p.n, german).first())
        // The very same finger path on QWERTY starts on y, where QWERTZ has z.
        val english = Fixtures.geometry(Languages.ENGLISH)
        assertFalse("zeit" == matcher.match(p.xs, p.ys, p.n, english).firstOrNull())
    }

    @Test fun glideReadsAccentedWordsThroughTheKeyTheyAreHeldOn() {
        val words = Fixtures.wordList("über" to 200, "café" to 180, "ecke" to 150, "ähnlich" to 120)
        val matcher = GlideMatcher(words, null, accents = true)
        val g = Fixtures.geometry(Languages.byId("de"))
        for (w in listOf("über", "café", "ähnlich")) {
            val p = Fixtures.path(w, g)
            assertEquals(w, matcher.match(p.xs, p.ys, p.n, g).first())
        }
    }

    @Test fun glideUsesALettersOwnKeyWhereTheLayoutHasOne() {
        val words = Fixtures.wordList("för" to 200, "får" to 190, "far" to 180, "röd" to 150, "ışık" to 150, "çünkü" to 160)
        val matcher = GlideMatcher(words, null, accents = true)
        val sv = Fixtures.geometry(Languages.byId("sv"))
        for (w in listOf("för", "får", "far", "röd")) {
            val p = Fixtures.path(w, sv)
            assertEquals(w, matcher.match(p.xs, p.ys, p.n, sv).first())
        }
        val tr = Fixtures.geometry(Languages.byId("tr"))
        for (w in listOf("ışık", "çünkü")) {
            val p = Fixtures.path(w, tr)
            assertEquals(w, matcher.match(p.xs, p.ys, p.n, tr).first())
        }
    }

    /** English has accented twins of plain words ("fiancé", "cliché"); gliding the plain letters gives the plain word, as it always did. */
    @Test fun englishGlideNeverSwapsAWordForItsAccentedTwin() {
        val dict = Assets.dict
        val matcher = GlideMatcher(dict, Assets.next)
        val plain = listOf("cliche", "fiance", "fete", "creme", "risque", "protege", "emigre", "cote", "rene", "jose", "resume", "cafe")
        assertTrue("the real list holds accented twins", listOf("fiancé", "cliché", "café").all { dict.indexOf(it) >= 0 })
        for (w in plain.filter { dict.indexOf(it) >= 0 }) {
            val p = Qwerty.clean(w)
            val r = matcher.match(p.xs, p.ys, p.n, Qwerty.geometry)
            // As before languages: "fiancee" shares the path of "fiance" (a doubled letter is one stop), "core" beats the rare "cote".
            if (w !in setOf("fiance", "cote")) assertEquals(w, r.first().lowercase())
            if (w != "cote") assertTrue("$w is not among $r", r.any { it.lowercase() == w })
            assertTrue("$w offered $r", r.all { word -> word.all { it.code < 0x80 } })
        }
        // No word with a letter beyond a-z is ever a glide candidate in English, whatever the path.
        for (w in listOf("naive", "debut", "premiere", "divorcee", "attaches")) {
            val p = Qwerty.clean(w)
            assertTrue(matcher.match(p.xs, p.ys, p.n, Qwerty.geometry, limit = 8).all { word -> word.all { it.code < 0x80 } })
        }
    }

    @Test fun withoutTheAccentFlagAnAccentedWordIsNoCandidate() {
        val words = Fixtures.wordList("über" to 200, "uber" to 100)
        val g = Fixtures.geometry(Languages.byId("de"))
        val p = Fixtures.path("über", g)
        assertEquals(listOf("uber"), GlideMatcher(words, null).match(p.xs, p.ys, p.n, g))
        assertEquals("über", GlideMatcher(words, null, accents = true).match(p.xs, p.ys, p.n, g).first())
    }

    @Test fun learnedWordsWithAccentsCanBeGlided() {
        val user = UserWords(null).apply { learn("grüße", 2) }
        val matcher = GlideMatcher(Fixtures.wordList("gras" to 100), null, user, accents = true)
        val g = Fixtures.geometry(Languages.byId("de"))
        val p = Fixtures.path("grüße", g)
        assertEquals("grüße", matcher.match(p.xs, p.ys, p.n, g).first())
    }
}
