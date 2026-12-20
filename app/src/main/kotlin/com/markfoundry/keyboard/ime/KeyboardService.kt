package com.markfoundry.keyboard.ime

import android.app.KeyguardManager
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Paint
import android.inputmethodservice.InputMethodService
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import android.widget.Toast
import android.widget.inline.InlineContentView
import android.widget.inline.InlinePresentationSpec
import com.markfoundry.keyboard.Prefs
import com.markfoundry.keyboard.Trace
import com.markfoundry.keyboard.SettingsActivity
import com.markfoundry.keyboard.engine.ClipboardHistory
import com.markfoundry.keyboard.engine.Dictionary
import com.markfoundry.keyboard.engine.EmojiIndex
import com.markfoundry.keyboard.engine.GlideGeometry
import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.LanguageSpec
import com.markfoundry.keyboard.engine.Languages
import com.markfoundry.keyboard.engine.NextWords
import com.markfoundry.keyboard.engine.OneTimeCode
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWordStore
import com.markfoundry.keyboard.engine.UserWords
import com.markfoundry.keyboard.ui.ChipLook
import com.markfoundry.keyboard.ui.ChipStyle
import com.markfoundry.keyboard.ui.KeyboardRoot
import com.markfoundry.keyboard.ui.KeyboardView
import com.markfoundry.keyboard.ui.Layouts
import com.markfoundry.keyboard.ui.Metrics
import com.markfoundry.keyboard.ui.Page
import com.markfoundry.keyboard.ui.Theme
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/** What typing in one language needs: built together from the same word list, and swapped together. */
class Engine(val suggester: Suggester, val glide: GlideMatcher, val user: UserWords)

/** The Android side: connects the view and the controller to whichever text field is being typed into. */
class KeyboardService : InputMethodService() {
    private lateinit var prefs: Prefs
    private lateinit var words: UserWordStore
    /** Stands in until the first engine is built; nothing is looked up, and so nothing learned, before that. */
    private val noWords = UserWords(null)
    private val otherWords = OtherWords()
    private lateinit var replacements: TextReplacements
    private var replacementsVersion = -1
    private lateinit var controller: InputController
    private val editor = IcEditor()
    private val view: KeyboardView? get() = root?.keyboard
    /** The keyboard with the autofill chips over its bar; this is what the phone is given. */
    private var root: KeyboardRoot? = null
    private val chipBatches = ChipBatches<InlineContentView>()
    private var chipBatch = 0
    /** Gives up on the answer in flight when its chips take too long. */
    private val expireChips = Runnable { if (chipBatches.expire(chipBatch)) dropChips() }
    @Volatile private var emojiIndex: EmojiIndex? = null
    private var whitelist: Map<String, String>? = null // loader thread only
    /** The field being typed into, as last decided, and what it said about itself, so a settings change can decide again. */
    private var config = FieldConfig.PLAIN
    private var fieldInputType = 0
    private var fieldImeOptions = 0
    private var inputOpen = false
    private var createdAt = 0L
    private var engineTraced = false
    private var builtOnThisShow = false
    private val resetSpaceLabel = Runnable { view?.setSpaceLabel("space") }
    /** The settings screen lives in this process, so a change there reaches a keyboard that is already open. SharedPreferences holds listeners weakly, hence the field. */
    private val prefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> applyPrefs() }

    /** Whether a voice typing keyboard of another app is turned on: (its id, its voice subtype), looked up when a field opens. */
    private var voiceTarget: Pair<String, InputMethodSubtype>? = null
    private val clipboard by lazy { getSystemService(ClipboardManager::class.java) }
    private var shownClip = 0L
    private var dismissedClip = 0L
    /** A copied picture on offer (a screenshot): where it is and what it is, and what the open field says it takes. */
    private var clipUri: Uri? = null
    private var clipMime = ""
    private var fieldImageTypes: Array<String>? = null
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { recordClip(); if (inputOpen) readClip() }
    private lateinit var clipHistory: ClipboardHistory
    /** The clipboard history: what is recorded and what its page may show and do. */
    private lateinit var clips: ClipboardCoordinator
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }

    private val mainHandler = Handler(Looper.getMainLooper())
    /** Lookups for the key just pressed. Nothing slow may run here, or the suggestion bar and glide typing stall. */
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "keyboard-worker").apply { isDaemon = true } }
    /** Reading word lists and building their indexes, which takes a noticeable moment. */
    private val loader = Executors.newSingleThreadExecutor { r -> Thread(r, "keyboard-loader").apply { isDaemon = true } }
    private val debuggable by lazy { (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 }

    private val scheduler = object : Scheduler {
        override fun background(block: () -> Unit) = runOn(worker, block)
        override fun main(block: () -> Unit) { mainHandler.post(block) }
        override fun mainDelayed(delayMs: Long, block: () -> Unit) { mainHandler.postDelayed(block, delayMs) }
    }

    /**
     * An exception on either thread would otherwise end the process, and the keyboard with it. That includes running
     * out of memory while a language is built: the build is given up and the keyboard goes on.
     */
    private fun runOn(executor: java.util.concurrent.Executor, block: () -> Unit) {
        try {
            executor.execute {
                // Only the exception's class is logged: its message could quote what was typed.
                try { block() } catch (e: Throwable) { Log.w(TAG, "runOn: ${Thread.currentThread().name}: ${e.javaClass.simpleName}") }
            }
        } catch (_: RejectedExecutionException) { /* service is shutting down */ }
    }

    private val engines = LanguageEngines(
        build = ::buildEngine,
        runBuild = { runOn(loader, it) },
        onActive = { mainHandler.post { traceEngineReady(); controller.onEngineReady() } },
        onFailure = { lang, e -> Log.w(TAG, "loadEngine: ${lang.id} failed: ${e.message}") },
    )

    private val ui = object : KeyboardUi {
        override fun setShift(state: Int) { view?.setShift(state) }
        override fun setSuggestions(left: String?, center: String?, right: String?, boldCenter: Boolean) {
            view?.setSuggestions(left, center, right, boldCenter)
        }
        override fun setEmojiSearch(active: Boolean, query: String, results: List<String>) {
            view?.setEmojiSearch(active, query, results)
        }
        override fun setClip(label: String?, image: Boolean, code: Boolean) { view?.setClip(label, image, code) }
        override fun lettersAgain() { view?.backToLetters() }
    }

    override fun onCreate() {
        super.onCreate()
        createdAt = SystemClock.elapsedRealtime()
        prefs = Prefs(this)
        Trace.on = prefs.diagnostics
        prefs.listen(prefsListener)
        words = UserWordStore(filesDir)
        replacements = TextReplacements(File(filesDir, TextReplacements.FILE_NAME))
        controller = InputController(
            editor, ui, { engines.active?.suggester }, { engines.active?.glide }, { emojiIndex }, { engines.active?.user ?: noWords },
            scheduler, replacements = replacements, lang = ::typingLanguage, saveWords = { words.save() },
        )
        clipHistory = ClipboardHistory(File(filesDir, ClipboardHistory.FILE_NAME))
        clips = ClipboardCoordinator(
            clipHistory, ::readSnap, { prefs.clipboardHistory }, ::deviceLocked, { if (inputOpen) config else null },
            { text, key -> controller.pasteClip(text).also { if (it && key == shownClip) dismissedClip = shownClip } },
            { scheduler.background { clipHistory.save() } }, System::currentTimeMillis, SystemClock::elapsedRealtime,
        )
        consumeClipRequest()
        runOn(loader) { clipHistory.load() }
        clipboard?.addPrimaryClipChangedListener(clipListener)
        controller.emojiPicked = { remember(it) }
        controller.recentEmoji = ::recentEmoji
        applyLanguages()
        runOn(loader) { loadEmoji() }
    }

    /** The language whose keys are showing: an email or web address is typed on plain English keys in any language. */
    private fun typingLanguage(): LanguageSpec = Layouts.lettersFor(FieldRules.keySet(fieldInputType), engines.language)

    /**
     * The languages switched on in settings and the one being typed: engines of languages switched off are let go,
     * the keys follow the language, and the word lists of the others are read so that their words count as words.
     * Does nothing when nothing changed.
     */
    private fun applyLanguages() {
        val on = prefs.languages.map(Languages::byId)
        val current = Languages.byId(prefs.language)
        engines.keep(on.mapTo(HashSet()) { it.id })
        otherWords.enable(on)
        engines.use(current)
        view?.setLanguage(current, on.size > 1)
        if (otherWords.missing().isNotEmpty()) runOn(loader) {
            for (lang in otherWords.missing()) {
                try { wordList(lang) } catch (e: Exception) { Log.w(TAG, "applyLanguages: ${lang.id} word list: ${e.message}") }
            }
        }
    }

    /** A language's word list, read once and shared with [otherWords]. Loader thread. */
    private fun wordList(lang: LanguageSpec): Dictionary =
        otherWords.get(lang) ?: assets.open("dict/${lang.id}.bin").use { Dictionary.load(it) }.also { otherWords.add(lang, it) }

    private fun readWhitelist(id: String): Map<String, String> = assets.open("dict/$id.whitelist.tsv").bufferedReader().useLines { lines ->
        lines.map { it.split('\t') }.filter { it.size == 2 }.associate { it[0] to it[1] }
    }

    /** A language's word engine. Runs on the loader thread; an exception here makes [engines] fall back to English. */
    private fun buildEngine(lang: LanguageSpec): Engine {
        val dict = wordList(lang)
        // English contractions and the like also serve a language typed with English mixed in. Any other language
        // may bring a list of its own, and does without when it has none.
        val fixes = if (lang.english) whitelist ?: readWhitelist(Languages.ENGLISH_ID).also { whitelist = it }
        else try { readWhitelist(lang.id) } catch (e: IOException) { emptyMap() }
        val user = words.of(lang.wordsId)
        val next = try { assets.open("dict/${lang.id}.next.bin").use { NextWords.load(it, dict.crc, dict.size) } } catch (e: Exception) { null }
        if (next == null) Log.w(TAG, "buildEngine: ${lang.id} next-word table missing or built for another dictionary")
        val glide = GlideMatcher(dict, next, user, accents = lang.accents.isNotEmpty())
        return Engine(Suggester(dict, fixes, user, next, lang) { otherWords.knows(lang, it) }, glide, user)
    }

    /** Globe tap: the next language that is switched on, named on the space bar for a moment and said to a screen reader. */
    private fun switchLanguage() {
        val next = Languages.byId(Languages.next(prefs.languages, engines.language.id))
        prefs.language = next.id
        applyLanguages()
        view?.setSpaceLabel(next.label)
        view?.announceLanguage()
        mainHandler.removeCallbacks(resetSpaceLabel)
        mainHandler.postDelayed(resetSpaceLabel, SPACE_LABEL_MS)
    }

    /**
     * Once per process: how long the dictionary took, since typing before it is ready has no bar. Only while the log is
     * on; switched on later, the line comes with the next engine change (a language switch), still timed from the start.
     */
    private fun traceEngineReady() {
        if (engineTraced || !Trace.on) return
        engineTraced = true
        Trace.event { "engine ready ${SystemClock.elapsedRealtime() - createdAt} ms after the service started" }
    }

    /** How long after a field opens the keyboard first draws, and whether this show had to build the view. Only while the log is on. */
    private fun traceFirstFrame(restarting: Boolean) {
        val built = builtOnThisShow
        builtOnThisShow = false
        val v = view
        if (!Trace.on || restarting || v == null) return
        val opened = SystemClock.elapsedRealtime()
        v.viewTreeObserver.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
            private var done = false
            override fun onDraw() {
                if (done) return
                done = true
                // A draw long after the field opened is something else (a key press): not the first frame of this show.
                if (SystemClock.elapsedRealtime() - opened < FIRST_FRAME_MAX_MS) {
                    Trace.event { "first frame ${SystemClock.elapsedRealtime() - opened} ms after the field opened, view built on this show=$built" }
                }
                v.post { v.viewTreeObserver.removeOnDrawListener(this) }
            }
        })
    }

    /** "Forget learned words" in settings, in every language. The files are rewritten off the main thread, then the bar is looked up afresh. */
    private fun forgetWords() {
        scheduler.background {
            words.clear()
            mainHandler.post { controller.onEngineReady() }
        }
    }

    /**
     * A setting changed, in the settings screen or by the keyboard itself (recent emoji, the language). Every step
     * here does nothing when its own setting is unchanged, so the whole lot is applied to the keyboard that is open.
     */
    private fun applyPrefs() {
        Trace.on = prefs.diagnostics
        if (prefs.clearWordsRequested) { prefs.clearWordsRequested = false; forgetWords() }
        applyLanguages()
        consumeClipRequest()
        if (!prefs.clipboardHistory) clips.historyOff()
        if (!prefs.autofill) dropChips()
        val v = view
        if (v != null) {
            v.setLook(prefs.themePreset, prefs.theme, prefs.accent, prefs.heightScale)
            v.hapticsOn = prefs.haptics
            v.hapticLevel = prefs.hapticLevel
            v.soundOn = prefs.sound
            v.previewOn = prefs.preview
            v.setKeyConfig(emoji = true, globe = showGlobe(), mic = micOn())
            if (!clips.available()) v.closeClipboard()
        }
        if (inputOpen) {
            val now = FieldRules.config(fieldInputType, fieldImeOptions, typingPrefs())
            if (now != config) {
                config = now
                controller.updateConfig(now)
                v?.glideOn = now.glide
            }
        }
        applyNavBar()
    }

    private fun showGlobe() = prefs.languages.size > 1 || shouldOfferSwitchingToNextInputMethod()

    /** The mic key shows where the phone has a voice typing keyboard turned on, in fields that are not private. */
    private fun micOn() = prefs.voice && config.remember && voiceTarget != null

    /** An enabled keyboard of another app that does voice typing (an input method with a "voice" subtype), if any. */
    private fun findVoiceTarget(): Pair<String, InputMethodSubtype>? {
        val imm = getSystemService(InputMethodManager::class.java) ?: return null
        for (info in imm.enabledInputMethodList) {
            if (info.packageName == packageName) continue
            for (st in imm.getEnabledInputMethodSubtypeList(info, true)) if (st.mode == "voice") return info.id to st
        }
        return null
    }

    @Suppress("DEPRECATION") // the way to hand over to one named keyboard
    private fun startVoice() {
        val target = findVoiceTarget().also { voiceTarget = it }
        if (target == null) {
            Toast.makeText(this, "No voice typing keyboard is turned on", Toast.LENGTH_SHORT).show()
            return
        }
        if (debuggable) Log.d(TAG, "startVoice: ${target.first}")
        try {
            switchInputMethod(target.first, target.second)
        } catch (e: Exception) {
            Log.w(TAG, "startVoice: ${e.message}")
            Toast.makeText(this, "Voice typing could not start", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openSettings() {
        try {
            startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            requestHideSelf(0)
        } catch (e: Exception) {
            Log.w(TAG, "openSettings: ${e.message}")
        }
    }

    /** The phone's current copy as the history needs it. The text is read only when asked for, never for a sensitive copy or with the history off. */
    private fun readSnap(): ClipSnap? {
        val cm = clipboard ?: return null
        val d = cm.primaryClipDescription?.takeIf { it.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) } ?: return null
        val sensitive = d.extras?.getBoolean(EXTRA_IS_SENSITIVE, false) == true
        return ClipSnap(d.timestamp, sensitive) { cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString() }
    }

    /** Every change of the primary clip, whether or not a field is open, and each field that opens, may add to the history. */
    private fun recordClip() {
        try {
            if (clips.record()) view?.refreshClipboard()
        } catch (e: Exception) { // not allowed to read it just now: nothing is marked as seen, so the next change or field tries again
            Log.w(TAG, "recordClip: ${e.javaClass.simpleName}")
        }
    }

    /** Settings cleared the clipboard history: pins too (it deleted their file itself). */
    private fun consumeClipRequest() {
        if (!prefs.clearClipboardRequested) return
        prefs.clearClipboardRequested = false
        clips.forget()
        view?.refreshClipboard()
    }

    /** The phone is locked, or its lock screen is showing (a notification's reply can open this keyboard over it). Not knowing counts as locked. */
    private fun deviceLocked() = keyguard?.let { it.isKeyguardLocked || it.isDeviceLocked } ?: true

    /**
     * Offers the text just copied in the bar: only plain text, only while it is fresh, and not one already pasted from
     * the bar. A copy the app marked sensitive (a password manager's) is never shown; only when all of it is a short
     * one-time code does the bar offer "Paste code", and the digits are not shown.
     */
    private fun readClip() {
        val cm = clipboard ?: return
        val textOn = prefs.clipboard && config.clipboard
        if (!textOn && !config.codeChip) { controller.setClip(null, 0); return }
        try {
            val d = cm.primaryClipDescription
            val imageType = d?.let { desc -> (0 until desc.mimeTypeCount).map(desc::getMimeType).firstOrNull { it.startsWith("image/") } }
            if (d == null || !(d.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) || imageType != null)) { controller.setClip(null, 0); return }
            val age = System.currentTimeMillis() - d.timestamp
            val sensitive = d.extras?.getBoolean(EXTRA_IS_SENSITIVE, false) == true
            if (debuggable) Log.d(TAG, "readClip: age=$age sensitive=$sensitive dismissed=${d.timestamp == dismissedClip}")
            // Whether an app marks what it copies as sensitive (an SMS app's "Copy code") is only visible here: the flag, never the text.
            Trace.event { "clip read sensitive=$sensitive image=${imageType != null} ageSec=${age / 1000} dismissed=${d.timestamp == dismissedClip}" }
            if (d.timestamp == dismissedClip || age !in -CLIP_SKEW_MS..CLIP_FRESH_MS || (!sensitive && !textOn)) { controller.setClip(null, 0); return }
            if (sensitive) { // read only to see whether all of it is a code; anything else is dropped unseen
                val code = if (config.codeChip && d.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)) {
                    OneTimeCode.parse(cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString())
                } else null
                if (code != null) shownClip = d.timestamp
                Trace.event { "clip code check isCode=${code != null}" }
                controller.setClip(code, CLIP_FRESH_MS - age.coerceAtLeast(0), code = true)
                return
            }
            val item = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
            val text = if (d.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)) item?.text?.toString() else null
            val ttl = CLIP_FRESH_MS - age.coerceAtLeast(0)
            if (text == null && imageType != null) {
                // A picture is only offered where the field says it takes one; it is shown as "Image", never opened here.
                val uri = item?.uri
                if (uri == null || !ImageClip.accepts(fieldImageTypes, imageType)) { controller.setClip(null, 0); return }
                clipUri = uri
                clipMime = imageType
                shownClip = d.timestamp
                controller.setClip("Image", ttl, image = true)
                return
            }
            shownClip = d.timestamp
            controller.setClip(text, ttl)
        } catch (e: Exception) { // not allowed to read it just now (no focus): nothing is offered
            Log.w(TAG, "readClip: ${e.javaClass.simpleName}")
            controller.setClip(null, 0)
        }
    }

    private fun currentTheme() = Theme.forConfig(resources.configuration, prefs.themePreset, prefs.theme, prefs.accent)

    /** Light or dark buttons in the navigation bar under the keys, following the keyboard's theme, not the app's. */
    private fun applyNavBar() {
        val controller = window?.window?.insetsController ?: return
        val dark = currentTheme().dark
        val light = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        controller.setSystemBarsAppearance(if (dark) 0 else light, light)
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

    /** Adds to the recent emoji, except from a password or incognito field, which must leave no trace. */
    private fun remember(emoji: String) {
        if (!config.remember) return
        val list = (listOf(emoji) + recentEmoji().filter { it != emoji }).take(MAX_RECENTS)
        prefs.recentEmoji = list.joinToString("\n")
        view?.setRecents(list)
    }

    override fun onCreateInputView(): View {
        val builtAt = SystemClock.elapsedRealtime()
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
            override fun onVoice() = startVoice()
            override fun onPaste() { if (controller.onPaste()) dismissedClip = shownClip }
            override fun onClipDismiss() { controller.dismissClip(); dismissedClip = shownClip }
            override fun onSettings() = openSettings()
            override fun onDeleteReach(words: Int, lines: Int) = controller.onDeleteReach(words, lines)
            override fun onDeleteReachEnd(commit: Boolean) = controller.onDeleteReachEnd(commit)
            override fun onShiftHold(held: Boolean) = controller.onShiftHold(held)
            override fun onSuggestion(slot: Int) = controller.onSuggestion(slot)
            override fun onEmoji(text: String) { controller.onEmoji(text); remember(text) }
            override fun onEmojiSearch(active: Boolean) = controller.onEmojiSearch(active)
            override fun onEmojiResult(index: Int) { controller.onEmojiResult(index)?.let { remember(it) } }
            override fun onGlideProgress(xs: FloatArray, ys: FloatArray, n: Int, geo: GlideGeometry) = controller.onGlideProgress(xs, ys, n, geo)
            override fun onGlideEnd(xs: FloatArray, ys: FloatArray, n: Int, geo: GlideGeometry) = controller.onGlideEnd(xs, ys, n, geo)
            override fun onGlideCancel() = controller.onGlideCancel()
            override fun onGlobe() {
                if (prefs.languages.size > 1) switchLanguage() else if (!switchToNextInputMethod(false)) showPicker()
            }
            override fun onGlobeLong() = showPicker()
            override fun onOneHanded(mode: Int) { prefs.oneHanded = mode }
        }
        emojiIndex?.let { v.setEmojiData(it, recentEmoji()) }
        v.setLanguage(engines.language, prefs.languages.size > 1)
        v.clipboardHost = clips
        val r = KeyboardRoot(this, v)
        root = r
        controller.onNewView()
        builtOnThisShow = true
        Trace.event { "input view built in ${SystemClock.elapsedRealtime() - builtAt} ms" }
        return r
    }

    // ------------------------------------------------------------------ autofill chips

    /**
     * The phone's autofill service (a code from a text message, a saved login) may offer chips for the field, and the keyboard
     * is where they show. It asks for them in this keyboard's look; the service draws them and fills the field itself when one
     * is tapped, so the keyboard never sees what is in them. Nothing is asked for with the setting off.
     */
    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? {
        Trace.event { "chips request autofill=${prefs.autofill}" }
        if (!prefs.autofill) return null
        return try {
            val dm = resources.displayMetrics
            val portraitBar = Metrics.portrait(dm.density).barH
            val bar = view?.barHeightPx()?.takeIf { it > 0 }?.toFloat() ?: portraitBar
            val style = ChipStyle.styles(ChipLook.of(currentTheme(), dm.density, ChipLook.heightFor(bar, dm.density)), this)
            // The limits are the biggest a chip can be, not the bar's as it is now: the bar may be another size (a pad, a phone on its
            // side) by the time the chips are made, and a size outside the limits throws. Each chip is made then, within them.
            val spec = InlinePresentationSpec.Builder(Size(0, 0), Size(dm.widthPixels, ChipLook.heightFor(portraitBar, dm.density)))
                .setStyle(style).build()
            InlineSuggestionsRequest.Builder(listOf(spec)).setMaxSuggestionCount(ChipLook.MAX_CHIPS).build()
        } catch (e: Exception) { // never at the cost of the keyboard: no chips, and typing goes on
            Log.w(TAG, "onCreateInlineSuggestionsRequest: ${e.javaClass.simpleName}")
            null
        }
    }

    /**
     * The chips the service made: each is turned into a view, and once all of this answer's are ready they replace the ones on
     * show. An answer with no chips, or one whose chips cannot be made, takes the old ones away.
     */
    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        val root = root
        val list = response.inlineSuggestions.take(ChipLook.MAX_CHIPS)
        Trace.event { "chips response total=${response.inlineSuggestions.size} used=${list.size} autofill=${prefs.autofill}" }
        if (root == null || !prefs.autofill || list.isEmpty()) { dropChips(); return false }
        return try {
            val id = chipBatches.start(list.size)
            chipBatch = id
            val size = Size(root.chipWidth(list.size), root.chipHeight())
            list.forEachIndexed { i, suggestion -> suggestion.inflate(this, size, mainExecutor) { chipMade(id, i, it) } }
            mainHandler.removeCallbacks(expireChips)
            mainHandler.postDelayed(expireChips, CHIP_INFLATE_MS)
            true
        } catch (e: Exception) { // an exception here would end the keyboard's process
            Log.w(TAG, "onInlineSuggestionsResponse: ${e.javaClass.simpleName}")
            dropChips()
            false
        }
    }

    /** Chip number [i] of answer [id] is made ([chip] is null when it could not be); the answer shows once all of its chips are. */
    private fun chipMade(id: Int, i: Int, chip: InlineContentView?) {
        try {
            Trace.event { "chip made batch=$id index=$i ok=${chip != null}" }
            val chips = chipBatches.arrive(id, i, chip) ?: return
            Trace.event { "chips ready n=${chips.size}" }
            if (chips.isEmpty()) dropChips() else root?.show(chips)
        } catch (e: Exception) {
            Log.w(TAG, "chipMade: ${e.javaClass.simpleName}")
            dropChips()
        }
    }

    /** Takes the chips away and gives up on any still being made: a field was left, the setting went off, or the service has none. */
    private fun dropChips() {
        mainHandler.removeCallbacks(expireChips)
        chipBatches.cancel()
        root?.clear()
    }

    private fun showPicker() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (prefs.clearWordsRequested) { prefs.clearWordsRequested = false; forgetWords() }
        consumeClipRequest()
        if (prefs.replacementsVersion != replacementsVersion) { replacementsVersion = prefs.replacementsVersion; replacements.load() }
        traceFirstFrame(restarting)
        fieldInputType = info.inputType
        fieldImeOptions = info.imeOptions
        fieldImageTypes = try { info.contentMimeTypes } catch (e: Exception) { null }
        inputOpen = true
        val config = FieldRules.config(info.inputType, info.imeOptions, typingPrefs()).also { config = it }
        editor.inputType = info.inputType
        // The controller goes first: it drops a stale emoji search on a new field, and the view then resets its own page.
        controller.startInput(config, info.initialSelStart, info.initialSelEnd, restarting)
        applyLanguages()
        voiceTarget = findVoiceTarget()
        recordClip()
        readClip()
        view?.let { v ->
            v.hapticsOn = prefs.haptics
            v.hapticLevel = prefs.hapticLevel
            v.soundOn = prefs.sound
            v.glideOn = config.glide
            v.previewOn = prefs.preview
            v.setLook(prefs.themePreset, prefs.theme, prefs.accent, prefs.heightScale)
            v.refreshTheme()
            v.setKeyConfig(emoji = true, globe = showGlobe(), mic = micOn())
            v.setKeySet(FieldRules.keySet(info.inputType))
            v.setOneHanded(prefs.oneHanded)
            // Apps restart input all the time. Only a genuinely new field resets the page, so someone typing numbers
            // is not thrown back to letters.
            if (!restarting) v.setPage(if (FieldRules.startsOnNumbers(info.inputType)) Page.NUMBERS else Page.LETTERS)
            if (!clips.available()) v.closeClipboard() // a password field, or a phone that locked while the page was open
            v.setReturn(FieldRules.returnLabel(config.action), FieldRules.returnAccent(config.action))
            v.refreshInsets() // the first show after the process restarted can be handed no bottom inset at all
        }
        applyNavBar()
        Trace.event {
            "startInput inputType=0x${Integer.toHexString(info.inputType)} imeOptions=0x${Integer.toHexString(info.imeOptions)} " +
                "restarting=$restarting initialSel=${info.initialSelStart},${info.initialSelEnd} suggest=${config.suggest} " +
                "autocorrect=${config.autocorrect} shortcode=${config.emojiShortcode} emojiSuggest=${config.emojiSuggest} " +
                "glide=${config.glide} action=${config.action} password=${config.password}"
        }
        if (debuggable) {
            Log.d(TAG, "onStartInputView: inputType=0x${Integer.toHexString(info.inputType)} restarting=$restarting " +
                "initialSel=${info.initialSelStart},${info.initialSelEnd} ic=${currentInputConnection != null} " +
                "autoCap=${config.autoCap} capSentences=${config.capSentences} shift=${controller.shift}")
        }
    }

    override fun onWindowShown() {
        super.onWindowShown()
        view?.refreshInsets()
    }

    override fun onFinishInput() {
        super.onFinishInput()
        inputOpen = false
        dropChips() // a restart of the same field does not come through here, so the chips stay for it
        controller.finishInput()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        applyNavBar() // the phone went dark or light, and the keyboard may have followed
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
        mainHandler.removeCallbacks(expireChips)
        chipBatches.cancel() // a chip still being made is then dropped when it arrives
        clipboard?.removePrimaryClipChangedListener(clipListener)
        prefs.stopListening(prefsListener)
        worker.shutdown()
        loader.shutdown()
        super.onDestroy()
    }

    private fun typingPrefs() = TypingPrefs(
        suggestions = prefs.suggestions, autocorrect = prefs.autocorrect, autoCap = prefs.autoCap, doubleSpace = prefs.doubleSpace,
        smartPunct = prefs.smartPunct, capsLock = prefs.capsLock, glide = prefs.glide, glideDeleteByWord = prefs.glideDeleteByWord,
        emojiSuggest = prefs.emojiSuggest, emojiShortcode = prefs.emojiShortcode, codeChip = prefs.codeChip,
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
        override fun textAfter(n: Int): String? = ic?.getTextAfterCursor(n, 0)?.toString()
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
        override fun setSelection(start: Int, end: Int) { ic?.setSelection(start, end) }
        override fun pasteImage(): Boolean {
            val uri = clipUri ?: return false
            val info = InputContentInfo(uri, ClipDescription("image", arrayOf(clipMime)))
            val done = try {
                ic?.commitContent(info, InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null) == true
            } catch (e: Exception) {
                Log.w(TAG, "pasteImage: ${e.javaClass.simpleName}")
                false
            }
            if (!done) Toast.makeText(this@KeyboardService, "This field can't take an image", Toast.LENGTH_SHORT).show()
            return done
        }
        override fun batch(block: () -> Unit) {
            ic?.beginBatchEdit()
            try { block() } finally { ic?.endBatchEdit() }
        }
    }

    private companion object {
        const val TAG = "KB"
        const val MAX_RECENTS = 30
        const val SPACE_LABEL_MS = 1500L
        /** How long the autofill service has to make its chips before the answer is given up. */
        const val CHIP_INFLATE_MS = 2000L
        /** How long a copy is offered, and how far a clock that disagrees with the copy's time is forgiven. */
        const val CLIP_FRESH_MS = 2 * 60_000L
        const val CLIP_SKEW_MS = 60_000L
        /** The extra apps put on a copy that must not be shown (a password); the constant is API 33, the key is older. */
        const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
        /** A draw later than this after a field opens is not its first frame (a key press, say), so it is not logged. */
        const val FIRST_FRAME_MAX_MS = 3000L
    }
}
