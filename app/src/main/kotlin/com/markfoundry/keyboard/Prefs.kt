package com.markfoundry.keyboard

import android.content.Context
import android.content.SharedPreferences

val HEIGHT_NAMES = listOf("Shortest", "Shorter", "Default", "Taller", "Tallest")
val HEIGHT_SCALES = floatArrayOf(0.86f, 0.93f, 1f, 1.08f, 1.16f)
const val DEFAULT_HEIGHT = 2

/** The few switches the user controls. Read when a field opens, so changes apply the next time you start typing. */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("keyboard_prefs", Context.MODE_PRIVATE)

    var haptics: Boolean
        get() = sp.getBoolean(HAPTICS, true)
        set(v) = sp.edit().putBoolean(HAPTICS, v).apply()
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

    /** The keyboard's colours: 0 follow the phone, 1 light, 2 dark. */
    var theme: Int
        get() = sp.getInt(THEME, 0)
        set(v) = sp.edit().putInt(THEME, v).apply()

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

    /** Set by the settings screen; the keyboard service clears its learned words next time it opens a field. */
    var clearWordsRequested: Boolean
        get() = sp.getBoolean(CLEAR_WORDS, false)
        set(v) = sp.edit().putBoolean(CLEAR_WORDS, v).apply()

    /** Called on the main thread whenever a setting changes, so the open keyboard can follow the settings screen. */
    fun listen(l: SharedPreferences.OnSharedPreferenceChangeListener) = sp.registerOnSharedPreferenceChangeListener(l)
    fun stopListening(l: SharedPreferences.OnSharedPreferenceChangeListener) = sp.unregisterOnSharedPreferenceChangeListener(l)

    private companion object {
        const val HAPTICS = "haptics"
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
        const val ONE_HANDED = "one_handed"
        const val THEME = "theme"
        const val HEIGHT = "height"
        const val HINGLISH = "hinglish"
        const val LANGUAGE = "language"
        const val REPLACEMENTS_VERSION = "replacements_version"
        const val CLEAR_WORDS = "clear_words"
        const val RECENT_EMOJI = "recent_emoji"
    }
}
