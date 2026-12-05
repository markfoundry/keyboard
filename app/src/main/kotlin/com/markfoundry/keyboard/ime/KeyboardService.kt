package com.markfoundry.keyboard.ime

import android.content.pm.ApplicationInfo
import android.graphics.Paint
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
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
import com.markfoundry.keyboard.engine.Language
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
    private lateinit var replacements: TextReplacements
    private var replacementsVersion = -1
    private lateinit var controller: InputController
    private val editor = IcEditor()
    private var view: KeyboardView? = null
    @Volatile private var suggester: Suggester? = null
    @Volatile private var glide: GlideMatcher? = null
    @Volatile private var emojiIndex: EmojiIndex? = null
    /** The language the latest request asked for; a load that finds this changed underneath it gives up. */
    @Volatile private var wanted = Language.ENGLISH
    private var loaded: Language? = null // worker thread only
    private var userLoaded = false // worker thread only
    private val resetSpaceLabel = Runnable { view?.setSpaceLabel("space") }
    /** The settings screen lives in this process, so a change there reaches a keyboard that is already open. SharedPreferences holds listeners weakly, hence the field. */
    private val prefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        view?.let { v ->
            v.setLook(prefs.theme, prefs.heightScale)
            v.hapticsOn = prefs.haptics
            v.soundOn = prefs.sound
            v.previewOn = prefs.preview
        }
    }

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
        prefs.listen(prefsListener)
        user = UserWords(File(filesDir, USER_WORDS_FILE))
        replacements = TextReplacements(File(filesDir, TextReplacements.FILE_NAME))
        controller = InputController(editor, ui, { suggester }, { glide }, { emojiIndex }, user, scheduler, replacements = replacements)
        useLanguage(currentLanguage())
        scheduler.background { loadEmoji() }
    }

    private fun currentLanguage() = if (prefs.hinglish) Language.byId(prefs.language) else Language.ENGLISH

    private fun useLanguage(lang: Language) {
        wanted = lang
        scheduler.background { loadEngine(lang) }
    }

    /** Builds the word engine for [lang] and swaps it in; until it is ready the previous language keeps answering. */
    private fun loadEngine(lang: Language) {
        if (wanted != lang || loaded == lang) return
        try {
            buildEngine(lang)
        } catch (e: Exception) {
            // A missing or damaged word list must not take the keyboard down: fall back to English.
            Log.w(TAG, "loadEngine: ${lang.id} failed: ${e.message}")
            if (lang != Language.ENGLISH && wanted == lang) { wanted = Language.ENGLISH; loadEngine(Language.ENGLISH) }
        }
    }

    private fun buildEngine(lang: Language) {
        val dict = assets.open("dict/${lang.id}.bin").use { Dictionary.load(it) }
        // Contractions and the like are shared: Hinglish is typed with English words mixed in.
        val whitelist = assets.open("dict/en_US.whitelist.tsv").bufferedReader().useLines { lines ->
            lines.map { it.split('\t') }.filter { it.size == 2 }.associate { it[0] to it[1] }
        }
        if (!userLoaded) { user.load(); userLoaded = true }
        val next = try { assets.open("dict/${lang.id}.next.bin").use { NextWords.load(it, dict.crc) } } catch (e: Exception) { null }
        if (next == null) Log.w(TAG, "loadEngine: ${lang.id} next-word table missing or built for another dictionary")
        val built = Suggester(dict, whitelist, user, next)
        val matcher = GlideMatcher(dict, next)
        if (wanted != lang) return
        suggester = built
        glide = matcher
        loaded = lang
        scheduler.main { controller.onEngineReady() }
    }

    /** Globe tap: the other language, named on the space bar for a moment. */
    private fun switchLanguage() {
        val next = wanted.other
        prefs.language = next.id
        useLanguage(next)
        view?.setSpaceLabel(next.label)
        mainHandler.removeCallbacks(resetSpaceLabel)
        mainHandler.postDelayed(resetSpaceLabel, SPACE_LABEL_MS)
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
            override fun onCursorMoveLines(lines: Int) = controller.onCursorMoveLines(lines)
            override fun onShiftHold(held: Boolean) = controller.onShiftHold(held)
            override fun onSuggestion(slot: Int) = controller.onSuggestion(slot)
            override fun onEmoji(text: String) { controller.onEmoji(text); remember(text) }
            override fun onEmojiSearch(active: Boolean) = controller.onEmojiSearch(active)
            override fun onEmojiResult(index: Int) { controller.onEmojiResult(index)?.let { remember(it) } }
            override fun onGlideProgress(xs: FloatArray, ys: FloatArray, n: Int, geo: GlideGeometry) = controller.onGlideProgress(xs, ys, n, geo)
            override fun onGlideEnd(xs: FloatArray, ys: FloatArray, n: Int, geo: GlideGeometry) = controller.onGlideEnd(xs, ys, n, geo)
            override fun onGlideCancel() = controller.onGlideCancel()
            override fun onGlobe() {
                if (prefs.hinglish) switchLanguage() else if (!switchToNextInputMethod(false)) showPicker()
            }
            override fun onGlobeLong() = showPicker()
            override fun onOneHanded(mode: Int) { prefs.oneHanded = mode }
        }
        emojiIndex?.let { v.setEmojiData(it, recentEmoji()) }
        view = v
        controller.onNewView()
        return v
    }

    private fun showPicker() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (prefs.clearWordsRequested) { user.clear(); prefs.clearWordsRequested = false }
        if (prefs.replacementsVersion != replacementsVersion) { replacementsVersion = prefs.replacementsVersion; replacements.load() }
        val config = FieldRules.config(info.inputType, info.imeOptions, typingPrefs())
        editor.inputType = info.inputType
        // The controller goes first: it drops a stale emoji search on a new field, and the view then resets its own page.
        controller.startInput(config, info.initialSelStart, info.initialSelEnd, restarting)
        currentLanguage().let { if (it != wanted) useLanguage(it) }
        view?.let { v ->
            v.hapticsOn = prefs.haptics
            v.soundOn = prefs.sound
            v.glideOn = config.glide
            v.previewOn = prefs.preview
            v.setLook(prefs.theme, prefs.heightScale)
            v.refreshTheme()
            v.setKeyConfig(emoji = true, globe = prefs.hinglish || shouldOfferSwitchingToNextInputMethod())
            v.setKeySet(FieldRules.keySet(info.inputType))
            v.setOneHanded(prefs.oneHanded)
            // Apps restart input all the time. Only a genuinely new field resets the page, so someone typing numbers
            // is not thrown back to letters.
            if (!restarting) v.setPage(if (FieldRules.startsOnNumbers(info.inputType)) Page.NUMBERS else Page.LETTERS)
            v.setReturn(FieldRules.returnLabel(config.action), FieldRules.returnAccent(config.action))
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
        prefs.stopListening(prefsListener)
        worker.shutdown()
        super.onDestroy()
    }

    private fun typingPrefs() = TypingPrefs(
        suggestions = prefs.suggestions, autocorrect = prefs.autocorrect, autoCap = prefs.autoCap, doubleSpace = prefs.doubleSpace,
        smartPunct = prefs.smartPunct, capsLock = prefs.capsLock, glide = prefs.glide, glideDeleteByWord = prefs.glideDeleteByWord,
    )

    // ------------------------------------------------------------------ the text field

    private inner class IcEditor : Editor {
        /** The field's input type, captured when it opened, so cap mode never depends on a later lookup. */
        var inputType = 0
        private val ic get() = currentInputConnection
        override fun commit(text: String) { ic?.commitText(text, 1) }
        override fun deleteBefore(n: Int) { ic?.deleteSurroundingText(n, 0) }
        override fun backspace() = sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        override fun textBefore(n: Int): String? = ic?.getTextBeforeCursor(n, 0)?.toString()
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
        override fun moveCursorLines(lines: Int) {
            val code = if (lines < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN
            repeat(Math.abs(lines)) { sendDownUpKeyEvents(code) }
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
        const val SPACE_LABEL_MS = 1500L
    }
}
