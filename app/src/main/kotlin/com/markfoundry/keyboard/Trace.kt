package com.markfoundry.keyboard

import android.util.Log

/**
 * Short event lines for the phone's system log, written only while "Diagnostic Log" is on in Settings (off by default).
 * A line names the feature that acted and gives counts, lengths and positions: never a letter, a word, an emoji or the
 * app being typed in. Read them with `adb logcat -d -s KBEvents`.
 */
object Trace {
    const val TAG = "KBEvents"

    @Volatile var on = false

    /** Where lines go. Tests swap it to read them. */
    @Volatile var sink: (String) -> Unit = { Log.i(TAG, it) }

    /** [line] is only built while the log is on. */
    inline fun event(line: () -> String) {
        if (on) sink(line())
    }
}
