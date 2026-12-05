package com.markfoundry.keyboard.engine

import java.util.Locale

/** What a typed " or ' becomes when smart punctuation is on. */
enum class Quotes {
    /** “double” and ‘single’, and a curly apostrophe. */
    CURLY,
    /** „double“ and a curly apostrophe; a single quote that opens stays straight. */
    GERMAN,
    /** «double» and a curly apostrophe; a single quote that opens stays straight. */
    FRENCH,
    /**
     * Nothing is changed. Decided for the twelve languages whose quote rules are not simple enough to get right from
     * a single key (which mark opens, nesting, spacing): a straight quote is never wrong there, a guessed one can be.
     */
    STRAIGHT,
}

/**
 * A typing language. [id] is what is saved and also names the data: `dict/<id>.bin`, `dict/<id>.next.bin` and an
 * optional `dict/<id>.whitelist.tsv`. A language is offered only when its `.bin` is there.
 */
class LanguageSpec(
    val id: String,
    /** The language's name in the language itself, as shown on the space bar and in settings. */
    val label: String,
    val layout: LetterLayout,
    /** The phone language (ISO 639) this is switched on for on a new install. */
    val localeLanguage: String,
    /** Held on a key, before the alternates every language shares: key to its letters. */
    val alternates: Map<String, String> = emptyMap(),
    /** Three words for the suggestion bar when it has nothing better; null keeps the engine's English ones. */
    val padding: List<String>? = null,
    /** The word list already holds every English word (Hinglish), so English rules and data apply too. */
    val mixesEnglish: Boolean = false,
    /**
     * Lowercase words that lose their vowel before the next word and join it with an apostrophe ("l'homme",
     * "dell'anno"): what follows the apostrophe is then a word of its own.
     */
    val elisions: Set<String> = emptySet(),
    val quotes: Quotes = Quotes.STRAIGHT,
    /** Only where capitals differ from the usual ones (Turkish dotted and dotless i). */
    private val locale: Locale = Locale.ROOT,
) {
    /**
     * For each plain letter, the accented letters this language writes on it ("e" to "éèêë"): the ones with a key of
     * their own and the ones held on a key. Empty for a language without accents.
     */
    val accents: Map<Char, String> by lazy {
        val letters = (layout.rows.joinToString("") + alternates.values.joinToString("")).filter { it.isLetter() && Letters.fold(it) != it }
        letters.toSet().groupBy { Letters.fold(it) }.mapValues { it.value.joinToString("") }
    }

    /** English, or a language typed with English mixed in: contractions, "I", emoji names. */
    val english: Boolean get() = id == Languages.ENGLISH_ID || mixesEnglish

    /** Whose learned words this language reads and writes: Hinglish has always shared them with English. */
    val wordsId: String get() = if (mixesEnglish) Languages.ENGLISH_ID else id

    fun lower(s: String): String = s.lowercase(locale)
    fun upper(s: String): String = s.uppercase(locale)
    fun capitalise(s: String): String = if (s.isEmpty() || !s[0].isLowerCase()) s else upper(s.substring(0, 1)) + s.substring(1)

    override fun toString() = id
}

/** Every language the keyboard knows how to type. Which of them are offered depends on the data that was shipped. */
object Languages {
    const val ENGLISH_ID = "en_US"
    const val HINGLISH_ID = "hi_Latn"

    private val FRENCH_ELISIONS = setOf(
        "l", "d", "j", "m", "t", "s", "n", "c", "qu", "jusqu", "lorsqu", "puisqu", "quoiqu", "presqu", "quelqu",
    )
    private val ITALIAN_ELISIONS = setOf(
        "l", "un", "d", "c", "m", "t", "s", "v", "n", "dell", "all", "nell", "sull", "dall", "coll", "quell", "quest",
        "bell", "sant", "buon", "com", "dov", "anch", "tutt", "nient", "senz", "mezz", "pover", "grand", "cos", "quant",
    )

    val ENGLISH = LanguageSpec(ENGLISH_ID, "English", LetterLayout.QWERTY, "en", quotes = Quotes.CURLY)
    val HINGLISH = LanguageSpec(
        HINGLISH_ID, "Hinglish", LetterLayout.QWERTY, "", padding = listOf("hai", "main", "aap"), mixesEnglish = true,
        quotes = Quotes.CURLY,
    )

    /** In the order settings lists them. */
    val all: List<LanguageSpec> = listOf(
        ENGLISH,
        HINGLISH,
        LanguageSpec(
            "es", "Español", LetterLayout.SPANISH, "es",
            mapOf("a" to "á", "e" to "é", "i" to "í", "o" to "ó", "u" to "úü", "n" to "ñ"), listOf("de", "que", "no"),
        ),
        LanguageSpec(
            "fr", "Français", LetterLayout.AZERTY, "fr",
            mapOf("e" to "éèêë", "a" to "àâæ", "c" to "ç", "i" to "îï", "o" to "ôœ", "u" to "ùûü", "y" to "ÿ"),
            listOf("je", "de", "le"), elisions = FRENCH_ELISIONS, quotes = Quotes.FRENCH,
        ),
        LanguageSpec(
            "de", "Deutsch", LetterLayout.QWERTZ, "de", mapOf("a" to "ä", "o" to "ö", "u" to "ü", "s" to "ß"),
            listOf("ich", "das", "und"), quotes = Quotes.GERMAN,
        ),
        LanguageSpec(
            "pt_BR", "Português", LetterLayout.QWERTY, "pt",
            mapOf("a" to "ãáàâ", "o" to "õóô", "e" to "éê", "i" to "í", "u" to "ú", "c" to "ç"), listOf("que", "de", "não"),
        ),
        LanguageSpec(
            "it", "Italiano", LetterLayout.QWERTY, "it", mapOf("a" to "à", "e" to "èé", "i" to "ì", "o" to "ò", "u" to "ù"),
            listOf("di", "che", "non"), elisions = ITALIAN_ELISIONS,
        ),
        LanguageSpec(
            "nl", "Nederlands", LetterLayout.QWERTY, "nl", mapOf("e" to "ëé", "i" to "ï", "o" to "ó"), listOf("ik", "de", "het"),
        ),
        LanguageSpec(
            "tr", "Türkçe", LetterLayout.TURKISH, "tr", mapOf("a" to "â", "i" to "î", "u" to "û"), listOf("bir", "bu", "ve"),
            locale = Locale.forLanguageTag("tr"),
        ),
        LanguageSpec(
            "pl", "Polski", LetterLayout.QWERTY, "pl",
            mapOf("a" to "ą", "c" to "ć", "e" to "ę", "l" to "ł", "n" to "ń", "o" to "ó", "s" to "ś", "z" to "źż"),
            listOf("nie", "to", "się"),
        ),
        LanguageSpec("sv", "Svenska", LetterLayout.SWEDISH, "sv", mapOf("e" to "é"), listOf("jag", "det", "och")),
        LanguageSpec(
            "ro", "Română", LetterLayout.QWERTY, "ro", mapOf("a" to "ăâ", "i" to "î", "s" to "ș", "t" to "ț"),
            listOf("nu", "de", "să"),
        ),
        LanguageSpec(
            "cs", "Čeština", LetterLayout.QWERTZ, "cs",
            mapOf(
                "a" to "á", "c" to "č", "d" to "ď", "e" to "éě", "i" to "í", "n" to "ň", "o" to "ó", "r" to "ř", "s" to "š",
                "t" to "ť", "u" to "úů", "y" to "ý", "z" to "ž",
            ),
            listOf("to", "je", "se"),
        ),
        LanguageSpec("da", "Dansk", LetterLayout.DANISH, "da", mapOf("e" to "é"), listOf("jeg", "det", "og")),
        LanguageSpec("nb", "Norsk Bokmål", LetterLayout.NORWEGIAN, "nb", mapOf("e" to "é", "o" to "óò"), listOf("jeg", "det", "og")),
        LanguageSpec("fi", "Suomi", LetterLayout.SWEDISH, "fi", mapOf("s" to "š", "z" to "ž"), listOf("ja", "on", "ei")),
    )

    private val byId = all.associateBy { it.id }

    fun find(id: String?): LanguageSpec? = byId[id]

    fun byId(id: String?): LanguageSpec = byId[id] ?: ENGLISH

    /** The languages whose word list is among [files], the names in the dict folder. */
    fun available(files: Set<String>): List<LanguageSpec> = all.filter { "${it.id}.bin" in files }

    /**
     * [ids] as a list that can be used: only languages that are [available], each once, in the same order, and never
     * empty (English, or failing that whatever there is).
     */
    fun usable(ids: List<String>, available: List<LanguageSpec>): List<String> {
        val have = available.map { it.id }
        val out = ids.filter { it in have }.distinct()
        return out.ifEmpty { listOf(if (ENGLISH_ID in have || have.isEmpty()) ENGLISH_ID else have[0]) }
    }

    /** [enabled] with [id] switched on (at the end) or off. The last language left cannot be switched off. */
    fun toggled(enabled: List<String>, id: String, on: Boolean): List<String> = when {
        on -> if (id in enabled) enabled else enabled + id
        enabled.size > 1 -> enabled - id
        else -> enabled
    }

    /** The globe key: the language after [current] among [enabled], going round. */
    fun next(enabled: List<String>, current: String): String =
        if (enabled.isEmpty()) current else enabled[(enabled.indexOf(current) + 1) % enabled.size]

    /**
     * The languages a keyboard starts with, the one typed in first leading.
     *
     * An [existing] install had English and the Hinglish switch ([hinglish], on unless turned off) and was typing in
     * [typing]: it keeps exactly those. A new install gets the phone's language when it is one of ours, English, and
     * Hinglish too on a phone set to India. The phone's language is saved even when its word list is not [available]
     * yet: it is skipped wherever the list is used, and comes on by itself when an update brings the words.
     */
    fun initial(
        existing: Boolean, hinglish: Boolean, typing: String?, localeLanguage: String, localeCountry: String,
        available: List<LanguageSpec>,
    ): Initial {
        if (existing) {
            val enabled = usable(if (hinglish) listOf(ENGLISH_ID, HINGLISH_ID) else listOf(ENGLISH_ID), available)
            return Initial(enabled, typing?.takeIf { hinglish && it in enabled } ?: enabled[0])
        }
        // Norwegian phones say "nb" or the older "no".
        val language = if (localeLanguage == "no") "nb" else localeLanguage
        val local = all.firstOrNull { it.localeLanguage.isNotEmpty() && it.localeLanguage == language }?.id
        val wanted = listOfNotNull(local, ENGLISH_ID, HINGLISH_ID.takeIf { localeCountry.equals("IN", ignoreCase = true) }).distinct()
        return Initial(wanted, usable(wanted, available)[0])
    }

    /**
     * Whether the keyboard was in use before it had a list of languages: it has settings saved, or the app was
     * updated since it was installed (first and last install times differ).
     */
    fun installedBefore(hasSavedSettings: Boolean, firstInstallTime: Long, lastUpdateTime: Long): Boolean =
        hasSavedSettings || firstInstallTime != lastUpdateTime

    /**
     * The saved list [saved] (which may name languages without data yet) with [id] switched on or off. The last
     * language that can actually be typed stays on.
     */
    fun toggledSaved(saved: List<String>, id: String, on: Boolean, available: List<LanguageSpec>): List<String> {
        val usable = usable(saved, available)
        return when {
            on -> if (id in saved) saved else saved + id
            toggled(usable, id, false) == usable -> saved.ifEmpty { usable }
            else -> saved - id
        }
    }

    /** [enabled] is what to save, [current] the language to type in first. */
    class Initial(val enabled: List<String>, val current: String)
}
