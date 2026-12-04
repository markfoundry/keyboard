package com.markfoundry.keyboard.ime

import android.content.pm.ApplicationInfo
import android.graphics.Paint
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import com.markfoundry.keyboard.Prefs
import com.markfoundry.keyboard.engine.Dictionary
import com.markfoundry.keyboard.engine.EmojiIndex
import com.markfoundry.keyboard.engine.GlideGeometry
import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.NextWords
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import com.markfoundry.keyboard.ui.KeyboardView
import com.markfoundry.keyboard.ui.Page
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/** The Android side: connects the view and the controller to whichever text field is being typed into. */
class KeyboardService : InputMethodService() {
    private lateinit var prefs: Prefs
    private lateinit var user: UserWords
    private lateinit var controller: InputController
    private val editor = IcEditor()
    private var view: KeyboardView? = null
    @Volatile private var suggester: Suggester? = null
    @Volatile private var glide: GlideMatcher? = null
    @Volatile private var emojiIndex: EmojiIndex? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "keyboard-worker").apply { isDaemon = true } }
    private val debuggable by lazy { (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 }

    private val scheduler = object : Scheduler {
        override fun background(block: () -> Unit) {
            try { worker.execute(block) } catch (_: RejectedExecutionException) { /* service is shutting down */ }
        }
        override fun main(block: () -> Unit) { mainHandler.post(block) }
        override fun mainDelayed(delayMs: Long, block: () -> Unit) { mainHandler.postDelayed(block, delayMs) }
    }

    private val ui = object : KeyboardUi {
        override fun setShift(state: Int) { view?.setShift(state) }
        override fun setSuggestions(left: String?, center: String?, right: String?, boldCenter: Boolean) {
            view?.setSuggestions(left, center, right, boldCenter)
        }
        override fun setEmojiSearch(active: Boolean, query: String, results: List<String>) {
            view?.setEmojiSearch(active, query, results)
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        user = UserWords(File(filesDir, USER_WORDS_FILE))
        controller = InputController(editor, ui, { suggester }, { glide }, { emojiIndex }, user, scheduler)
        scheduler.background { loadEngine() }
    }

    private fun loadEngine() {
        val dict = assets.open("dict/en_US.bin").use { Dictionary.load(it) }
        val whitelist = assets.open("dict/en_US.whitelist.tsv").bufferedReader().useLines { lines ->
            lines.map { it.split('\t') }.filter { it.size == 2 }.associate { it[0] to it[1] }
        }
        user.load()
        val next = try { assets.open("dict/en_US.next.bin").use { NextWords.load(it, dict.crc) } } catch (e: Exception) { null }
        if (next == null) Log.w(TAG, "loadEngine: next-word table missing or built for another dictionary")
        suggester = Suggester(dict, whitelist, user, next)
        glide = GlideMatcher(dict, next)
        scheduler.main { controller.onEngineReady() }
        loadEmoji()
    }

    /** Emoji the phone's font cannot draw (newer than its Android version) are left out. */
    private fun loadEmoji() {
        try {
            val paint = Paint()
            val index = assets.open("emoji/emoji.tsv").bufferedReader().useLines { lines ->
                EmojiIndex.parse(lines) { paint.hasGlyph(it) }
            }
            emojiIndex = index
            scheduler.main { view?.setEmojiData(index, recentEmoji()) }
        } catch (e: Exception) {
            Log.w(TAG, "loadEmoji: ${e.message}")
        }
    }

    private fun recentEmoji(): List<String> = prefs.recentEmoji.split('\n').filter { it.isNotEmpty() }

    private fun remember(emoji: String) {
        val list = (listOf(emoji) + recentEmoji().filter { it != emoji }).take(MAX_RECENTS)
        prefs.recentEmoji = list.joinToString("\n")
        view?.setRecents(list)
    }

    override fun onCreateInputView(): View {
        val v = KeyboardView(this)
        v.debug = debuggable
        v.callbacks = object : KeyboardView.Callbacks {
            override fun onText(text: String) = controller.onText(text)
            override fun onSpace() = controller.onSpace()
            override fun onReturn() = controller.onReturn()
            override fun onShift() = controller.onShift()
            override fun onDelete(byWord: Boolean) = controller.onDelete(byWord)
            override fun onCursorMove(steps: Int) = controller.onCursorMove(steps)
            override fun onSuggestion(slot: Int) = controller.onSuggestion(slot)
            override fun onEmoji(text: String) { controller.onEmoji(text); remember(text) }
            override fun onEmojiSearch(active: Boolean) = controller.onEmojiSearch(active)
            override fun onEmojiResult(index: Int) { controller.onEmojiResult(index)?.let { remember(it) } }
            override fun onGlideProgress(xs: FloatArray, ys: FloatArray, n: Int, geo: GlideGeometry) = controller.onGlideProgress(xs, ys, n, geo)
            override fun onGlideEnd(xs: FloatArray, ys: FloatArray, n: Int, geo: GlideGeometry) = controller.onGlideEnd(xs, ys, n, geo)
            override fun onGlideCancel() = controller.onGlideCancel()
            override fun onGlobe() {
                if (!switchToNextInputMethod(false)) showPicker()
            }
            override fun onGlobeLong() = showPicker()
        }
        emojiIndex?.let { v.setEmojiData(it, recentEmoji()) }
        view = v
        return v
    }

    private fun showPicker() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (prefs.clearWordsRequested) { user.clear(); prefs.clearWordsRequested = false }
        val config = fieldConfig(info)
        editor.inputType = info.inputType
        // The controller goes first: it drops a stale emoji search on a new field, and the view then resets its own page.
        controller.startInput(config, info.initialSelStart, info.initialSelEnd, restarting)
        view?.let { v ->
            v.hapticsOn = prefs.haptics
            v.soundOn = prefs.sound
            v.refreshTheme()
            v.setKeyConfig(emoji = true, globe = shouldOfferSwitchingToNextInputMethod())
            // Apps restart input all the time. Only a genuinely new field resets the page, so someone typing numbers
            // is not thrown back to letters.
            if (!restarting) v.setPage(if (startsOnNumbers(info)) Page.NUMBERS else Page.LETTERS)
            v.setReturn(returnLabel(config.action), config.action != 0)
        }
        if (debuggable) {
            Log.d(TAG, "onStartInputView: inputType=0x${Integer.toHexString(info.inputType)} restarting=$restarting " +
                "initialSel=${info.initialSelStart},${info.initialSelEnd} ic=${currentInputConnection != null} " +
                "autoCap=${config.autoCap} capSentences=${config.capSentences} shift=${controller.shift}")
        }
    }

    override fun onFinishInput() {
        super.onFinishInput()
        controller.finishInput()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        controller.onUpdateSelection(newSelStart, newSelEnd)
    }

    /** Never take over the whole screen in landscape. */
    override fun onEvaluateFullscreenMode() = false

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ field rules

    private fun startsOnNumbers(info: EditorInfo): Boolean {
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        return cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME
    }

    private fun fieldConfig(info: EditorInfo): FieldConfig {
        val type = info.inputType
        val cls = type and InputType.TYPE_MASK_CLASS
        val variation = type and InputType.TYPE_MASK_VARIATION
        val isText = cls == InputType.TYPE_CLASS_TEXT
        val password = (isText && variation in PASSWORD_VARIATIONS) ||
            (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        val plainEntry = isText && variation in PLAIN_ENTRY_VARIATIONS
        val noSuggestions = (type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
        val smart = isText && !password && !plainEntry && !noSuggestions
        val noLearning = (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0

        val multiLine = isText && (type and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        val imeAction = info.imeOptions and EditorInfo.IME_MASK_ACTION
        val noEnterAction = (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val action = when {
            noEnterAction -> 0
            multiLine && (imeAction == EditorInfo.IME_ACTION_UNSPECIFIED || imeAction == EditorInfo.IME_ACTION_NONE) -> 0
            imeAction in ACTIONS -> imeAction
            else -> 0
        }
        val autoCap = prefs.autoCap && isText && !password && !plainEntry
        return FieldConfig(
            suggest = prefs.suggestions && smart,
            learn = smart && !noLearning,
            autoCap = autoCap,
            autocorrect = prefs.autocorrect && smart,
            doubleSpace = prefs.doubleSpace && isText && !password,
            action = action,
            capSentences = autoCap && (type and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) != 0,
        )
    }

    private fun returnLabel(action: Int) = when (action) {
        EditorInfo.IME_ACTION_GO -> "go"
        EditorInfo.IME_ACTION_SEARCH -> "search"
        EditorInfo.IME_ACTION_SEND -> "send"
        EditorInfo.IME_ACTION_NEXT -> "next"
        EditorInfo.IME_ACTION_PREVIOUS -> "prev"
        EditorInfo.IME_ACTION_DONE -> "done"
        else -> "return"
    }

    // ------------------------------------------------------------------ the text field

    private inner class IcEditor : Editor {
        /** The field's input type, captured when it opened, so cap mode never depends on a later lookup. */
        var inputType = 0
        private val ic get() = currentInputConnection
        override fun commit(text: String) { ic?.commitText(text, 1) }
        override fun deleteBefore(n: Int) { ic?.deleteSurroundingText(n, 0) }
        override fun backspace() = sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        override fun textBefore(n: Int): String = ic?.getTextBeforeCursor(n, 0)?.toString() ?: ""
        override fun enter() = sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        override fun action(id: Int) { ic?.performEditorAction(id) }
        override fun capsMode(): Int {
            val mode = ic?.getCursorCapsMode(inputType) ?: 0
            if (debuggable) Log.d(TAG, "capsMode: inputType=0x${Integer.toHexString(inputType)} ic=${ic != null} -> $mode")
            return mode
        }
        override fun moveCursor(steps: Int) {
            val code = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
            repeat(Math.abs(steps)) { sendDownUpKeyEvents(code) }
        }
        override fun batch(block: () -> Unit) {
            ic?.beginBatchEdit()
            try { block() } finally { ic?.endBatchEdit() }
        }
    }

    private companion object {
        const val TAG = "KB"
        const val USER_WORDS_FILE = "user_words.txt"
        const val MAX_RECENTS = 30
        val PASSWORD_VARIATIONS = setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        )
        val PLAIN_ENTRY_VARIATIONS = setOf(
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_TEXT_VARIATION_FILTER,
        )
        val ACTIONS = setOf(
            EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_SEND, EditorInfo.IME_ACTION_NEXT,
            EditorInfo.IME_ACTION_PREVIOUS, EditorInfo.IME_ACTION_DONE,
        )
    }
}
