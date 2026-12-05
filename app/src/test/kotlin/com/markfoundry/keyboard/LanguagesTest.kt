package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.Languages
import com.markfoundry.keyboard.engine.Quotes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The registry of languages, which of them a keyboard starts with, and how the globe goes through them. */
class LanguagesTest {
    private val all = Languages.all
    private val shippedToday = Languages.available(setOf("en_US.bin", "en_US.next.bin", "hi_Latn.bin", "hi_Latn.next.bin"))

    @Test fun everyPlannedLanguageIsRegisteredUnderItsDataName() {
        assertEquals(
            listOf("en_US", "hi_Latn", "es", "fr", "de", "pt_BR", "it", "nl", "tr", "pl", "sv", "ro", "cs", "da", "nb", "fi"),
            all.map { it.id },
        )
        assertEquals(all.size, all.map { it.label }.toSet().size)
        for ((id, label) in listOf("es" to "Español", "fr" to "Français", "de" to "Deutsch", "tr" to "Türkçe", "cs" to "Čeština", "nb" to "Norsk Bokmål")) {
            assertEquals(label, Languages.byId(id).label)
        }
    }

    @Test fun theSavedIdsOfEnglishAndHinglishAreUnchanged() {
        assertEquals("en_US", Languages.ENGLISH.id)
        assertEquals("hi_Latn", Languages.HINGLISH.id)
        assertEquals("English", Languages.ENGLISH.label)
        assertEquals("Hinglish", Languages.HINGLISH.label)
    }

    @Test fun anUnknownIdIsEnglishOrNothing() {
        assertSame(Languages.ENGLISH, Languages.byId("xx"))
        assertSame(Languages.ENGLISH, Languages.byId(null))
        assertNull(Languages.find("xx"))
    }

    @Test fun everyLanguageBringsThreePaddingWordsExceptEnglish() {
        assertNull(Languages.ENGLISH.padding)
        for (lang in all) if (lang !== Languages.ENGLISH) assertEquals(lang.id, 3, lang.padding!!.size)
    }

    @Test fun onlyHinglishMixesEnglishInAndSharesItsLearnedWords() {
        assertEquals(listOf("hi_Latn"), all.filter { it.mixesEnglish }.map { it.id })
        assertEquals(listOf("en_US", "hi_Latn"), all.filter { it.english }.map { it.id })
        assertEquals("en_US", Languages.HINGLISH.wordsId)
        for (lang in all) if (!lang.mixesEnglish) assertEquals(lang.id, lang.wordsId)
    }

    @Test fun frenchAndItalianElideAndNoOtherLanguageDoes() {
        assertEquals(listOf("fr", "it"), all.filter { it.elisions.isNotEmpty() }.map { it.id })
        assertTrue(Languages.byId("fr").elisions.containsAll(listOf("l", "d", "j", "c", "qu")))
        assertTrue(Languages.byId("it").elisions.containsAll(listOf("l", "un", "dell")))
    }

    @Test fun quotesAreCurlyOnlyWhereTheRuleIsKnownToBeRight() {
        assertEquals(Quotes.CURLY, Languages.ENGLISH.quotes)
        assertEquals(Quotes.CURLY, Languages.HINGLISH.quotes)
        assertEquals(Quotes.GERMAN, Languages.byId("de").quotes)
        assertEquals(Quotes.FRENCH, Languages.byId("fr").quotes)
        for (lang in all) if (lang.id !in setOf("en_US", "hi_Latn", "de", "fr")) assertEquals(lang.id, Quotes.STRAIGHT, lang.quotes)
    }

    @Test fun turkishCapitalsKeepTheirDots() {
        val tr = Languages.byId("tr")
        assertEquals("İ", tr.upper("i"))
        assertEquals("I", tr.upper("ı"))
        assertEquals("i", tr.lower("İ"))
        assertEquals("ı", tr.lower("I"))
        assertEquals("İyi", tr.capitalise("iyi"))
        assertEquals("ışık", tr.lower("IŞIK"))
        // Everywhere else the usual capitals apply.
        assertEquals("I", Languages.ENGLISH.upper("i"))
        assertEquals("Über", Languages.byId("de").capitalise("über"))
        assertEquals("Élan", Languages.byId("fr").capitalise("élan"))
    }

    @Test fun aLanguageKnowsWhichAccentsItWritesOnEachLetter() {
        assertTrue(Languages.ENGLISH.accents.isEmpty())
        assertEquals("éèêë".toSet(), Languages.byId("fr").accents.getValue('e').toSet())
        assertEquals("ñ", Languages.byId("es").accents.getValue('n'))
        assertEquals("ı", Languages.byId("tr").accents.getValue('i').filter { it == 'ı' })
        assertEquals("åä".toSet(), Languages.byId("sv").accents.getValue('a').toSet())
    }

    // ------------------------------------------------------------------ which languages are offered

    @Test fun aLanguageIsOfferedOnlyWhenItsWordListWasShipped() {
        assertEquals(listOf("en_US", "hi_Latn"), shippedToday.map { it.id })
        val more = Languages.available(setOf("en_US.bin", "de.bin", "de.next.bin", "fr.next.bin", "zz.bin"))
        assertEquals("a next-word table alone is not a language, and neither is an unknown file", listOf("en_US", "de"), more.map { it.id })
        assertTrue(Languages.available(emptySet()).isEmpty())
    }

    @Test fun theEnabledListSkipsWhatIsMissingAndIsNeverEmpty() {
        assertEquals(listOf("hi_Latn", "en_US"), Languages.usable(listOf("hi_Latn", "de", "en_US", "hi_Latn", "??"), shippedToday))
        assertEquals(listOf("en_US"), Languages.usable(emptyList(), shippedToday))
        assertEquals(listOf("en_US"), Languages.usable(listOf("de"), shippedToday))
        assertEquals("nothing shipped at all still leaves English to ask for", listOf("en_US"), Languages.usable(listOf("de"), emptyList()))
        assertEquals(listOf("de"), Languages.usable(emptyList(), Languages.available(setOf("de.bin"))))
    }

    @Test fun theLastLanguageCannotBeSwitchedOff() {
        assertEquals(listOf("en_US", "de"), Languages.toggled(listOf("en_US"), "de", on = true))
        assertEquals(listOf("en_US", "de"), Languages.toggled(listOf("en_US", "de"), "de", on = true))
        assertEquals("English goes once another language is on", listOf("de"), Languages.toggled(listOf("en_US", "de"), "en_US", on = false))
        assertEquals("but never as the last one", listOf("en_US"), Languages.toggled(listOf("en_US"), "en_US", on = false))
        assertEquals(listOf("de"), Languages.toggled(listOf("de"), "de", on = false))
    }

    // ------------------------------------------------------------------ the globe

    @Test fun theGlobeGoesThroughTheEnabledLanguagesInOrderAndRound() {
        val on = listOf("en_US", "de", "fr")
        assertEquals("de", Languages.next(on, "en_US"))
        assertEquals("fr", Languages.next(on, "de"))
        assertEquals("en_US", Languages.next(on, "fr"))
        assertEquals("a language that was just switched off hands over to the first", "en_US", Languages.next(on, "it"))
        assertEquals("en_US", Languages.next(listOf("en_US"), "en_US"))
    }

    // ------------------------------------------------------------------ first run and migration

    private val everything = all

    @Test fun anInstallWithHinglishOnKeepsBothAndTheLanguageItWasTypingIn() {
        for (typing in listOf("hi_Latn", "en_US")) {
            val start = Languages.initial(existing = true, hinglish = true, typing = typing, "de", "DE", everything)
            assertEquals(listOf("en_US", "hi_Latn"), start.enabled)
            assertEquals(typing, start.current)
        }
        val neverSwitched = Languages.initial(existing = true, hinglish = true, typing = null, "en", "IN", shippedToday)
        assertEquals(listOf("en_US", "hi_Latn"), neverSwitched.enabled)
        assertEquals("en_US", neverSwitched.current)
    }

    @Test fun anInstallWithHinglishOffKeepsEnglishOnly() {
        // The old keyboard kept the last language even while the switch was off, and typed English.
        val start = Languages.initial(existing = true, hinglish = false, typing = "hi_Latn", "hi", "IN", everything)
        assertEquals(listOf("en_US"), start.enabled)
        assertEquals("en_US", start.current)
    }

    @Test fun anExistingInstallIsNotGivenThePhonesLanguage() {
        val start = Languages.initial(existing = true, hinglish = false, typing = null, "fr", "FR", everything)
        assertEquals(listOf("en_US"), start.enabled)
    }

    @Test fun aNewInstallStartsInThePhonesLanguageWithEnglishBesideIt() {
        val german = Languages.initial(existing = false, hinglish = true, typing = null, "de", "AT", everything)
        assertEquals(listOf("de", "en_US"), german.enabled)
        assertEquals("de", german.current)
        assertEquals(listOf("pt_BR", "en_US"), Languages.initial(false, true, null, "pt", "PT", everything).enabled)
        assertEquals(listOf("nb", "en_US"), Languages.initial(false, true, null, "no", "NO", everything).enabled)
        assertEquals("a language we do not have", listOf("en_US"), Languages.initial(false, true, null, "ja", "JP", everything).enabled)
    }

    /** German phone, German words not shipped yet: German is saved, English is typed, and German lights up with its data. */
    @Test fun thePhonesLanguageIsSavedEvenBeforeItsWordsAreShipped() {
        val start = Languages.initial(existing = false, hinglish = true, typing = null, "de", "DE", shippedToday)
        assertEquals(listOf("de", "en_US"), start.enabled)
        assertEquals("en_US", start.current)
        assertEquals(listOf("en_US"), Languages.usable(start.enabled, shippedToday))
        assertEquals("once the words arrive", listOf("de", "en_US"), Languages.usable(start.enabled, everything))
        // Switching things on and off in settings meanwhile does not lose it, and English cannot be switched off.
        assertEquals(listOf("de", "en_US"), Languages.toggledSaved(start.enabled, "en_US", on = false, shippedToday))
        assertEquals(listOf("de", "en_US", "hi_Latn"), Languages.toggledSaved(start.enabled, "hi_Latn", on = true, shippedToday))
        assertEquals(listOf("de", "hi_Latn"), Languages.toggledSaved(listOf("de", "en_US", "hi_Latn"), "en_US", on = false, shippedToday))
        assertEquals(listOf("en_US"), Languages.toggledSaved(listOf("de", "en_US"), "de", on = false, everything))
        assertEquals(listOf("de"), Languages.toggledSaved(listOf("de"), "de", on = false, everything))
    }

    @Test fun anInstallCountsAsExistingWhenItHasSettingsOrWasUpdated() {
        assertFalse("just installed, nothing saved", Languages.installedBefore(false, 1_000L, 1_000L))
        assertTrue("settings were saved", Languages.installedBefore(true, 1_000L, 1_000L))
        assertTrue("updated over an older version that never saved a setting", Languages.installedBefore(false, 1_000L, 2_000L))
    }

    @Test fun hinglishComesOnlyWithAPhoneSetToIndia() {
        val india = Languages.initial(existing = false, hinglish = true, typing = null, "en", "IN", everything)
        assertEquals(listOf("en_US", "hi_Latn"), india.enabled)
        assertEquals("en_US", india.current)
        assertFalse("hi_Latn" in Languages.initial(false, true, null, "en", "US", everything).enabled)
        assertEquals("Hindi is not a language of ours, India still brings Hinglish", listOf("en_US", "hi_Latn"), Languages.initial(false, true, null, "hi", "IN", everything).enabled)
    }
}
