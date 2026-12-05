package com.markfoundry.keyboard

import android.content.Context
import android.content.SharedPreferences
import com.markfoundry.keyboard.ui.Theme

val HEIGHT_NAMES = listOf("Shortest", "Shorter", "Default", "Taller", "Tallest")
val HEIGHT_SCALES = floatArrayOf(0.86f, 0.93f, 1f, 1.08f, 1.16f)
const val DEFAULT_HEIGHT = 2

/**
 * The switches and choices the user controls. The settings screen writes them; the open keyboard follows through
 * [listen], so a change applies at once, and a field that opens later reads the saved values.
 */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("keyboard_prefs", Context.MODE_PRIVATE)

    var haptics: Boolean
        get() = sp.getBoolean(HAPTICS, true)
        set(v) = sp.edit().putBoolean(HAPTICS, v).apply()
    /** How hard the buzz is: an index into [com.markfoundry.keyboard.ui.HapticLevels.NAMES]. */
    var hapticLevel: Int
        get() = sp.getInt(HAPTIC_LEVEL, com.markfoundry.keyboard.ui.HapticLevels.DEFAULT).coerceIn(0, com.markfoundry.keyboard.ui.HapticLevels.NAMES.size - 1)
        set(v) = sp.edit().putInt(HAPTIC_LEVEL, v).apply()
    var sound: Boolean
        get() = sp.getBoolean(SOUND, false)
        set(v) = sp.edit().putBoolean(SOUND, v).apply()
    var suggestions: Boolean
        get() = sp.getBoolean(SUGGESTIONS, true)
        set(v) = sp.edit().putBoolean(SUGGESTIONS, v).apply()
    var autocorrect: Boolean
        get() = sp.getBoolean(AUTOCORRECT, true)
        set(v) = sp.edit().putBoolean(AUTOCORRECT, v).apply()
    var autoCap: Boolean
        get() = sp.getBoolean(AUTOCAP, true)
        set(v) = sp.edit().putBoolean(AUTOCAP, v).apply()
    var doubleSpace: Boolean
        get() = sp.getBoolean(DOUBLE_SPACE, true)
        set(v) = sp.edit().putBoolean(DOUBLE_SPACE, v).apply()
    var smartPunct: Boolean
        get() = sp.getBoolean(SMART_PUNCT, true)
        set(v) = sp.edit().putBoolean(SMART_PUNCT, v).apply()
    /** Double-tapping shift locks capitals. */
    var capsLock: Boolean
        get() = sp.getBoolean(CAPS_LOCK, true)
        set(v) = sp.edit().putBoolean(CAPS_LOCK, v).apply()
    var glide: Boolean
        get() = sp.getBoolean(GLIDE, true)
        set(v) = sp.edit().putBoolean(GLIDE, v).apply()
    /** Delete right after a glided word removes all of it, not one letter. */
    var glideDeleteByWord: Boolean
        get() = sp.getBoolean(GLIDE_DELETE_WORD, true)
        set(v) = sp.edit().putBoolean(GLIDE_DELETE_WORD, v).apply()
    /** The bar offers an emoji for the word being typed. */
    var emojiSuggest: Boolean
        get() = sp.getBoolean(EMOJI_SUGGEST, true)
        set(v) = sp.edit().putBoolean(EMOJI_SUGGEST, v).apply()
    /** A copied text shows in the bar for a short while, ready to paste. */
    var clipboard: Boolean
        get() = sp.getBoolean(CLIPBOARD, true)
        set(v) = sp.edit().putBoolean(CLIPBOARD, v).apply()
    /** Copies are kept for an hour (in memory only) and listed under the emoji key, where they can be pinned. */
    var clipboardHistory: Boolean
        get() = sp.getBoolean(CLIPBOARD_HISTORY, true)
        set(v) = sp.edit().putBoolean(CLIPBOARD_HISTORY, v).apply()
    /** A microphone key that hands over to the phone's own voice typing. */
    var voice: Boolean
        get() = sp.getBoolean(VOICE, true)
        set(v) = sp.edit().putBoolean(VOICE, v).apply()
    /** The bubble above a pressed key. */
    var preview: Boolean
        get() = sp.getBoolean(PREVIEW, true)
        set(v) = sp.edit().putBoolean(PREVIEW, v).apply()

    /** Hinglish (Hindi in Roman letters) is offered as a second language on the globe key. */
    var hinglish: Boolean
        get() = sp.getBoolean(HINGLISH, true)
        set(v) = sp.edit().putBoolean(HINGLISH, v).apply()

    /** The language last typed in, a [com.markfoundry.keyboard.engine.Language] id. */
    var language: String
        get() = sp.getString(LANGUAGE, "") ?: ""
        set(v) = sp.edit().putString(LANGUAGE, v).apply()

    /**
     * Classic's colours: 0 follow the phone, 1 light, 2 dark. This is the one setting earlier versions had, so a phone that
     * updates keeps its look: the preset below is missing there and reads as Classic.
     */
    var theme: Int
        get() = sp.getInt(THEME, 0)
        set(v) = sp.edit().putInt(THEME, v).apply()

    /** The look: a [Theme.PRESET_NAMES] index. */
    var themePreset: Int
        get() = Theme.presetOf(sp.getInt(THEME_PRESET, Theme.CLASSIC))
        set(v) = sp.edit().putInt(THEME_PRESET, v).apply()

    /** The accent colour: a [Theme.ACCENT_NAMES] index, blue by default. */
    var accent: Int
        get() = Theme.accentOf(sp.getInt(ACCENT, 0))
        set(v) = sp.edit().putInt(ACCENT, v).apply()

    /**
     * Text has been typed on this keyboard in the settings screen's Try it field (or the phone was already set up when
     * this was added): the last step of the set-up card. See [SetupSteps.firstLook].
     */
    var typedOnce: Boolean
        get() = sp.getBoolean(TYPED_ONCE, false)
        set(v) = sp.edit().putBoolean(TYPED_ONCE, v).apply()

    /** Whether [typedOnce] was ever saved, which is how the settings screen knows it has looked at this phone before. */
    val typedOnceKnown: Boolean get() = sp.contains(TYPED_ONCE)

    /** Key height step, an index into [HEIGHT_NAMES]. */
    var height: Int
        get() = sp.getInt(HEIGHT, DEFAULT_HEIGHT).coerceIn(0, HEIGHT_NAMES.size - 1)
        set(v) = sp.edit().putInt(HEIGHT, v).apply()

    val heightScale: Float get() = HEIGHT_SCALES[height]

    /** One-handed typing: 0 off, 1 keys on the left, 2 on the right (see ui.Hand). */
    var oneHanded: Int
        get() = sp.getInt(ONE_HANDED, 0)
        set(v) = sp.edit().putInt(ONE_HANDED, v).apply()

    /** Recently used emoji, newest first, one per line. */
    var recentEmoji: String
        get() = sp.getString(RECENT_EMOJI, "") ?: ""
        set(v) = sp.edit().putString(RECENT_EMOJI, v).apply()

    /** Bumped by the settings screen whenever the text replacements change; the keyboard reloads them when it differs. */
    var replacementsVersion: Int
        get() = sp.getInt(REPLACEMENTS_VERSION, 0)
        set(v) = sp.edit().putInt(REPLACEMENTS_VERSION, v).apply()

    /**
     * Set to true by the settings screen once the user has confirmed; the keyboard service clears its learned words
     * when it sees the change and then sets it back to false. If the keyboard is not running, the request waits
     * until it starts.
     */
    var clearWordsRequested: Boolean
        get() = sp.getBoolean(CLEAR_WORDS, false)
        set(v) {
            // Listeners only hear about a value that changed, so a request made while an earlier one is still
            // waiting goes through false first.
            if (v && sp.getBoolean(CLEAR_WORDS, false)) sp.edit().putBoolean(CLEAR_WORDS, false).apply()
            sp.edit().putBoolean(CLEAR_WORDS, v).apply()
        }

    /** Like [clearWordsRequested], for the clipboard history and its pins: the settings screen deletes the pins file itself, the service empties its memory. */
    var clearClipboardRequested: Boolean
        get() = sp.getBoolean(CLEAR_CLIPBOARD, false)
        set(v) {
            if (v && sp.getBoolean(CLEAR_CLIPBOARD, false)) sp.edit().putBoolean(CLEAR_CLIPBOARD, false).apply()
            sp.edit().putBoolean(CLEAR_CLIPBOARD, v).apply()
        }

    /** Called on the main thread whenever a setting changes, so the open keyboard can follow the settings screen. */
    fun listen(l: SharedPreferences.OnSharedPreferenceChangeListener) = sp.registerOnSharedPreferenceChangeListener(l)
    fun stopListening(l: SharedPreferences.OnSharedPreferenceChangeListener) = sp.unregisterOnSharedPreferenceChangeListener(l)

    private companion object {
        const val HAPTICS = "haptics"
        const val HAPTIC_LEVEL = "haptic_level"
        const val SOUND = "sound"
        const val SUGGESTIONS = "suggestions"
        const val AUTOCORRECT = "autocorrect"
        const val AUTOCAP = "autocap"
        const val DOUBLE_SPACE = "double_space"
        const val SMART_PUNCT = "smart_punct"
        const val CAPS_LOCK = "caps_lock"
        const val GLIDE = "glide"
        const val GLIDE_DELETE_WORD = "glide_delete_word"
        const val PREVIEW = "preview"
        const val EMOJI_SUGGEST = "emoji_suggest"
        const val CLIPBOARD = "clipboard"
        const val CLIPBOARD_HISTORY = "clipboard_history"
        const val CLEAR_CLIPBOARD = "clear_clipboard"
        const val VOICE = "voice"
        const val ONE_HANDED = "one_handed"
        const val THEME = "theme"
        const val THEME_PRESET = "theme_preset"
        const val ACCENT = "accent"
        const val HEIGHT = "height"
        const val TYPED_ONCE = "typed_once"
        const val HINGLISH = "hinglish"
        const val LANGUAGE = "language"
        const val REPLACEMENTS_VERSION = "replacements_version"
        const val CLEAR_WORDS = "clear_words"
        const val RECENT_EMOJI = "recent_emoji"
    }
}
