package com.markfoundry.keyboard.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.os.Build
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import android.widget.OverScroller
import com.markfoundry.keyboard.Trace
import com.markfoundry.keyboard.engine.Clip
import com.markfoundry.keyboard.engine.Emoji
import com.markfoundry.keyboard.engine.EmojiIndex
import com.markfoundry.keyboard.engine.GlideGeometry
import com.markfoundry.keyboard.engine.LanguageSpec
import com.markfoundry.keyboard.engine.Languages
import com.markfoundry.keyboard.engine.OneTimeCode

/**
 * The whole keyboard in one view: suggestion bar, keys, key bubble, accent strip, glide trail and the emoji page. It
 * draws, tracks every finger on its own, and reports what was typed through [Callbacks]. It knows nothing about text
 * fields.
 *
 * Keys do not change while you type, so they are drawn once into [layer] and each frame is that bitmap plus the few
 * things that move (bar text, pressed keys, bubble, trail).
 */
class KeyboardView(context: Context) : View(context) {

    interface Callbacks {
        fun onText(text: String)
        fun onSpace()
        fun onReturn()
        fun onShift()
        fun onDelete(byWord: Boolean)
        fun onGlobe()
        fun onGlobeLong()
        fun onOneHanded(mode: Int)
        fun onCursorMove(steps: Int)
        fun onSuggestion(slot: Int)
        fun onEmoji(text: String)
        fun onEmojiSearch(active: Boolean)
        fun onEmojiResult(index: Int)
        fun onGlideProgress(xs: FloatArray, ys: FloatArray, n: Int, geo: GlideGeometry)
        fun onGlideEnd(xs: FloatArray, ys: FloatArray, n: Int, geo: GlideGeometry)
        fun onGlideCancel()
        /** The trackpad moved up or down by this many lines (negative is up). */
        fun onCursorMoveLines(lines: Int) {}
        /** The microphone key: hand over to the phone's own voice typing. */
        fun onVoice() {}
        /** The copied-text pill in the bar was tapped. */
        fun onPaste() {}
        /** The copied-text pill was held: stop offering that copy. */
        fun onClipDismiss() {}
        /** The gear on the emoji key's strip: open the keyboard's settings. */
        fun onSettings() {}
        /** The delete key was swiped left (and perhaps held): this many words, then lines, back are selected. */
        fun onDeleteReach(words: Int, lines: Int) {}
        /** The finger that swiped delete lifted ([commit]: the selected text goes) or the touch was cancelled. */
        fun onDeleteReachEnd(commit: Boolean) {}
        /** Shift is held while another finger types: true at the first such key, false when shift lifts (restores the earlier shift state). */
        fun onShiftHold(held: Boolean) {}
    }

    var callbacks: Callbacks? = null
    var hapticsOn = true
    /** The buzz strength step (see [HapticLevels]); read again each time a field opens and whenever the setting changes. */
    var hapticLevel = HapticLevels.DEFAULT
        set(v) {
            field = v
            haptics?.level = v
        }
    private var haptics: KeyHaptics? = null
    /** A soft click on every key. Turning it on loads the sounds in the background; turning it off frees them. */
    var soundOn = false
        set(v) {
            field = v
            if (v && clicks == null) clicks = KeyClicks(context)
            if (!v) { clicks?.release(); clicks = null }
        }
    private var clicks: KeyClicks? = null
    var debug = false
    /** Slide to type, for this field and the user's setting. */
    var glideOn = true
    /** The bubble above a pressed key; without it the key darkens instead. */
    var previewOn = true

    private var themePreset = Theme.CLASSIC
    private var themeMode = 0
    private var themeAccent = 0
    private var heightScale = 1f
    private var theme = Theme.forConfig(resources.configuration, themePreset, themeMode, themeAccent)

    /** The colours in use right now, after the user's theme setting and the phone's dark mode: true when dark. */
    val darkTheme: Boolean get() = theme.dark
    private var page = Page.LETTERS
    private val pageReturn = PageReturn()
    private var showEmoji = true
    private var showGlobe = false
    private var keySet = KeySet.TEXT
    /** The language being typed: its letters, its capitals and what is held on each key. */
    private var lang = Languages.ENGLISH
    /** More than one language is switched on, so the globe changes language and a screen reader is told which one is on. */
    private var manyLanguages = false
    /** On the pads the return key sits where the suggestion bar would be. */
    private val barReturn = Key(KeyKind.RETURN, "return", 2.5f)
    private var rows: List<List<Key>> = Layouts.build(page, showEmoji, showGlobe, keySet)
    private var shiftState = Shift.OFF
    private var returnLabel = "return"
    private var spaceLabel = SPACE
    private var hasSpaceKey = true
    /** The language name, shown in the bar for a moment when there is no space bar to show it on. */
    private val languagePill get() = !hasSpaceKey && spaceLabel != SPACE
    private var returnAccent = false
    private val suggestions = arrayOfNulls<String>(3)
    private var suggestionBold = false
    private var barPressed = -1
    private var navInset = 0
    /** Button navigation: the system's back, home and recents sit in a bar of their own at the bottom. */
    private var navButtons = false
    /** The strip under the bottom row is only what the system needs for its gesture handle or buttons. */
    private val stripH get() = navInset.toFloat()
    private var cursorActive = false
    /** One-handed typing: what the user chose, and what applies right now (never in landscape or on the pads). */
    private var hand = Hand.NONE
    private var handNow = Hand.NONE
    /** A short screen (a phone on its side): lower keys, no globe strip, no one-handed mode. Decided by height, not orientation. */
    private var compact = false
    /** The screen is wider than a keyboard should be (tablets, unfolded phones): the keys are capped and centred. */
    private var wide = false
    /** The keys' left edge and width inside the view. Everything below the layer is drawn and touched relative to these. */
    private var kbLeft = 0f
    private var kbW = 0f
    private var arrowPressed = false

    private var searchMode = false
    private var searchQuery = ""
    private var searchResults: List<String> = emptyList()
    /** How far the results in the bar are scrolled sideways, in pixels. */
    private var searchScroll = 0f
    private var showMic = false
    /** The copied text offered in the bar's left slot, one line, or null when nothing is offered. */
    private var clipLabel: String? = null
    /** The offered copy is a picture (a screenshot), not text. */
    private var clipImage = false
    /** The offered copy is a one-time code: [clipLabel] says "Paste code" and the digits are never drawn. */
    private var clipCode = false
    /** The phone's autofill service has chips on offer (a code from a text message, a login); they are views laid over the bar, see [KeyboardRoot]. */
    private var autofillOffered = false
    /** Whether the chips covered the bar when [onBarChanged] was last told. */
    private var autofillCover = false
    /** Told (on the main thread) when the chips start or stop covering the bar, or the bar moves, so the chips can follow. */
    var onBarChanged: (() -> Unit)? = null
    private val notifyBar = Runnable { onBarChanged?.invoke() }
    private var pendingRecents: List<String>? = null

    // ---- metrics ----
    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density
    private var m = Metrics.portrait(density)
    private val radius = dp(5.5f)
    private val panel = Path()
    private val panelRadii = dp(PANEL_CORNER_DP).let { floatArrayOf(it, it, it, it, 0f, 0f, 0f, 0f) }
    private val shadowDy = dp(1.1f)
    private val gridTop get() = m.emojiTop(density)
    private val gridBottom get() = m.emojiBottom(density)

    // ---- paints and scratch objects, allocated once so touching and drawing never allocate ----
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letterText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = dp(25f) }
    /** Capitals, digits and symbols are set a little smaller than lower-case letters. */
    private val upperText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = dp(22.5f) }
    private val hintText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; textSize = dp(10f); letterSpacing = 0.15f; isFakeBoldText = true
    }
    private val labelText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = dp(LABEL_DP) }
    private val barText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; textSize = dp(17.5f)
    }
    private val queryText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.LEFT; textSize = dp(16f) }
    /** The small line over the words of a code offered on a pad. */
    private val captionText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = dp(12f) }
    private val bubbleText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = dp(34f) }
    private val altText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = dp(25f) }
    private val altSmallText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = dp(18f) }
    /** The pad's action word, set against the right edge of the strip. */
    private val actionText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT; textSize = dp(17.5f) }
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp(1.7f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val trail = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val rect = RectF()
    private val handler = Handler(Looper.getMainLooper())

    private var layer: Bitmap? = null
    private var layerCanvas: Canvas? = null
    private var layerDirty = true

    private val grid = EmojiGrid(density)
    private val scroller = OverScroller(context)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val maxFling = ViewConfiguration.get(context).scaledMaximumFlingVelocity.toFloat()
    private var velocity: VelocityTracker? = null
    private var glideGeo = GlideGeometry()

    /** The clipboard page: what it asks of the keyboard, its geometry and fingers, its drawing, and the clips it lists right now. */
    var clipboardHost: ClipboardHost? = null
    private val clipPage = ClipboardPage(density, touchSlop.toFloat())
    private val clipPainter = ClipboardPainter(context, density)
    private var clips: List<Clip> = emptyList()
    /** Something on the page is not pinned, so Clear would do something. */
    private var clipsClearable = false
    private val endClipNotice = Runnable { clipPage.notice = null; invalidate() }

    private class Ptr(val view: KeyboardView) {
        var active = false
        var key: Key? = null
        var barTarget = -1
        var grid = false
        /** The finger working the clipboard page; see [ClipboardPage]. */
        var clip = false
        var emoji: Emoji? = null
        var dragging = false
        var downX = 0f
        var downY = 0f
        var lastX = 0f
        var lastY = 0f
        var cursorMode = false
        val pad = Trackpad(view.dp(9f), view.dp(TRACKPAD_LINE_DP))
        var longFired = false
        var deleteCount = 0
        /** Delete swiped left: [swipeWords] words are reached by the finger's distance, [holdSteps] more by holding still. */
        var reach = false
        var swipeWords = 0
        var holdSteps = 0
        /** The press began in the system's gesture zone under the keys: its click and first delete wait until it is clearly a key press. */
        var deferred = false
        var downDone = false
        /** Slid off a page key onto the page it opens: the page to go back to on release, or -1. */
        var slideFrom = -1

        var alt: List<String>? = null
        var altIndex = 0
        var altLeft = 0f
        var altCell = 0f
        var altRtl = false
        var altEmoji = false
        var altSmall = false
        /** When the strip offers the globe and the one-handed choices instead of characters: what each cell does. */
        var altItems: IntArray? = null
        var arrow = false
        val anchor = Key(KeyKind.CHAR, "", 1f)

        var noGlide = false
        var glide = false
        var pathLen = 0f
        var gn = 0
        var lastProgress = 0L
        val gx = FloatArray(MAX_PATH)
        val gy = FloatArray(MAX_PATH)

        val longRun = Runnable { view.onLongPress(this) }
        val repeatRun = Runnable { view.onRepeat(this) }
        val holdRun = Runnable { view.onReachHold(this) }

        fun reset() {
            active = false; key = null; barTarget = -1; grid = false; clip = false; emoji = null; dragging = false
            cursorMode = false; pad.reset(); longFired = false; deleteCount = 0; deferred = false; downDone = false; slideFrom = -1
            reach = false; swipeWords = 0; holdSteps = 0
            alt = null; altIndex = 0; altEmoji = false; altSmall = false; altItems = null; arrow = false
            noGlide = false; glide = false; pathLen = 0f; gn = 0
        }
    }

    private val ptrs = Array(MAX_POINTERS) { Ptr(this) }
    private val chord = ShiftChord()
    /** The finger scrolling the emoji grid, when one is. */
    private var scrollOwner: Ptr? = null

    init {
        val fonts = Fonts.get(context)
        for (t in listOf(letterText, upperText, labelText, queryText, actionText, bubbleText, altText, altSmallText)) t.typeface = fonts.regular
        hintText.typeface = fonts.regular
        barText.typeface = fonts.light
        updateMetrics()
        setOnApplyWindowInsetsListener { _, insets ->
            // Gesture navigation can report its bar as hidden, and getInsets() then says 0 while the home bar and the
            // system's hide-keyboard arrow are still drawn over the bottom row. Ignore visibility, and also keep
            // clear of the gesture zone itself.
            windowBottom = bottomOf(insets)
            if (debug) Log.d(TAG, "insets: nav=${insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom} (visible ${insets.getInsets(WindowInsets.Type.navigationBars()).bottom}) gesture=${insets.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom} tappable=${insets.getInsets(WindowInsets.Type.tappableElement()).bottom} strip=${windowBottom.strip} buttons=${windowBottom.buttons} density=$density")
            applyBottom()
            insets
        }
    }

    /** What the window last dispatched to this view for the bottom of the screen. */
    private var windowBottom = Strip.Bottom.NONE

    private fun bottomOf(insets: WindowInsets) = Strip.bottom(
        nav = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom,
        gesture = insets.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom,
        tappable = insets.getInsets(WindowInsets.Type.tappableElement()).bottom,
        density = density,
    )

    /** The system's own answer for the display, which does not depend on when this window's insets arrive. */
    private fun displayBottom(): Strip.Bottom = try {
        bottomOf(context.getSystemService(WindowManager::class.java).maximumWindowMetrics.windowInsets)
    } catch (e: Exception) {
        Strip.Bottom.NONE
    }

    /** Sizes the strip from the window's reading, or the display's when the window has none. Numbers only are logged. */
    private fun applyBottom() {
        val now = Strip.settle(windowBottom, Build.VERSION.SDK_INT, ::displayBottom)
        if (now.strip == navInset && now.buttons == navButtons) return
        Log.i(TAG, "bottom strip $navInset -> ${now.strip} px (window ${windowBottom.strip})")
        navInset = now.strip
        navButtons = now.buttons
        layoutKeys(width)
        layerDirty = true
        requestLayout()
        invalidate()
    }

    /** Called whenever the keyboard is shown: asks again, now and once more after the window has settled. */
    fun refreshInsets() {
        applyBottom()
        requestApplyInsets()
        postDelayed({ applyBottom() }, INSET_RECHECK_MS)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        applyBottom()
    }

    // ------------------------------------------------------------------ public state setters

    fun setPage(p: Int) {
        pendingRecents?.let { grid.setRecents(it); pendingRecents = null }
        if (p != Page.CLIPBOARD) forgetClips()
        page = p
        pageReturn.reset()
        searchMode = false
        searchQuery = ""
        searchResults = emptyList()
        rebuild()
    }

    /** The numbers and symbols pages hand the letters back; any other page stays. */
    fun backToLetters() {
        if (page == Page.NUMBERS || page == Page.SYMBOLS) {
            Trace.event { "page ${if (page == Page.NUMBERS) "numbers" else "symbols"} -> letters" }
            setPage(Page.LETTERS)
        }
    }

    fun setKeyConfig(emoji: Boolean, globe: Boolean, mic: Boolean = false) {
        if (mic != showMic) { // only the bar changes, not the keys
            showMic = mic
            invalidate()
            nodesChanged()
        }
        if (emoji == showEmoji && globe == showGlobe) return
        showEmoji = emoji; showGlobe = globe
        rebuild()
    }

    /** What was just copied, for the bar to offer; null takes the offer away. [code]: the label stands for a one-time code. */
    fun setClip(label: String?, image: Boolean = false, code: Boolean = false) {
        if (label == clipLabel && image == clipImage && code == clipCode) return
        clipLabel = label
        clipImage = image
        clipCode = code
        invalidate()
        nodesChanged()
    }

    /** Chips from the autofill service are on show (or gone): the bar gives up its words and its pill while they cover it. */
    fun setAutofillOffered(on: Boolean) {
        if (on == autofillOffered) return
        autofillOffered = on
        invalidate()
    }

    /** Whether the chips lie over the bar right now: they are on offer and the bar can hold them. */
    val autofillCovers get() = autofillOffered && barCanChips

    /** The bar, in this view's pixels: where the chips go, which on a pad is the part left of the return key. */
    fun barLeftPx() = kbLeft.toInt()
    fun chipsWidthPx() = if (keySet.pad) barReturnLeft().toInt().coerceAtLeast(0) else kbW.toInt()
    fun barHeightPx() = m.barH.toInt()

    /** Every change of page, field or size ends in a draw, so the chips are told there when they start or stop covering the bar. */
    private fun syncAutofillCover() {
        val covers = autofillCovers
        if (covers == autofillCover) return
        autofillCover = covers
        nodesChanged()
        post(notifyBar)
    }

    /** The keys this field gets: email and web addresses change the bottom row, numbers and phones get a pad. */
    fun setKeySet(keys: KeySet) {
        if (keys == keySet) return
        keySet = keys
        if (keys.pad && page == Page.CLIPBOARD) { page = Page.LETTERS; forgetClips() }
        updateMetrics()
        rebuild()
    }

    fun setReturn(label: String, accent: Boolean) {
        if (label == returnLabel && accent == returnAccent) return
        returnLabel = label; returnAccent = accent
        layerDirty = true
        invalidate()
        nodesChanged()
    }

    /**
     * The letters follow the language being typed. [many] says the globe switches language (more than one is on),
     * which is what a screen reader then calls it.
     */
    fun setLanguage(language: LanguageSpec, many: Boolean) {
        if (language === lang && many == manyLanguages) return
        val keysChange = language !== lang
        lang = language
        manyLanguages = many
        if (keysChange) rebuild() else nodesChanged()
    }

    /** Says the language out loud for a screen reader, after a switch. */
    fun announceLanguage() = announceForAccessibility(lang.label)

    /**
     * The space bar names the language for a moment after switching. Fields without a space bar (web addresses) show
     * the name on a pill in the suggestion bar instead, until the label goes back to [SPACE].
     */
    fun setSpaceLabel(label: String) {
        if (label == spaceLabel) return
        spaceLabel = label
        layerDirty = true
        invalidate()
    }

    fun setShift(state: Int) {
        if (state == shiftState) return
        shiftState = state
        layerDirty = true
        invalidate()
        nodesChanged()
    }

    fun setSuggestions(left: String?, center: String?, right: String?, boldCenter: Boolean) {
        if (left == suggestions[0] && center == suggestions[1] && right == suggestions[2] && boldCenter == suggestionBold) return
        suggestions[0] = left; suggestions[1] = center; suggestions[2] = right; suggestionBold = boldCenter
        invalidate()
        nodesChanged()
    }

    fun setEmojiData(index: EmojiIndex, recents: List<String>) {
        pendingRecents = null
        grid.setData(index, recents)
        grid.layout(kbW, gridTop, gridBottom)
        invalidate()
    }

    /**
     * While the grid is showing, a new recent would move every column under the finger, and the next tap would pick the
     * wrong emoji. It joins the list when the page is next opened or left.
     */
    fun setRecents(recents: List<String>) {
        if (page == Page.EMOJI) { pendingRecents = recents; return }
        pendingRecents = null
        grid.setRecents(recents)
        invalidate()
    }

    /** Emoji search on or off. On shows the typing keyboard with the query and matches in the bar; off returns to the grid. */
    fun setEmojiSearch(active: Boolean, query: String, results: List<String>) {
        val was = searchMode
        searchMode = active
        searchQuery = query
        if (results != searchResults) searchScroll = 0f
        searchResults = results
        when {
            active && !was -> { page = Page.LETTERS; rebuild() }
            !active && was -> { page = Page.EMOJI; rebuild() }
            else -> invalidate()
        }
    }

    /** Shrinks the keys to one side ([Hand.LEFT] or [Hand.RIGHT]) so a thumb reaches all of them. */
    fun setOneHanded(mode: Int) {
        if (mode == hand) return
        hand = mode
        rebuild()
    }

    /** A cell of the emoji key's strip: the globe switches language (or keyboard), the rest set the one-handed side. */
    private fun chooseItem(item: Int) {
        when (item) {
            ITEM_GLOBE -> callbacks?.onGlobe()
            ITEM_SETTINGS -> callbacks?.onSettings()
            ITEM_CLIPBOARD -> openClipboard()
            else -> chooseHand(item)
        }
    }

    private fun chooseHand(mode: Int) {
        if (mode == hand) { invalidate(); return }
        callbacks?.onOneHanded(mode)
        setOneHanded(mode)
    }

    /** The way into the clipboard page, on the emoji key's strip and for a screen reader: only while the history may be shown. */
    private fun clipboardOffered() = !searchMode && clipboardHost?.available() == true

    private fun openClipboard() {
        if (!clipboardOffered()) return
        scroller.forceFinished(true)
        clipPage.reset()
        reloadClips()
        setPage(Page.CLIPBOARD)
    }

    /** A closed page keeps no copy of the history. */
    private fun forgetClips() {
        if (clips.isNotEmpty()) { clips = emptyList(); clipPainter.forget() }
    }

    /** Back to the letters; nothing happens on any other page. */
    fun closeClipboard() { if (page == Page.CLIPBOARD) setPage(Page.LETTERS) }

    /** The history changed behind the open page (a new copy, a clear in settings): the list is read again. */
    fun refreshClipboard() { if (page == Page.CLIPBOARD) reloadClips() }

    private fun reloadClips() {
        clips = clipboardHost?.items() ?: emptyList()
        clipsClearable = clips.any { !it.pinned }
        clipPage.setCount(clips.size)
        clipPainter.forget()
        invalidate()
        nodesChanged()
    }

    /** One-handed typing is for a phone held upright. The pads keep their full width: their keys are large already. */
    private fun handAllowed() = !compact && !wide && !keySet.pad && !searchMode

    /**
     * Called every time input starts, and apps restart input while the user is typing. Nothing is rebuilt unless the
     * colours or the orientation really changed, so a finger that is down keeps its key and a held delete keeps going.
     */
    /** The user's theme (preset, Classic's mode 0 phone, 1 light, 2 dark, and accent) and key height scale; a change rebuilds the keys. */
    fun setLook(preset: Int, mode: Int, accent: Int, scale: Float) {
        if (preset == themePreset && mode == themeMode && accent == themeAccent && scale == heightScale) return
        themePreset = preset
        themeMode = mode
        themeAccent = accent
        heightScale = scale
        theme = Theme.forConfig(resources.configuration, preset, mode, accent)
        updateMetrics()
        rebuild()
    }

    fun refreshTheme() {
        val now = Theme.forConfig(resources.configuration, themePreset, themeMode, themeAccent)
        val wasCompact = compact
        updateMetrics()
        if (now == theme && compact == wasCompact) return
        theme = now
        rebuild()
    }

    /** Forgets every finger that is down: no key stays pressed and no timer (held delete above all) keeps running. */
    private fun dropTouches() {
        if (ptrs.any { it.active && it.glide }) callbacks?.onGlideCancel() // the controller must not wait for its end
        endChord()
        scrollOwner = null
        clipPage.up(cancel = true)
        ptrs.forEach { cancelTimers(it); it.reset() }
        rows.forEach { r -> r.forEach { it.pressed = false } }
        barReturn.pressed = false
        if (cursorActive) { cursorActive = false; layerDirty = true }
        barPressed = -1
        arrowPressed = false
    }

    /** A hidden keyboard must never go on deleting, even if the touch that held the key is never ended for us. */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) { closeClipboard(); dropTouches(); invalidate() } else refreshInsets()
    }

    /** The phone's country, which decides the endings offered on the dot of a web address. */
    private fun regionCode(): String = resources.configuration.locales.get(0)?.country ?: ""

    private fun buildRows() = Layouts.build(page, showEmoji, showGlobe && !showEmoji, keySet, regionCode(), lang)

    private fun rebuild() {
        dropTouches()
        rows = buildRows()
        hasSpaceKey = rows.any { r -> r.any { it.kind == KeyKind.SPACE } }
        layoutKeys(width)
        layerDirty = true
        requestLayout()
        invalidate()
        hovered = View.NO_ID
        nodesChanged()
    }

    // ------------------------------------------------------------------ geometry

    private fun updateMetrics() {
        // A phone on its side has no room to spare, so it gets the low keys and a taller setting does not apply; an
        // unfolded phone is wider than tall too, yet has room for full-size keys.
        compact = Metrics.compact(resources.configuration.screenHeightDp)
        val base = if (compact) Metrics.landscape(density, minOf(heightScale, 1f)) else Metrics.portrait(density, heightScale)
        m = if (keySet.pad) base.pad() else base
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshTheme()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (m.totalHeight + stripH).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (debug) Log.d(TAG, "onSizeChanged: ${w}x$h navInset=$navInset keyH=${m.keyH} bottomPad=${m.bottomPad}")
        layoutKeys(w)
        layerDirty = true
    }

    private fun layoutKeys(w: Int) {
        if (w <= 0) return
        val full = Layouts.keyboardWidth(w.toFloat(), density, compact)
        wide = full < w
        handNow = if (handAllowed()) hand else Hand.NONE
        kbW = if (handNow == Hand.NONE) full else Math.round(full * ONE_HAND_WIDTH).toFloat()
        kbLeft = when (handNow) {
            Hand.RIGHT -> w - kbW
            Hand.LEFT -> 0f
            else -> Math.round((w - kbW) / 2f).toFloat()
        }
        // Narrower keys get slightly smaller letters: one-handed, and where a language puts more than ten keys in a row.
        val layout = Layouts.lettersFor(keySet, lang).layout
        val fit = Layouts.letterScale(layout.units)
        letterText.textSize = dp(if (handNow == Hand.NONE) 25f else 23f) * fit
        upperText.textSize = dp(if (handNow == Hand.NONE) 22.5f else 21f) * fit
        Layouts.place(rows, kbW, m)
        if (glideGeo.layout !== layout) glideGeo = GlideGeometry(layout)
        if (page == Page.LETTERS && !keySet.pad) Layouts.fillGlideGeometry(rows, glideGeo) else glideGeo.valid = false
        if (keySet.pad) {
            // The action is a flat word, as the Done of an iOS toolbar is, not a slab of colour; the third key column is its zone.
            val col3 = rows.firstOrNull()?.takeIf { it.size == 3 }?.get(2)
            if (col3 != null) {
                barReturn.x = col3.x
                barReturn.w = col3.w
            } else {
                val pitch = (kbW - 2 * m.margin + m.hGap) / 10f
                barReturn.w = barReturn.weight * pitch - m.hGap
                barReturn.x = kbW - m.margin - barReturn.w
            }
            barReturn.y = 0f
            barReturn.h = m.barH
        }
        grid.layout(kbW, gridTop, gridBottom)
        clipPage.layout(kbW, m.barH, gridBottom)
        clipPainter.forget()
        if (autofillOffered) post(notifyBar) // one-handed, a new size: the chips follow the bar
    }

    /**
     * The key nearest to the touch in the row it is in. Gaps and screen edges belong to the closest key, but the
     * system's zone under the bottom row does not: a home swipe starting there must not press anything.
     */
    /** On a pad the bar holds the return key at its right end: where its touch zone begins. */
    private fun barReturnLeft() = barReturn.x - m.hGap

    private fun keyAt(x: Float, y: Float): Key? {
        if (rows.isEmpty()) return null
        if (keySet.pad && y < m.barH) return if (x >= barReturnLeft()) barReturn else null
        if (Strip.zone(y, m.totalHeight, dp(Strip.SLOP_DP)) == Strip.Zone.OUTSIDE) return null
        return Layouts.hitKey(rows, m, x, y, keySet.pad || page == Page.CLIPBOARD) // the gap between ABC and delete is no key
    }

    // ------------------------------------------------------------------ drawing

    private fun ensureLayer() {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        var b = layer
        if (b == null || b.width != w || b.height != h) {
            b?.recycle()
            b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            layer = b
            layerCanvas = Canvas(b)
            layerDirty = true
        }
        if (layerDirty) {
            drawStatic(layerCanvas!!)
            layerDirty = false
        }
    }

    /**
     * A pad's action (done, next, go, search, send) as a word at the right end of the strip, as an iOS toolbar's Done is.
     * Its touch zone is the third key column. Its colour says whether it
     * finishes ([returnAccent]) or only moves on. Pressed, it gets the bar's soft highlight, whose top-right corner
     * follows the panel's own curve.
     */
    private fun drawBarAction(c: Canvas, pressed: Boolean) {
        if (pressed) {
            rect.set(barReturn.x - m.hGap / 2f, dp(4f), kbW - dp(4f), m.barH - dp(4f))
            val a = dp(8f)
            val b = (dp(PANEL_CORNER_DP) - dp(4f)).coerceAtLeast(a)
            path.reset()
            path.addRoundRect(rect, floatArrayOf(a, a, b, b, a, a, a, a), Path.Direction.CW)
            fill.color = theme.pressedBar
            c.drawPath(path, fill)
        }
        actionText.color = if (returnAccent) theme.accentInk else theme.text
        actionText.isFakeBoldText = returnAccent
        drawCentered(c, returnLabel.replaceFirstChar { it.uppercase() }, kbW - dp(ACTION_INSET_DP), m.barH / 2f, actionText)
    }

    private fun drawStatic(c: Canvas) {
        // The backdrop is a panel with rounded top corners; what is outside them stays clear, so the app shows through.
        c.drawColor(0, PorterDuff.Mode.CLEAR)
        panel.rewind()
        panel.addRoundRect(0f, 0f, c.width.toFloat(), c.height.toFloat(), panelRadii, Path.Direction.CW)
        fill.color = theme.background
        c.drawPath(panel, fill)
        c.save()
        c.translate(kbLeft, 0f)
        for (row in rows) for (k in row) if (k.kind != KeyKind.SPACER) drawKey(c, k, false)
        if (keySet.pad) drawBarAction(c, false)
        c.restore()
        if (handNow != Hand.NONE) drawHandArrow(c, theme.subtleText)
    }

    override fun onDraw(c: Canvas) {
        ensureLayer()
        layer?.let { c.drawBitmap(it, 0f, 0f, null) }
        val oneHanded = handNow != Hand.NONE
        if (oneHanded && arrowPressed) drawHandArrow(c, theme.text)
        // Everything below is drawn in the keys' own frame, which is offset when one-handed or centred on a wide screen.
        c.save()
        c.translate(kbLeft, 0f)
        if (oneHanded) c.clipRect(0f, 0f, kbW, height.toFloat())
        drawBar(c)
        if (page == Page.EMOJI) {
            grid.draw(c)
            drawTabHighlight(c)
        }
        if (page == Page.CLIPBOARD) clipPainter.draw(c, clipPage, clips, theme, kbW, clipsClearable, radius, shadowDy)
        for (row in rows) for (k in row) if (k.pressed && k.kind != KeyKind.SPACER) drawKey(c, k, true)
        if (barReturn.pressed) drawBarAction(c, true)
        for (p in ptrs) {
            if (!p.active || p.cursorMode) continue
            if (p.glide) { drawTrail(c, p); continue }
            val k = p.key
            if (p.alt != null) drawAltStrip(c, p)
            else if (k != null && k.kind == KeyKind.CHAR && showsBubble(k)) drawBubble(c, k)
        }
        c.restore()
    }

    /** The tall arrow on the empty side of a one-handed keyboard; it points the way the keys will grow back. */
    private fun drawHandArrow(c: Canvas, color: Int) {
        val cx = if (handNow == Hand.LEFT) (kbW + width) / 2f else kbLeft / 2f
        val cy = m.barH + m.topPad + m.keysHeight / 2f
        val dir = if (handNow == Hand.LEFT) 1f else -1f
        val hw = dp(6f)
        val hh = dp(19f)
        icon.color = color
        icon.strokeWidth = dp(3.2f)
        path.reset()
        path.moveTo(cx - dir * hw, cy - hh)
        path.lineTo(cx + dir * hw, cy)
        path.lineTo(cx - dir * hw, cy + hh)
        c.drawPath(path, icon)
        icon.strokeWidth = dp(1.7f)
    }

    // ---- bar ----

    private fun drawBar(c: Canvas) {
        syncAutofillCover()
        if (autofillCovers) return // the chips are views over the bar, which is left bare for them
        when {
            searchMode -> drawSearchBar(c)
            keySet.pad -> if (padCodePill) clipLabel?.let { drawClipCell(c, it, padCellLeft(), padCellRight(), true) }
            page == Page.CLIPBOARD -> {} // its header is drawn with the page
            page == Page.EMOJI -> drawSearchPill(c)
            languagePill -> drawLanguagePill(c)
            else -> drawSuggestions(c)
        }
    }

    private fun drawLanguagePill(c: Canvas) {
        val w = barText.measureText(spaceLabel) + dp(36f)
        rect.set((kbW - w) / 2f, dp(8f), (kbW + w) / 2f, m.barH - dp(8f))
        fill.color = pillFill(200, false)
        c.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, fill)
        barText.color = theme.text
        drawCentered(c, spaceLabel, kbW / 2f, m.barH / 2f, barText)
    }

    /** The microphone at the right end of the bar: shown in plain text fields where the phone has voice typing. */
    private val micInBar get() = showMic && keySet.kind == FieldKind.TEXT && !keySet.pad && !scrollPage && !searchMode
    private fun barMicW() = if (micInBar) dp(MIC_BAR_DP) else 0f
    /** The three suggestion slots share the bar left of the microphone. */
    private fun barSlotW() = (kbW - barMicW()) / 3f

    private fun drawSuggestions(c: Canvas) {
        val slotW = barSlotW()
        if (micInBar) {
            val mx = kbW - barMicW() / 2f
            if (barPressed == BAR_MIC) {
                rect.set(kbW - barMicW() + dp(2f), dp(4f), kbW - dp(4f), m.barH - dp(4f))
                fill.color = theme.pressedBar
                c.drawRoundRect(rect, dp(8f), dp(8f), fill)
            }
            drawMic(c, mx, m.barH / 2f - dp(0.5f))
        }
        if (barPressed in 0..2) {
            rect.set(slotW * barPressed + dp(4f), dp(4f), slotW * (barPressed + 1) - dp(4f), m.barH - dp(4f))
            fill.color = theme.pressedBar
            c.drawRoundRect(rect, dp(8f), dp(8f), fill)
        }
        if (suggestionBold && suggestions[1] != null && barPressed != 1) {
            // The word that space will put in sits on a soft pill, with no rules beside it.
            rect.set(slotW + dp(3f), dp(5f), slotW * 2 - dp(3f), m.barH - dp(5f))
            fill.color = theme.barHighlight
            c.drawRoundRect(rect, dp(8f), dp(8f), fill)
        } else if (barPressed < 0 && (suggestions[0] != null || suggestions[1] != null || suggestions[2] != null)) {
            fill.color = theme.divider
            val hw = 0.35f * density
            for (i in 1..2) if (!(i == 2 && clipLabel != null)) c.drawRect(slotW * i - hw, m.barH * 0.24f, slotW * i + hw, m.barH * 0.76f, fill)
        }
        clipLabel?.let { drawClipCell(c, it, slotW * 2, slotW * 3, !(suggestionBold && suggestions[1] != null && barPressed != 1)) }
        barText.color = theme.text
        for (i in 0..2) {
            if (i == 2 && clipLabel != null) continue
            val s = suggestions[i] ?: continue
            val paint = barText
            val max = slotW - dp(16f)
            val shown = if (paint.measureText(s) <= max) s else TextUtils.ellipsize(s, paint, max, TextUtils.TruncateAt.END).toString()
            drawCentered(c, shown, slotW * i + slotW / 2f, m.barH / 2f, paint)
        }
    }

    /**
     * What was just copied, drawn as iOS draws a code in its suggestion bar: no pill, a flat cell with a small caption over
     * the words, between two hairlines ([leftRule] is off when the word that space will put in sits on its own pill there).
     * A one-time code is "Paste code" (its digits are never drawn), an ordinary one its digits, anything else its first line.
     */
    private fun drawClipCell(c: Canvas, label: String, l: Float, r: Float, leftRule: Boolean) {
        if (barPressed == BAR_CLIP) {
            rect.set(l + dp(4f), dp(4f), r - dp(4f), m.barH - dp(4f))
            fill.color = theme.pressedBar
            c.drawRoundRect(rect, dp(8f), dp(8f), fill)
        } else {
            fill.color = theme.divider
            val hw = 0.35f * density
            if (leftRule) c.drawRect(l - hw, m.barH * 0.24f, l + hw, m.barH * 0.76f, fill)
            c.drawRect(r - hw, m.barH * 0.24f, r + hw, m.barH * 0.76f, fill)
        }
        val cx = (l + r) / 2f
        captionText.color = theme.subtleText
        drawCentered(c, CLIP_CAPTION, cx, m.barH * 0.31f, captionText)
        barText.color = theme.text
        val shown = TextUtils.ellipsize(groupedCode(label), barText, r - l - dp(16f), TextUtils.TruncateAt.END).toString()
        drawCentered(c, shown, cx, m.barH * 0.69f, barText)
    }

    /** A plain code is read in groups, as a message shows it: 481 516. What is pasted stays the bare digits. */
    private fun groupedCode(label: String): String {
        if (clipCode) return label
        val d = OneTimeCode.parse(label) ?: return label
        return when (d.length) {
            6 -> d.substring(0, 3) + " " + d.substring(3)
            8 -> d.substring(0, 4) + " " + d.substring(4)
            else -> d
        }
    }

    /** A clipboard: a board with its clip on top, in the icon stroke as set, [s] times the size on the pill. */
    private fun drawClipboard(c: Canvas, cx: Float, cy: Float, s: Float) {
        c.drawRoundRect(cx - dp(5f) * s, cy - dp(5.5f) * s, cx + dp(5f) * s, cy + dp(7f) * s, dp(2f) * s, dp(2f) * s, icon)
        c.drawRoundRect(cx - dp(2.6f) * s, cy - dp(7.5f) * s, cx + dp(2.6f) * s, cy - dp(4f) * s, dp(1.4f) * s, dp(1.4f) * s, icon)
    }

    private fun pillFill(alpha: Int, pressed: Boolean): Int {
        val base = if (pressed) theme.pressedBar else theme.specialKey
        return (base and 0x00FFFFFF) or (alpha shl 24)
    }

    /** The idle search field of the emoji page: a lens and the hint at the left, on a full pill in a dark theme. */
    private fun drawSearchPill(c: Canvas) {
        rect.set(dp(10f), dp(7f), kbW - dp(10f), m.barH - dp(7f))
        fill.color = pillFill(theme.searchPillAlpha, barPressed == BAR_PILL)
        c.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, fill)
        val cy = m.barH / 2f
        drawLens(c, rect.left + dp(22f), cy)
        queryText.color = theme.subtleText
        c.drawText("Search Emoji", rect.left + dp(42f), cy - (queryText.ascent() + queryText.descent()) / 2f, queryText)
    }

    /** A magnifying glass about 16 dp across, centred on (cx, cy). */
    private fun drawLens(c: Canvas, cx: Float, cy: Float) {
        icon.color = theme.subtleText
        icon.strokeWidth = dp(1.8f)
        c.drawCircle(cx - dp(1.6f), cy - dp(1.6f), dp(6f), icon)
        c.drawLine(cx + dp(2.8f), cy + dp(2.8f), cx + dp(7.6f), cy + dp(7.6f), icon)
        icon.strokeWidth = dp(1.7f)
    }

    private fun searchPillRight() = kbW * 0.4f

    private fun drawSearchBar(c: Canvas) {
        val right = searchPillRight()
        rect.set(dp(10f), dp(7f), right, m.barH - dp(7f))
        fill.color = pillFill(150, false)
        c.drawRoundRect(rect, dp(10f), dp(10f), fill)
        val cy = m.barH / 2f
        val textMax = right - dp(10f) - dp(40f)
        if (searchQuery.isEmpty()) {
            queryText.color = theme.subtleText
            c.drawText("Search", dp(20f), cy - (queryText.ascent() + queryText.descent()) / 2f, queryText)
        } else {
            queryText.color = theme.text
            val shown = if (queryText.measureText(searchQuery) <= textMax) searchQuery
            else TextUtils.ellipsize(searchQuery, queryText, textMax, TextUtils.TruncateAt.START).toString()
            c.drawText(shown, dp(20f), cy - (queryText.ascent() + queryText.descent()) / 2f, queryText)
        }
        // close button
        val cx = right - dp(17f)
        fill.color = if (barPressed == BAR_CLOSE) theme.text else theme.subtleText
        c.drawCircle(cx, cy, dp(9f), fill)
        icon.color = theme.specialKey
        icon.strokeWidth = dp(1.6f)
        c.drawLine(cx - dp(3.2f), cy - dp(3.2f), cx + dp(3.2f), cy + dp(3.2f), icon)
        c.drawLine(cx - dp(3.2f), cy + dp(3.2f), cx + dp(3.2f), cy - dp(3.2f), icon)
        icon.strokeWidth = dp(1.7f)
        // The caret, so it is plain the box is waiting for letters.
        fill.color = theme.accentInk
        val caretX = dp(20f) + minOf(queryText.measureText(searchQuery), textMax) + dp(1f)
        c.drawRect(caretX, cy - dp(9f), caretX + dp(1.5f), cy + dp(9f), fill)
        // matches: a row to slide through
        val rx = resultsLeft()
        val cell = searchCell()
        if (searchResults.isEmpty()) {
            barText.color = theme.subtleText
            drawCentered(c, if (searchQuery.isEmpty()) "Type to find an emoji" else "No emoji found", (rx + kbW) / 2f, cy, barText)
            return
        }
        c.save()
        c.clipRect(rx, 0f, kbW, m.barH)
        val first = Math.floor((searchScroll / cell).toDouble()).toInt().coerceAtLeast(0)
        val last = minOf(searchResults.size - 1, Math.ceil(((searchScroll + kbW - rx) / cell).toDouble()).toInt())
        for (i in first..last) {
            val left = rx + cell * i - searchScroll
            if (barPressed == BAR_RESULT0 + i) {
                rect.set(left + dp(2f), dp(4f), left + cell - dp(2f), m.barH - dp(4f))
                fill.color = theme.pressedBar
                c.drawRoundRect(rect, dp(8f), dp(8f), fill)
            }
            grid.drawGlyph(c, searchResults[i], left + cell / 2f, cy)
        }
        c.restore()
    }

    private fun searchCell() = dp(SEARCH_CELL_DP)
    private fun resultsLeft() = searchPillRight() + dp(8f)
    private fun maxSearchScroll() = (searchResults.size * searchCell() - (kbW - resultsLeft() - dp(4f))).coerceAtLeast(0f)

    private fun barTargetAt(x: Float): Int = when {
        autofillCovers -> -1
        keySet.pad -> if (padPillHit(x)) BAR_CLIP else -1
        searchMode -> {
            val right = searchPillRight()
            val rx = resultsLeft()
            when {
                x >= right - dp(36f) && x <= right + dp(4f) -> BAR_CLOSE
                x >= rx -> {
                    val i = Math.floor(((x - rx + searchScroll) / searchCell()).toDouble()).toInt()
                    if (i in 0 until searchResults.size) BAR_RESULT0 + i else -1
                }
                else -> -1
            }
        }
        page == Page.EMOJI -> BAR_PILL
        languagePill -> -1
        else -> {
            if (micInBar && x >= kbW - barMicW()) BAR_MIC else {
                val slot = (x / barSlotW()).toInt().coerceIn(0, 2)
                if (slot == 2 && clipLabel != null) BAR_CLIP else if (suggestions[slot] != null) slot else -1
            }
        }
    }

    // ---- keys ----

    private fun keyFill(k: Key, pressed: Boolean): Int = when {
        k.kind == KeyKind.RETURN && returnAccent -> if (pressed) theme.accentPressed else theme.accent
        k.kind == KeyKind.SHIFT && shiftState == Shift.LOCK -> if (pressed) theme.accentPressed else theme.accent
        k.kind == KeyKind.SHIFT && shiftState != Shift.OFF -> if (pressed) theme.specialKey else theme.shiftOnKey
        k.kind == KeyKind.CHAR -> if (pressed && !showsBubble(k)) theme.specialKey else theme.letterKey
        k.kind == KeyKind.SPACE -> if (pressed && !cursorActive) theme.specialKey else theme.letterKey
        else -> if (pressed) theme.letterKey else theme.specialKey
    }

    private fun drawKey(c: Canvas, k: Key, pressed: Boolean) {
        val cx = k.x + k.w / 2f
        val cy = k.y + k.h / 2f
        if (k.kind == KeyKind.TAB) {
            val tab = Layouts.EMOJI_TABS.indexOf(k.label)
            drawTabIcon(c, tab, cx, cy, tab == grid.currentSection())
            return
        }
        // A pad's delete, and the emoji page's ABC and delete, are only their glyphs, straight on the backdrop.
        val flat = (keySet.pad && k.kind == KeyKind.DELETE) ||
            (scrollPage && (k.kind == KeyKind.DELETE || k.kind == KeyKind.MODE_ABC))
        if (flat) {
            if (pressed && !(keySet.pad && k.kind == KeyKind.DELETE)) {
                fill.color = theme.specialKey
                c.drawRoundRect(k.x, k.y, k.x + k.w, k.y + k.h, radius, radius, fill)
            }
        } else {
            fill.color = theme.keyShadow
            c.drawRoundRect(k.x, k.y + shadowDy, k.x + k.w, k.y + k.h + shadowDy, radius, radius, fill)
            fill.color = keyFill(k, pressed)
            c.drawRoundRect(k.x, k.y, k.x + k.w, k.y + k.h, radius, radius, fill)
            if (theme.outline != 0) {
                icon.color = theme.outline
                icon.strokeWidth = dp(1.5f)
                c.drawRoundRect(k.x, k.y, k.x + k.w, k.y + k.h, radius, radius, icon)
                icon.strokeWidth = dp(1.7f)
            }
        }
        if (cursorActive) return // keys go blank while the space bar is a trackpad
        when (k.kind) {
            KeyKind.CHAR -> {
                if (keySet.kind == FieldKind.PHONE && k.label[0].isDigit()) {
                    letterText.color = theme.text
                    hintText.color = theme.text
                    drawCentered(c, k.label, cx, cy - dp(6f), letterText)
                    drawCentered(c, k.hint, cx, cy + dp(13f), hintText)
                } else if (k.label.length > 1) {
                    labelText.color = theme.text
                    drawLabel(c, k.label, k, cx, cy)
                } else {
                    val letter = k.label[0].isLetter()
                    val upper = shiftState != Shift.OFF && letter
                    val paint = if (letter && !upper || keySet.pad) letterText else upperText
                    paint.color = theme.text
                    // Lower-case letters sit a touch high so their x-height looks centred.
                    drawCentered(c, if (upper) k.labelUpper else k.label, cx, if (paint === letterText && !keySet.pad) cy - dp(1.5f) else cy, paint)
                }
            }
            KeyKind.SHIFT -> drawShift(c, cx, cy, pressed)
            KeyKind.DELETE -> drawDelete(c, cx, cy, pressed)
            KeyKind.GLOBE -> drawGlobe(c, cx, cy, dp(9f))
            KeyKind.EMOJI -> drawSmiley(c, cx, cy, keyFill(k, pressed))
            KeyKind.SPACE, KeyKind.MODE_NUM, KeyKind.MODE_ABC, KeyKind.MODE_SYM, KeyKind.RETURN -> {
                labelText.color = if (k.kind == KeyKind.RETURN && returnAccent) theme.onAccent else theme.text
                drawLabel(c, when (k.kind) { KeyKind.RETURN -> returnLabel; KeyKind.SPACE -> spaceLabel; else -> k.label }, k, cx, cy)
            }
            else -> {}
        }
    }

    /** A microphone: a capsule, the cradle round it and a stand. */
    private fun drawMic(c: Canvas, cx: Float, cy: Float) {
        icon.color = theme.text
        icon.strokeWidth = dp(1.6f)
        c.drawRoundRect(cx - dp(3.6f), cy - dp(9.5f), cx + dp(3.6f), cy + dp(1.7f), dp(3.6f), dp(3.6f), icon)
        rect.set(cx - dp(7f), cy - dp(5.5f), cx + dp(7f), cy + dp(7.5f))
        c.drawArc(rect, 10f, 160f, false, icon)
        c.drawLine(cx, cy + dp(7.5f), cx, cy + dp(10f), icon)
        c.drawLine(cx - dp(3.4f), cy + dp(10f), cx + dp(3.4f), cy + dp(10f), icon)
        icon.strokeWidth = dp(1.7f)
    }

    /** A cog: a ring with eight teeth. */
    private fun drawGear(c: Canvas, cx: Float, cy: Float, color: Int) {
        icon.color = color
        val inner = dp(6.2f)
        val outer = dp(9.2f)
        path.reset()
        for (i in 0 until 8) {
            val a = Math.toRadians(i * 45.0)
            val cos = Math.cos(a).toFloat()
            val sin = Math.sin(a).toFloat()
            path.moveTo(cx + cos * inner, cy + sin * inner)
            path.lineTo(cx + cos * outer, cy + sin * outer)
        }
        icon.strokeWidth = dp(2.8f)
        c.drawPath(path, icon)
        icon.strokeWidth = dp(1.6f)
        c.drawCircle(cx, cy, inner, icon)
        c.drawCircle(cx, cy, dp(2.6f), icon)
        icon.strokeWidth = dp(1.7f)
    }

    /** A word on a key, made smaller when the key is too narrow for it (one-handed on a small phone: "123" on 26 dp). */
    private fun drawLabel(c: Canvas, s: String, k: Key, cx: Float, cy: Float) {
        val base = dp(LABEL_DP)
        labelText.textSize = base
        labelText.textSize = Layouts.fitTextSize(base, labelText.measureText(s), k.w - dp(6f))
        drawCentered(c, s, cx, cy, labelText)
        labelText.textSize = base
    }

    /** A key pops up a bubble when pressed; keys without one (".com") darken instead. */
    private fun showsBubble(k: Key) = previewOn && !keySet.pad && k.label.length == 1

    /**
     * The emoji tabs as line icons about 18 dp across: clock, face, bear, burger, ball, car, bulb, heart, flag. The
     * open section's is lit, the rest are dimmer.
     */
    private fun drawTabIcon(c: Canvas, tab: Int, cx: Float, cy: Float, selected: Boolean) {
        val u = density
        val tone = if (selected) (theme.text and 0x00FFFFFF) or (0xD0 shl 24) else (theme.subtleText and 0x00FFFFFF) or (0xB8 shl 24)
        icon.color = tone
        icon.strokeWidth = 1.6f * u
        fill.color = tone
        path.reset()
        when (tab) {
            0 -> {
                c.drawCircle(cx, cy, 8.5f * u, icon)
                c.drawLine(cx, cy, cx, cy - 5f * u, icon)
                c.drawLine(cx, cy, cx + 3.8f * u, cy + 2.2f * u, icon)
            }
            1 -> {
                c.drawCircle(cx, cy, 8.5f * u, icon)
                c.drawCircle(cx - 3f * u, cy - 2.2f * u, 1.1f * u, fill)
                c.drawCircle(cx + 3f * u, cy - 2.2f * u, 1.1f * u, fill)
                path.moveTo(cx - 4.2f * u, cy + 2f * u)
                path.quadTo(cx, cy + 6.4f * u, cx + 4.2f * u, cy + 2f * u)
                c.drawPath(path, icon)
            }
            2 -> {
                // Head, then only the outer part of each ear so the strokes do not cross.
                c.drawCircle(cx, cy + u, 7.5f * u, icon)
                rect.set(cx - 8.2f * u, cy - 7.9f * u, cx - 2.8f * u, cy - 2.5f * u)
                c.drawArc(rect, 112f, 232f, false, icon)
                rect.set(cx + 2.8f * u, cy - 7.9f * u, cx + 8.2f * u, cy - 2.5f * u)
                c.drawArc(rect, 196f, 232f, false, icon)
                c.drawCircle(cx - 2.8f * u, cy - 0.6f * u, 1f * u, fill)
                c.drawCircle(cx + 2.8f * u, cy - 0.6f * u, 1f * u, fill)
                c.drawCircle(cx, cy + 3.4f * u, 1.3f * u, fill)
            }
            3 -> {
                rect.set(cx - 8f * u, cy - 9f * u, cx + 8f * u, cy + 5f * u)
                path.arcTo(rect, 180f, 180f)
                path.close()
                c.drawPath(path, icon)
                c.drawLine(cx - 8f * u, cy + 1.5f * u, cx + 8f * u, cy + 1.5f * u, icon)
                c.drawRoundRect(cx - 8f * u, cy + 4.5f * u, cx + 8f * u, cy + 8f * u, 1.8f * u, 1.8f * u, icon)
            }
            4 -> {
                c.drawCircle(cx, cy, 8.5f * u, icon)
                c.drawLine(cx, cy - 8.5f * u, cx, cy + 8.5f * u, icon)
                c.drawLine(cx - 8.5f * u, cy, cx + 8.5f * u, cy, icon)
                path.moveTo(cx - 6f * u, cy - 6f * u)
                path.quadTo(cx - 2.4f * u, cy, cx - 6f * u, cy + 6f * u)
                path.moveTo(cx + 6f * u, cy - 6f * u)
                path.quadTo(cx + 2.4f * u, cy, cx + 6f * u, cy + 6f * u)
                c.drawPath(path, icon)
            }
            5 -> {
                path.moveTo(cx - 6.5f * u, cy - 1.5f * u)
                path.lineTo(cx - 5f * u, cy - 7f * u)
                path.lineTo(cx + 5f * u, cy - 7f * u)
                path.lineTo(cx + 6.5f * u, cy - 1.5f * u)
                c.drawPath(path, icon)
                c.drawRoundRect(cx - 8.5f * u, cy - 1.5f * u, cx + 8.5f * u, cy + 5f * u, 2.5f * u, 2.5f * u, icon)
                c.drawCircle(cx - 5f * u, cy + 1.8f * u, 1.2f * u, fill)
                c.drawCircle(cx + 5f * u, cy + 1.8f * u, 1.2f * u, fill)
                c.drawLine(cx - 6f * u, cy + 5f * u, cx - 6f * u, cy + 7.8f * u, icon)
                c.drawLine(cx + 6f * u, cy + 5f * u, cx + 6f * u, cy + 7.8f * u, icon)
            }
            6 -> {
                rect.set(cx - 6f * u, cy - 8.5f * u, cx + 6f * u, cy + 3.5f * u)
                path.arcTo(rect, 135f, 270f)
                path.lineTo(cx + 2.6f * u, cy + 4.5f * u)
                path.lineTo(cx - 2.6f * u, cy + 4.5f * u)
                path.close()
                c.drawPath(path, icon)
                c.drawLine(cx - 2f * u, cy + 7.2f * u, cx + 2f * u, cy + 7.2f * u, icon)
            }
            7 -> {
                path.moveTo(cx, cy + 7.5f * u)
                path.cubicTo(cx - 11f * u, cy - u, cx - 5f * u, cy - 10f * u, cx, cy - 4f * u)
                path.cubicTo(cx + 5f * u, cy - 10f * u, cx + 11f * u, cy - u, cx, cy + 7.5f * u)
                c.drawPath(path, icon)
            }
            8 -> {
                c.drawLine(cx - 6f * u, cy - 8f * u, cx - 6f * u, cy + 8.5f * u, icon)
                path.moveTo(cx - 6f * u, cy - 7.5f * u)
                path.cubicTo(cx - 2f * u, cy - 9.5f * u, cx + 2f * u, cy - 5.5f * u, cx + 7f * u, cy - 7.5f * u)
                path.lineTo(cx + 7f * u, cy + 0.5f * u)
                path.cubicTo(cx + 2f * u, cy + 2.5f * u, cx - 2f * u, cy - 1.5f * u, cx - 6f * u, cy + 0.5f * u)
                path.close()
                c.drawPath(path, icon)
            }
        }
        icon.strokeWidth = dp(1.7f)
    }

    private fun drawTabHighlight(c: Canvas) {
        val tabs = rows.lastOrNull() ?: return
        val k = tabs.getOrNull(1 + grid.currentSection()) ?: return
        fill.color = (theme.accent and 0x00FFFFFF) or (70 shl 24)
        c.drawCircle(k.x + k.w / 2f, k.y + k.h / 2f, minOf(k.w, k.h) / 2f - dp(1f), fill)
    }

    private fun drawCentered(c: Canvas, s: String, cx: Float, cy: Float, p: Paint) {
        c.drawText(s, cx, cy - (p.ascent() + p.descent()) / 2f, p)
    }

    // Icons are drawn from a few lines so they cost no assets.
    private fun drawShift(c: Canvas, cx: Float, cy0: Float, pressed: Boolean) {
        val s = dp(9f)
        val cy = cy0 + 0.075f * s // the arrow spans -s..0.85s, so this puts its middle on the key's
        path.reset()
        path.moveTo(cx, cy - s)
        path.lineTo(cx + s, cy - 0.1f * s)
        path.lineTo(cx + 0.5f * s, cy - 0.1f * s)
        path.lineTo(cx + 0.5f * s, cy + 0.85f * s)
        path.lineTo(cx - 0.5f * s, cy + 0.85f * s)
        path.lineTo(cx - 0.5f * s, cy - 0.1f * s)
        path.lineTo(cx - s, cy - 0.1f * s)
        path.close()
        val glyph = when {
            shiftState == Shift.LOCK -> theme.onAccent
            shiftState == Shift.OFF || pressed -> theme.text
            else -> theme.shiftOnGlyph
        }
        icon.color = glyph
        icon.style = if (shiftState != Shift.OFF) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        c.drawPath(path, icon)
        icon.style = Paint.Style.STROKE
        if (shiftState == Shift.LOCK) {
            fill.color = glyph
            c.drawRoundRect(cx - dp(5f), cy + dp(11.5f), cx + dp(5f), cy + dp(13.8f), dp(1f), dp(1f), fill)
        }
    }

    /**
     * The delete glyph in its own 800-unit box (stroke 50): a rounded tag pointing left with a cross. Built once; drawing
     * scales the canvas, so the stroke follows. The outer box is 675 units wide, which is 24 dp.
     */
    private val deleteGlyph = Path().apply {
        moveTo(285f, 190f); lineTo(635f, 190f); quadTo(700f, 190f, 700f, 255f)
        lineTo(700f, 545f); quadTo(700f, 610f, 635f, 610f); lineTo(285f, 610f)
        quadTo(240f, 610f, 205f, 565f); lineTo(90f, 425f); quadTo(65f, 400f, 90f, 375f)
        lineTo(205f, 235f); quadTo(240f, 190f, 285f, 190f); close()
    }

    /** An outline while resting; held down it fills in and the cross takes the key's colour. */
    private fun drawDelete(c: Canvas, cx: Float, cy: Float, pressed: Boolean) {
        val s = dp(24f) / 675f
        c.save()
        c.translate(cx, cy)
        c.scale(s, s)
        c.translate(-387.5f, -400f)
        icon.color = theme.text
        icon.strokeWidth = 50f
        if (pressed) icon.style = Paint.Style.FILL_AND_STROKE
        c.drawPath(deleteGlyph, icon)
        icon.style = Paint.Style.STROKE
        if (pressed) icon.color = if (keySet.pad) theme.background else theme.letterKey
        c.drawLine(366f, 296f, 566f, 498f, icon)
        c.drawLine(566f, 296f, 366f, 498f, icon)
        c.restore()
        icon.strokeWidth = dp(1.7f)
    }

    private fun drawGlobe(c: Canvas, cx: Float, cy: Float, r: Float, color: Int = theme.text) {
        icon.color = color
        val u = r / dp(9f)
        c.drawCircle(cx, cy, r, icon)
        rect.set(cx - dp(4f) * u, cy - r, cx + dp(4f) * u, cy + r)
        c.drawOval(rect, icon)
        c.drawLine(cx - r, cy, cx + r, cy, icon)
        c.drawLine(cx - dp(7f) * u, cy - dp(4.5f) * u, cx + dp(7f) * u, cy - dp(4.5f) * u, icon)
        c.drawLine(cx - dp(7f) * u, cy + dp(4.5f) * u, cx + dp(7f) * u, cy + dp(4.5f) * u, icon)
    }

    /**
     * The emoji key's face: an outlined circle, two dot eyes and a wide open smile with a band of teeth (the band takes
     * the key's own colour). Sizes are taken from the reference glyph: 21 dp across, 1.25 dp line.
     */
    private fun drawSmiley(c: Canvas, cx: Float, cy: Float, keyColor: Int) {
        icon.color = theme.text
        icon.strokeWidth = dp(1.25f)
        c.drawCircle(cx, cy, dp(9.9f), icon)
        icon.strokeWidth = dp(1.7f)
        fill.color = theme.text
        c.drawCircle(cx - dp(3.5f), cy - dp(2.7f), dp(1f), fill)
        c.drawCircle(cx + dp(3.5f), cy - dp(2.7f), dp(1f), fill)
        path.reset()
        path.moveTo(cx - dp(6.2f), cy + dp(1f))
        path.lineTo(cx + dp(6.2f), cy + dp(1f))
        path.quadTo(cx + dp(6.2f), cy + dp(7f), cx, cy + dp(7f))
        path.quadTo(cx - dp(6.2f), cy + dp(7f), cx - dp(6.2f), cy + dp(1f))
        path.close()
        c.drawPath(path, fill)
        fill.color = keyColor
        rect.set(cx - dp(4.9f), cy + dp(2f), cx + dp(4.9f), cy + dp(3.7f))
        c.drawRect(rect, fill)
    }

    // ---- popups ----

    private fun bubbleBounds(k: Key, out: RectF) {
        val bw = k.w * 1.62f
        val bh = m.keyH * 1.2f
        val l = (k.x + k.w / 2f - bw / 2f).coerceIn(dp(2f), kbW - dp(2f) - bw)
        out.set(l, k.y - bh, l + bw, k.y + k.h)
    }

    /** The key bubble: a wide rounded cap above the key that narrows into the key itself. */
    private fun drawBubble(c: Canvas, k: Key) {
        bubbleBounds(k, rect)
        val l = rect.left
        val r = rect.right
        val top = rect.top
        val neck = k.y
        val bottom = k.y + k.h
        val kl = k.x
        val kr = k.x + k.w
        val rad = dp(10f)
        val kRad = dp(6f)
        val curve = m.keyH * 0.33f
        path.reset()
        path.moveTo(l + rad, top)
        path.lineTo(r - rad, top)
        path.quadTo(r, top, r, top + rad)
        path.lineTo(r, neck - dp(4f))
        path.cubicTo(r, neck + dp(4f), kr, neck - dp(2f), kr, neck + curve)
        path.lineTo(kr, bottom - kRad)
        path.quadTo(kr, bottom, kr - kRad, bottom)
        path.lineTo(kl + kRad, bottom)
        path.quadTo(kl, bottom, kl, bottom - kRad)
        path.lineTo(kl, neck + curve)
        path.cubicTo(kl, neck - dp(2f), l, neck + dp(4f), l, neck - dp(4f))
        path.lineTo(l, top + rad)
        path.quadTo(l, top, l + rad, top)
        path.close()
        fill.color = theme.keyShadow
        c.save(); c.translate(0f, shadowDy); c.drawPath(path, fill); c.restore()
        fill.color = theme.letterKey
        c.drawPath(path, fill)
        bubbleText.color = theme.text
        val label = if (shiftState != Shift.OFF && k.label[0].isLetter()) k.labelUpper else k.label
        drawCentered(c, label, (l + r) / 2f, top + (neck - top) * 0.52f, bubbleText)
    }

    /**
     * The strip's rounded box and the key under it as one outline: down the side the strip is flush with, and around the
     * key with a soft curve where the strip's underside meets it on the other side. (The path is shared scratch.)
     */
    private fun stripPath(box: RectF, k: Key) {
        val l = box.left; val t = box.top; val r = box.right; val b = box.bottom
        val kl = k.x; val kr = k.x + k.w; val kb = k.y + k.h
        val rad = dp(10f); val kRad = dp(6f); val f = dp(8f)
        path.reset()
        path.moveTo(l + rad, t)
        path.lineTo(r - rad, t)
        path.quadTo(r, t, r, t + rad)
        path.lineTo(r, b - rad)
        if (r - kr >= f + rad) { path.quadTo(r, b, r - rad, b); path.lineTo(kr + f, b); path.quadTo(kr, b, kr, b + f) }
        else path.cubicTo(r, b, kr, b, kr, b + f)
        path.lineTo(kr, kb - kRad); path.quadTo(kr, kb, kr - kRad, kb)
        path.lineTo(kl + kRad, kb); path.quadTo(kl, kb, kl, kb - kRad)
        path.lineTo(kl, b + f)
        if (kl - l >= f + rad) { path.quadTo(kl, b, kl - f, b); path.lineTo(l + rad, b); path.quadTo(l, b, l, b - rad) }
        else path.cubicTo(kl, b, l, b, l, b - rad)
        path.lineTo(l, t + rad)
        path.quadTo(l, t, l + rad, t)
        path.close()
    }

    private fun drawAltStrip(c: Canvas, p: Ptr) {
        val chars = p.alt ?: return
        val k = p.anchor
        val n = chars.size
        val h = m.keyH * 1.15f
        val top = Layouts.popupTop(k.y, h, dp(7f), 0f)
        rect.set(p.altLeft - dp(4f), top, p.altLeft + n * p.altCell + dp(4f), top + h)
        if (rect.bottom <= k.y - dp(2f)) {
            // Room above the key: the strip and the key become one shape, like the key bubble.
            stripPath(rect, k)
            fill.color = theme.keyShadow
            c.save(); c.translate(0f, shadowDy); c.drawPath(path, fill); c.restore()
            fill.color = theme.letterKey
            c.drawPath(path, fill)
        } else {
            fill.color = theme.keyShadow
            c.drawRoundRect(rect.left, rect.top + shadowDy, rect.right, rect.bottom + shadowDy, dp(10f), dp(10f), fill)
            fill.color = theme.letterKey
            c.drawRoundRect(rect, dp(10f), dp(10f), fill)
        }
        for (cell in 0 until n) {
            val idx = if (p.altRtl) n - 1 - cell else cell
            val cx = p.altLeft + cell * p.altCell + p.altCell / 2f
            if (idx == p.altIndex) {
                fill.color = theme.accent
                c.drawRoundRect(p.altLeft + cell * p.altCell + dp(1f), top + dp(4f), p.altLeft + (cell + 1) * p.altCell - dp(1f), top + h - dp(4f), dp(7f), dp(7f), fill)
                altText.color = theme.onAccent
            } else altText.color = theme.text
            val items = p.altItems
            if (items != null) {
                when (items[idx]) {
                    ITEM_GLOBE -> drawGlobe(c, cx, top + h / 2f, dp(11f), altText.color)
                    ITEM_SETTINGS -> drawGear(c, cx, top + h / 2f, altText.color)
                    ITEM_CLIPBOARD -> {
                        icon.color = altText.color
                        icon.strokeWidth = dp(1.6f)
                        drawClipboard(c, cx, top + h / 2f, 1.25f)
                        icon.strokeWidth = dp(1.7f)
                    }
                    else -> drawHandIcon(c, cx, top + h / 2f, items[idx], altText.color)
                }
                continue
            }
            val s = chars[idx]
            val paint = if (p.altSmall) altSmallText.also { it.color = altText.color } else altText
            drawCentered(c, if (!p.altEmoji && shiftState != Shift.OFF && s.length == 1) Layouts.lettersFor(keySet, lang).upper(s) else s, cx, top + h / 2f, paint)
        }
    }

    /** A small keyboard pushed to one side with an arrow beside it, or a full one for normal typing. */
    private fun drawHandIcon(c: Canvas, cx: Float, cy: Float, mode: Int, color: Int) {
        val bw = if (mode == Hand.NONE) dp(27f) else dp(19f)
        val l = when (mode) {
            Hand.LEFT -> cx - dp(14.5f)
            Hand.RIGHT -> cx + dp(14.5f) - bw
            else -> cx - bw / 2f
        }
        icon.color = color
        icon.strokeWidth = dp(1.5f)
        c.drawRoundRect(l, cy - dp(8.5f), l + bw, cy + dp(8.5f), dp(3f), dp(3f), icon)
        c.drawLine(l + dp(5.5f), cy + dp(4.5f), l + bw - dp(5.5f), cy + dp(4.5f), icon)
        fill.color = color
        val dots = if (mode == Hand.NONE) 5 else 3
        val gap = (bw - dp(9f)) / (dots - 1)
        for (i in 0 until dots) {
            c.drawCircle(l + dp(4.5f) + i * gap, cy - dp(4f), dp(0.95f), fill)
            c.drawCircle(l + dp(4.5f) + i * gap, cy, dp(0.95f), fill)
        }
        if (mode != Hand.NONE) {
            val dir = if (mode == Hand.LEFT) 1f else -1f
            val ax = cx + dir * dp(11.5f)
            path.reset()
            path.moveTo(ax + dir * dp(1.6f), cy - dp(4f))
            path.lineTo(ax - dir * dp(1.6f), cy)
            path.lineTo(ax + dir * dp(1.6f), cy + dp(4f))
            c.drawPath(path, icon)
        }
        icon.strokeWidth = dp(1.7f)
    }

    /** The glide trail: a soft wide stroke under a solid thin one (the accent ink at full strength), plus a dot under the finger. */
    private fun drawTrail(c: Canvas, p: Ptr) {
        val n = p.gn
        if (n < 2) return
        val from = maxOf(0, n - TRAIL_POINTS)
        path.reset()
        path.moveTo(p.gx[from], p.gy[from])
        for (i in from + 1 until n - 1) path.quadTo(p.gx[i], p.gy[i], (p.gx[i] + p.gx[i + 1]) / 2f, (p.gy[i] + p.gy[i + 1]) / 2f)
        path.lineTo(p.gx[n - 1], p.gy[n - 1])
        trail.strokeWidth = dp(11f)
        trail.color = (theme.accentInk and 0x00FFFFFF) or (70 shl 24)
        c.drawPath(path, trail)
        trail.strokeWidth = dp(4.5f)
        trail.color = theme.accentInk
        c.drawPath(path, trail)
        fill.color = (theme.text and 0x00FFFFFF) or (60 shl 24)
        c.drawCircle(p.gx[n - 1], p.gy[n - 1], dp(14f), fill)
    }

    // ------------------------------------------------------------------ touch

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (scrollPage) {
            val vt = velocity ?: VelocityTracker.obtain().also { velocity = it }
            vt.addMovement(e)
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                down(e.getPointerId(i), e.getX(i) - kbLeft, e.getY(i))
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) move(e.getPointerId(i), e.getX(i) - kbLeft, e.getY(i))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                up(e.getPointerId(i), e.getX(i) - kbLeft, e.getY(i), cancel = false)
            }
            MotionEvent.ACTION_CANCEL -> for (i in 0 until e.pointerCount) up(e.getPointerId(i), e.getX(i) - kbLeft, e.getY(i), cancel = true)
        }
        return true
    }

    private fun down(id: Int, x: Float, y: Float) {
        val p = ptrs.getOrNull(id) ?: return
        cancelTimers(p)
        p.reset()
        p.active = true
        p.downX = x
        p.downY = y
        p.lastX = x
        p.lastY = y
        if (handNow != Hand.NONE && (x < 0f || x >= kbW)) { // beside the keys there is only the arrow
            p.arrow = true
            arrowPressed = true
            invalidate()
            return
        }
        // Beside a centred keyboard there is nothing: only a few dp past its edge still reach the edge keys.
        if (wide && (x < -dp(SIDE_SLOP_DP) || x > kbW + dp(SIDE_SLOP_DP))) { p.active = false; return }
        // Glide typing is for one finger on its own: a second finger cancels it, and a finger that lands while another
        // is down (two-thumb typing) can never start one.
        p.noGlide = ptrs.any { it !== p && it.active }
        for (o in ptrs) if (o !== p && o.active) {
            if (o.glide) cancelGlide(o) else { o.noGlide = true; releaseEarly(o) }
        }
        when {
            page == Page.CLIPBOARD && y < gridBottom -> clipDown(p, x, y)
            y < m.barH && (!keySet.pad || padPillHit(x)) -> {
                p.barTarget = barTargetAt(x)
                if (p.barTarget >= 0) { barPressed = p.barTarget; invalidate() }
                if (p.barTarget == BAR_CLIP) handler.postDelayed(p.longRun, LONG_PRESS_MS)
            }
            page == Page.EMOJI && y < gridBottom -> gridDown(p, x, y)
            else -> keyDown(p, x, y)
        }
    }

    /**
     * Two-thumb typing overlaps: the next finger often lands before the last one lifts, and sometimes lifts first too.
     * A letter or space still held when another finger comes down is typed there and then, so the text keeps the order
     * the keys were pressed in. Keys that act on release for a reason (shift, page keys, an open strip) are left alone.
     */
    private fun releaseEarly(o: Ptr) {
        val k = o.key ?: return
        if (o.alt != null || o.cursorMode || o.longFired || o.slideFrom >= 0) return
        if (k.kind != KeyKind.CHAR && k.kind != KeyKind.SPACE) return
        cancelTimers(o)
        keyUp(o, k, cancel = false)
        o.reset()
    }

    private fun keyDown(p: Ptr, x: Float, y: Float) {
        val k = keyAt(x, y) ?: return
        p.key = k
        k.pressed = true
        // Below the keys the system may yet take the touch for a home swipe (and cancel it), so nothing happens there
        // until the finger lifts or holds still.
        p.deferred = Strip.zone(y, m.totalHeight, dp(Strip.SLOP_DP)) == Strip.Zone.SLOP
        if (!p.deferred) downEffects(p, k)
        when (k.kind) {
            KeyKind.DELETE -> handler.postDelayed(p.repeatRun, REPEAT_START_MS)
            KeyKind.SPACE, KeyKind.GLOBE -> handler.postDelayed(p.longRun, LONG_PRESS_MS)
            KeyKind.EMOJI -> handler.postDelayed(p.longRun, LONG_PRESS_MS)
            KeyKind.CHAR -> {
                if (k.alts.isNotEmpty()) handler.postDelayed(p.longRun, LONG_PRESS_MS)
                if (canGlide(p)) addPoint(p, x, y)
            }
            KeyKind.SHIFT -> chord.shiftDown()
            else -> {}
        }
        invalidate()
    }

    private fun gridDown(p: Ptr, x: Float, y: Float) {
        scroller.forceFinished(true)
        p.grid = true
        p.emoji = grid.emojiAt(x, y)
        val e = p.emoji ?: return
        // No tick yet: this may be the start of a scroll. The tick comes with the pick (or the skin tone strip).
        if (e.variants.isNotEmpty()) handler.postDelayed(p.longRun, LONG_PRESS_MS)
    }

    private fun clipDown(p: Ptr, x: Float, y: Float) {
        if (ptrs.any { it !== p && it.active && it.clip }) return // one finger works the list at a time
        scroller.forceFinished(true)
        p.clip = true
        clipPage.down(x, y)
        invalidate()
    }

    private fun clipUp(id: Int, cancel: Boolean) {
        val part = clipPage.up(cancel)
        val row = clipPage.actionRow
        if (clipPage.scrolled) {
            val vt = velocity
            if (vt != null) {
                vt.computeCurrentVelocity(1000, maxFling)
                scroller.fling(0, clipPage.scrollY.toInt(), 0, (-vt.getYVelocity(id)).toInt(), 0, 0, 0, clipPage.maxScroll().toInt())
            }
            nodesChanged()
        }
        if (part != ClipboardPage.NONE) clipAct(part, row)
        velocity?.clear()
        invalidate()
    }

    /** What a tap on the page does, from a finger or a screen reader. False when there was nothing to do. */
    private fun clipAct(part: Int, row: Int): Boolean {
        val host = clipboardHost ?: return false
        val clip = clips.getOrNull(row)
        when {
            part == ClipboardPage.CLEAR -> host.clear()
            clip == null -> return false
            part == ClipboardPage.BODY -> {
                if (!host.pick(clip.id)) return false
                setPage(Page.LETTERS)
            }
            part == ClipboardPage.PIN -> if (!host.togglePin(clip.id)) clipNotice(ClipboardPage.PIN_FULL)
            part == ClipboardPage.DELETE -> host.remove(clip.id)
            else -> return false
        }
        buzz(Tap.LETTER)
        click(ClickSynth.LETTER)
        if (page == Page.CLIPBOARD) reloadClips()
        return true
    }

    /** A short message in the header, spoken too for a screen reader, that goes by itself. */
    @Suppress("DEPRECATION") // an announcement event is still how a screen reader is told something that is not a node
    private fun clipNotice(text: String) {
        clipPage.notice = text
        handler.removeCallbacks(endClipNotice)
        handler.postDelayed(endClipNotice, NOTICE_MS)
        if (a11y?.isEnabled != true) return
        val parent = parent ?: return
        val e = AccessibilityEvent(AccessibilityEvent.TYPE_ANNOUNCEMENT)
        onInitializeAccessibilityEvent(e)
        e.text.add(text)
        parent.requestSendAccessibilityEvent(this, e)
    }

    private fun move(id: Int, x: Float, y: Float) {
        val p = ptrs.getOrNull(id) ?: return
        if (!p.active || p.arrow) return
        if (p.grid) { gridMove(p, x); return }
        if (p.clip) { if (clipPage.move(x, y)) invalidate(); return }
        if (p.barTarget >= BAR_RESULT0) { searchDrag(p, x); return }
        if (p.cursorMode) {
            p.pad.move(x - p.lastX, y - p.lastY)
            p.lastX = x
            p.lastY = y
            if (p.pad.steps != 0) callbacks?.onCursorMove(p.pad.steps)
            if (p.pad.lines != 0) {
                if (debug) Log.d(TAG, "trackpad: lines=${p.pad.lines}")
                callbacks?.onCursorMoveLines(p.pad.lines)
            }
            return
        }
        // Followed while the key is held, so the trackpad starts from where the finger is when the hold turns into it.
        p.lastX = x
        p.lastY = y
        val chars = p.alt
        if (chars != null) {
            val items = p.altItems
            val idx = if (items != null) stripChoice(p, items, x, y) else {
                val cell = ((x - p.altLeft) / p.altCell).toInt().coerceIn(0, chars.size - 1)
                if (p.altRtl) chars.size - 1 - cell else cell
            }
            if (idx != p.altIndex) { p.altIndex = idx; invalidate() }
            return
        }
        if (p.glide) {
            addPoint(p, x, y)
            val now = SystemClock.uptimeMillis()
            if (now - p.lastProgress >= GLIDE_PROGRESS_MS) {
                p.lastProgress = now
                callbacks?.onGlideProgress(p.gx, p.gy, p.gn, glideGeo)
            }
            invalidate()
            return
        }
        if (p.slideFrom >= 0) { slideMove(p, x, y); return }
        val k = p.key ?: return
        if (k.kind == KeyKind.DELETE) { deleteMove(p, x, y); return }
        if (k.kind == KeyKind.TAB) { tabMove(p, k, x); return }
        if (isPageKey(k)) {
            val moved = Math.hypot((x - p.downX).toDouble(), (y - p.downY).toDouble()) > touchSlop
            if (moved && canSlide()) keyAt(x, y)?.let { if (it !== k) startSlide(p, k, x, y) }
            return
        }
        if (k.kind != KeyKind.CHAR) return
        if (canGlide(p)) {
            addPoint(p, x, y)
            if (Math.hypot((x - p.downX).toDouble(), (y - p.downY).toDouble()) > k.w * GLIDE_START_DISTANCE || p.pathLen > k.w * GLIDE_START_PATH) {
                startGlide(p, k)
                return
            }
        }
        val nk = keyAt(x, y)
        if (nk != null && nk !== k && nk.kind == KeyKind.CHAR) {
            handler.removeCallbacks(p.longRun)
            k.pressed = false
            nk.pressed = true
            p.key = nk
            invalidate()
            if (nk.alts.isNotEmpty()) handler.postDelayed(p.longRun, LONG_PRESS_MS)
        }
    }

    /** A finger on a match in the bar: sliding it scrolls the matches, and only a tap that stays put picks one. */
    private fun searchDrag(p: Ptr, x: Float) {
        if (!p.dragging && Math.abs(x - p.downX) > touchSlop) {
            p.dragging = true
            barPressed = -1
        }
        if (p.dragging) {
            searchScroll = (searchScroll - (x - p.lastX)).coerceIn(0f, maxSearchScroll())
            invalidate()
        }
        p.lastX = x
    }

    private fun gridMove(p: Ptr, x: Float) {
        val chars = p.alt
        if (chars != null) {
            val cell = ((x - p.altLeft) / p.altCell).toInt().coerceIn(0, chars.size - 1)
            val idx = if (p.altRtl) chars.size - 1 - cell else cell
            if (idx != p.altIndex) { p.altIndex = idx; invalidate() }
            return
        }
        if (!p.dragging && Math.abs(x - p.downX) > touchSlop) {
            p.dragging = true
            handler.removeCallbacks(p.longRun)
        }
        if (p.dragging) {
            // One finger scrolls at a time; a second one dragging alongside would double the speed.
            if (scrollOwner == null) scrollOwner = p
            if (scrollOwner === p) { grid.scrollBy(p.lastX - x); invalidate() }
            p.lastX = x
        }
    }

    private fun up(id: Int, x: Float, y: Float, cancel: Boolean) {
        val p = ptrs.getOrNull(id) ?: return
        if (!p.active) return
        cancelTimers(p)
        val k = p.key
        when {
            p.arrow -> {
                arrowPressed = false
                if (!cancel && (x < 0f || x >= kbW)) chooseHand(Hand.NONE) else invalidate()
            }
            p.barTarget >= 0 -> barUp(p, x, y, cancel)
            p.grid -> gridUp(p, id, cancel)
            p.clip -> clipUp(id, cancel)
            p.glide -> {
                if (cancel) callbacks?.onGlideCancel()
                else callbacks?.onGlideEnd(p.gx, p.gy, p.gn, glideGeo)
                invalidate()
            }
            p.slideFrom >= 0 -> slideUp(p, cancel)
            p.reach -> { k?.pressed = false; callbacks?.onDeleteReachEnd(!cancel); invalidate() }
            k != null -> keyUp(p, k, cancel)
        }
        p.reset()
    }

    private fun barUp(p: Ptr, x: Float, y: Float, cancel: Boolean) {
        val target = p.barTarget
        barPressed = -1
        invalidate()
        if (cancel || y >= m.barH || p.dragging || p.longFired || barTargetAt(x) != target) return
        if (target in 0..2 || target == BAR_CLIP || target == BAR_MIC || target >= BAR_RESULT0) click(ClickSynth.LETTER)
        when {
            target == BAR_MIC -> callbacks?.onVoice()
            target in 0..2 -> callbacks?.onSuggestion(target)
            target == BAR_CLIP -> callbacks?.onPaste()
            target == BAR_PILL -> callbacks?.onEmojiSearch(true)
            target == BAR_CLOSE -> callbacks?.onEmojiSearch(false)
            target >= BAR_RESULT0 -> callbacks?.onEmojiResult(target - BAR_RESULT0)
        }
    }

    private fun gridUp(p: Ptr, id: Int, cancel: Boolean) {
        val chars = p.alt
        val e = p.emoji
        val scrolling = scrollOwner === p
        if (scrolling) scrollOwner = null
        when {
            cancel -> {}
            chars != null -> pickEmoji(chars[p.altIndex])
            p.dragging -> {
                val vt = velocity
                if (vt != null && scrolling) {
                    vt.computeCurrentVelocity(1000, maxFling)
                    scroller.fling(grid.scrollX.toInt(), 0, (-vt.getXVelocity(id)).toInt(), 0, 0, grid.maxScroll().toInt(), 0, 0)
                }
            }
            e != null -> pickEmoji(e.char)
        }
        velocity?.clear()
        invalidate()
    }

    /** One buzz of the chosen strength; if the phone has no usable motor control, the view's own key tap stands in. */
    private fun buzz(tap: Tap) {
        if (!hapticsOn) return
        val h = haptics ?: KeyHaptics(context).also { it.level = hapticLevel; haptics = it }
        if (!h.play(tap)) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun pickEmoji(s: String) {
        buzz(Tap.LETTER)
        click(ClickSynth.LETTER)
        callbacks?.onEmoji(s)
    }

    private fun keyUp(p: Ptr, k: Key, cancel: Boolean) {
        k.pressed = false
        val wasCursor = p.cursorMode
        val chars = p.alt
        if (!cancel && !p.downDone) downEffects(p, k)
        if (k.kind == KeyKind.SHIFT) { shiftUp(p, cancel); invalidate(); return }
        if (!cancel && !wasCursor) {
            when {
                // The emoji key's strip may have nothing chosen (let go at once, or off the strip): it just closes.
                chars != null -> p.altItems.let { items ->
                    if (items == null) typeText(chars[p.altIndex]) else items.getOrNull(p.altIndex)?.let { chooseItem(it) }
                }
                // A held space became the trackpad and a held globe opened the keyboard list: neither acts again.
                p.longFired && (k.kind == KeyKind.SPACE || k.kind == KeyKind.GLOBE) -> {}
                else -> perform(k)
            }
        }
        if (wasCursor) {
            cursorActive = ptrs.any { it !== p && it.active && it.cursorMode }
            layerDirty = true
        }
        invalidate()
    }

    /** What a key does when it is let go. Delete is the exception: it acts as it goes down (see [downEffects]). */
    private fun perform(k: Key) {
        val letters = k.kind == KeyKind.SPACE && pageReturn.space()
        if (k.kind != KeyKind.CHAR && k.kind != KeyKind.SPACE) pageReturn.reset()
        when (k.kind) {
            KeyKind.CHAR -> typeText(k.label)
            KeyKind.SHIFT -> callbacks?.onShift()
            KeyKind.SPACE -> {
                callbacks?.onSpace()
                if (letters) {
                    Trace.event { "page return: punctuation then space" }
                    backToLetters()
                }
            }
            KeyKind.RETURN -> callbacks?.onReturn()
            KeyKind.GLOBE -> callbacks?.onGlobe()
            KeyKind.EMOJI -> if (searchMode) callbacks?.onEmojiSearch(false) else setPage(Page.EMOJI)
            KeyKind.TAB -> scrollToTab(k)
            KeyKind.MODE_NUM, KeyKind.MODE_ABC, KeyKind.MODE_SYM -> setPage(pageOf(k.kind))
            else -> {}
        }
    }

    /** Text from a key. The first character typed while another finger holds shift starts a shift chord. */
    private fun typeText(s: String) {
        if (chord.charTyped()) {
            if (debug) Log.d(TAG, "typeText: shift hold starts")
            callbacks?.onShiftHold(true)
        }
        callbacks?.onText(s)
        if (page == Page.NUMBERS || page == Page.SYMBOLS) pageReturn.typed(s)
    }

    /**
     * Shift lifted. Without a chord it is a tap, as always. After a chord it restores the earlier shift state instead;
     * letters still held were typed during the hold, so they go in first, as capitals.
     */
    private fun shiftUp(p: Ptr, cancel: Boolean) {
        if (!cancel && chord.held) for (o in ptrs) if (o !== p && o.active) releaseEarly(o)
        when (chord.shiftUp(cancel)) {
            ShiftChord.TAP -> callbacks?.onShift()
            ShiftChord.END -> {
                if (debug) Log.d(TAG, "shiftUp: shift hold ends")
                callbacks?.onShiftHold(false)
            }
        }
    }

    private fun endChord() {
        if (chord.drop()) callbacks?.onShiftHold(false)
    }

    // ---- sliding off a page key ----

    private fun isPageKey(k: Key) = k.kind == KeyKind.MODE_NUM || k.kind == KeyKind.MODE_ABC || k.kind == KeyKind.MODE_SYM

    private fun pageOf(kind: KeyKind) = when (kind) {
        KeyKind.MODE_NUM -> Page.NUMBERS
        KeyKind.MODE_SYM -> Page.SYMBOLS
        else -> Page.LETTERS
    }

    /** The typing pages only: not the emoji page, the pads or emoji search. */
    private fun canSlide() = !searchMode && !keySet.pad && !scrollPage

    /**
     * The finger left the page key it pressed: open that page under it, without letting go. Releasing on a key of the
     * new page types it and comes back; a plain tap still just changes page.
     */
    private fun startSlide(p: Ptr, k: Key, x: Float, y: Float) {
        k.pressed = false
        val from = page
        // Other fingers belong to keys that are about to go; they are dropped quietly.
        for (o in ptrs) if (o !== p && o.active) {
            if (o.glide) callbacks?.onGlideCancel()
            if (o.key?.kind == KeyKind.SHIFT) endChord()
            cancelTimers(o)
            o.reset()
        }
        page = pageOf(k.kind)
        rows = buildRows()
        hasSpaceKey = rows.any { r -> r.any { it.kind == KeyKind.SPACE } }
        layoutKeys(width)
        layerDirty = true
        nodesChanged()
        p.slideFrom = from
        p.key = null
        slideMove(p, x, y)
        invalidate()
    }

    /** Only letters, digits, symbols and space are offered while sliding; other keys do nothing there. */
    private fun slideMove(p: Ptr, x: Float, y: Float) {
        val nk = keyAt(x, y)?.takeIf { it.kind == KeyKind.CHAR || it.kind == KeyKind.SPACE }
        if (nk === p.key) return
        p.key?.pressed = false
        nk?.pressed = true
        p.key = nk
        invalidate()
    }

    private fun slideUp(p: Ptr, cancel: Boolean) {
        val k = p.key
        k?.pressed = false
        if (!cancel && k != null) {
            feedback(k)
            if (k.kind == KeyKind.SPACE) callbacks?.onSpace() else typeText(k.label)
        }
        setPage(p.slideFrom)
    }

    private fun scrollToTab(k: Key, durationMs: Int = 260) {
        val tabs = rows.lastOrNull() ?: return
        val section = tabs.indexOf(k) - 1
        if (section !in 0 until EmojiGrid.SECTIONS) return
        val target = grid.sectionStartX(section)
        scroller.startScroll(grid.scrollX.toInt(), 0, (target - grid.scrollX).toInt(), 0, durationMs)
        postInvalidateOnAnimation()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            if (page == Page.CLIPBOARD) clipPage.scrollTo(scroller.currY.toFloat()) else grid.scrollX = scroller.currX.toFloat().coerceIn(0f, grid.maxScroll())
            postInvalidateOnAnimation()
        }
    }

    // ---- glide ----

    private fun canGlide(p: Ptr) = glideOn && !p.noGlide && page == Page.LETTERS && !searchMode && glideGeo.valid && callbacks != null

    private fun addPoint(p: Ptr, x: Float, y: Float) {
        if (p.gn > 0) {
            val dx = x - p.gx[p.gn - 1]
            val dy = y - p.gy[p.gn - 1]
            val d = Math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
            if (d < dp(1.5f)) return
            p.pathLen += d
        }
        if (p.gn == MAX_PATH) { // keep every second point so a long path still fits
            for (i in 0 until MAX_PATH / 2) { p.gx[i] = p.gx[2 * i]; p.gy[i] = p.gy[2 * i] }
            p.gn = MAX_PATH / 2
        }
        p.gx[p.gn] = x
        p.gy[p.gn] = y
        p.gn++
    }

    private fun startGlide(p: Ptr, k: Key) {
        cancelTimers(p)
        k.pressed = false
        p.glide = true
        p.lastProgress = SystemClock.uptimeMillis()
        callbacks?.onGlideProgress(p.gx, p.gy, p.gn, glideGeo)
        invalidate()
    }

    private fun cancelGlide(p: Ptr) {
        p.glide = false
        p.gn = 0
        p.pathLen = 0f
        p.noGlide = true
        callbacks?.onGlideCancel()
        invalidate()
    }

    // ---- timers ----

    private fun cancelTimers(p: Ptr) {
        handler.removeCallbacks(p.longRun)
        handler.removeCallbacks(p.repeatRun)
        handler.removeCallbacks(p.holdRun)
    }

    private fun setupStrip(p: Ptr, chars: List<String>, wanted: Float) {
        val a = p.anchor
        // Nine accents are wider than a one-handed keyboard on a narrow phone: the cells shrink until they fit.
        val cell = Layouts.stripCell(wanted, chars.size, kbW - dp(12f))
        p.alt = chars
        p.altIndex = 0
        p.altCell = cell
        p.altRtl = a.x + a.w / 2f > kbW / 2f
        val stripW = chars.size * cell
        // Flush with the key on the side it grows from, so the strip and the key read as one shape (see drawAltStrip).
        val raw = if (p.altRtl) a.x + a.w - dp(4f) - stripW else a.x + dp(4f)
        p.altLeft = Layouts.stripLeft(raw, stripW, kbW, dp(6f))
        p.longFired = true
        buzz(Tap.LONG)
        invalidate()
    }

    private fun onLongPress(p: Ptr) {
        if (!p.active) return
        if (p.barTarget == BAR_CLIP) { // holding the copied-text pill puts it away
            p.longFired = true
            barPressed = -1
            buzz(Tap.LONG)
            callbacks?.onClipDismiss()
            invalidate()
            return
        }
        if (p.grid) {
            val e = p.emoji ?: return
            grid.cellRect(p.downX, p.downY, rect)
            p.anchor.x = rect.left; p.anchor.y = rect.top; p.anchor.w = rect.width(); p.anchor.h = rect.height()
            p.altEmoji = true
            setupStrip(p, listOf(e.char) + e.variants, maxOf(dp(40f), rect.width()))
            return
        }
        val k = p.key ?: return
        p.downDone = true // a held key is no swipe; the long press gives its own tick
        when (k.kind) {
            KeyKind.SPACE -> {
                p.cursorMode = true
                p.pad.reset()
                p.longFired = true
                cursorActive = true
                layerDirty = true
                buzz(Tap.LONG)
                invalidate()
            }
            KeyKind.EMOJI -> openEmojiStrip(p, k, showGlobe)
            // Without an emoji key the globe key stays in the row, and its hold is the way into the one-handed choices.
            KeyKind.GLOBE -> if (!showEmoji && handAllowed()) openEmojiStrip(p, k, withGlobe = false) else { p.longFired = true; callbacks?.onGlobeLong() }
            KeyKind.CHAR -> {
                if (p.glide) return
                p.anchor.x = k.x; p.anchor.y = k.y; p.anchor.w = k.w; p.anchor.h = k.h
                p.altEmoji = false
                p.gn = 0 // an open accent strip means this is not a glide
                p.noGlide = true
                val strip = if (k.altsOnly) k.alts else listOf(k.label) + k.alts
                // Endings like ".co.uk" get smaller text and cells sized to the longest one, so five fit across.
                p.altSmall = strip.any { it.length > 1 }
                val cell = if (p.altSmall) strip.maxOf { altSmallText.measureText(it) } + dp(14f) else maxOf(dp(34f), k.w)
                setupStrip(p, strip, cell)
            }
            else -> {}
        }
    }

    /**
     * Held emoji key: the globe, then the one-handed choices (left, normal, right) where they apply. Slide to one and
     * let go; letting go at once takes the globe when it changes language (see [Layouts.emojiStripStart]), and sliding
     * off the strip and letting go takes nothing.
     */
    private fun openEmojiStrip(p: Ptr, k: Key, withGlobe: Boolean) {
        val items = Layouts.emojiStripItems(withGlobe, handAllowed(), clipboardOffered())
        if (items.isEmpty()) return
        p.anchor.x = k.x; p.anchor.y = k.y; p.anchor.w = k.w; p.anchor.h = k.h
        p.altEmoji = false
        p.altSmall = false
        p.altItems = items
        setupStrip(p, items.map { "" }, dp(52f))
        p.altIndex = Layouts.emojiStripStart(items, hand, manyLanguages)
        invalidate()
    }

    /**
     * What the finger chooses on the emoji key's strip: the choice it opened with while the finger is still on the
     * key, the item under it once it is on the strip, or -1 when it has left the strip and the key.
     */
    private fun stripChoice(p: Ptr, items: IntArray, x: Float, y: Float): Int {
        val k = p.anchor
        val n = items.size
        val h = m.keyH * 1.15f
        val top = Layouts.popupTop(k.y, h, dp(7f), 0f)
        val slack = dp(STRIP_LEAVE_DP)
        return Layouts.stripChoice(
            x, y, Layouts.emojiStripStart(items, hand, manyLanguages),
            k.x, k.y, k.x + k.w, k.y + k.h, dp(STRIP_KEY_TOLERANCE_DP),
            p.altLeft, p.altCell, n, p.altRtl,
            minOf(p.altLeft, k.x) - slack, top - slack, maxOf(p.altLeft + n * p.altCell, k.x + k.w) + slack, maxOf(top + h, k.y + k.h) + slack,
        )
    }

    /**
     * Delete swiped left: each [REACH_STEP_DP] of travel reaches one more word, and holding still after a swipe keeps
     * reaching, a word at a time and then a line. The words are only selected until the finger lifts, so sliding back
     * takes them back.
     */
    private fun deleteMove(p: Ptr, x: Float, y: Float) {
        val dx = p.downX - x
        val start = dp(REACH_START_DP)
        if (!p.reach) {
            if (dx < start || dx < Math.abs(y - p.downY)) return
            p.reach = true
            handler.removeCallbacks(p.repeatRun)
        }
        val words = if (dx < start) 0 else (((dx - start) / dp(REACH_STEP_DP)).toInt() + 1).coerceAtMost(MAX_REACH_WORDS)
        if (words == p.swipeWords) return
        if (words > p.swipeWords) buzz(Tap.DELETE)
        // Sliding back gives words back, the ones a hold added included.
        if (words < p.swipeWords) p.holdSteps = 0
        p.swipeWords = words
        handler.removeCallbacks(p.holdRun)
        if (words > 0) handler.postDelayed(p.holdRun, REACH_HOLD_MS)
        pushReach(p)
    }

    private fun pushReach(p: Ptr) {
        callbacks?.onDeleteReach(p.swipeWords + minOf(p.holdSteps, REACH_HOLD_WORDS), maxOf(0, p.holdSteps - REACH_HOLD_WORDS))
    }

    private fun onReachHold(p: Ptr) {
        if (!p.active || !p.reach || p.swipeWords == 0 || p.holdSteps >= MAX_HOLD_STEPS) return
        p.holdSteps++
        buzz(Tap.DELETE)
        pushReach(p)
        handler.postDelayed(p.holdRun, if (p.holdSteps >= REACH_HOLD_WORDS) REACH_LINE_MS else REACH_WORD_MS)
    }

    /** Sliding along the emoji tabs: the grid follows the finger from section to section. */
    private fun tabMove(p: Ptr, k: Key, x: Float) {
        val tabs = rows.lastOrNull()?.filter { it.kind == KeyKind.TAB } ?: return
        if (tabs.isEmpty() || x < tabs.first().x - dp(8f) || x > tabs.last().x + tabs.last().w + dp(8f)) return
        val nk = tabs.minByOrNull { Math.abs(x - (it.x + it.w / 2f)) } ?: return
        if (nk === k) return
        k.pressed = false
        nk.pressed = true
        p.key = nk
        buzz(Tap.LETTER)
        click(ClickSynth.LETTER)
        scrollToTab(nk, TAB_SLIDE_MS)
        invalidate()
    }

    /** Held delete: repeats, speeding up, then deletes whole words. */
    private fun onRepeat(p: Ptr) {
        val k = p.key ?: return
        if (!p.active || k.kind != KeyKind.DELETE) return
        if (!p.downDone) downEffects(p, k)
        p.deleteCount++
        deleteKey(p.deleteCount > WORD_DELETE_AFTER)
        val delay = if (p.deleteCount > WORD_DELETE_AFTER) 120L else maxOf(35L, 70L - p.deleteCount * 2L)
        handler.postDelayed(p.repeatRun, delay)
    }

    /** What a press does the moment it lands: the tick and click, and delete's first character. */
    private fun downEffects(p: Ptr, k: Key) {
        p.downDone = true
        feedback(k)
        if (k.kind == KeyKind.DELETE) deleteKey(false)
    }

    private fun deleteKey(byWord: Boolean) {
        pageReturn.reset()
        callbacks?.onDelete(byWord)
    }

    private fun feedback(k: Key) {
        buzz(when (k.kind) {
            KeyKind.CHAR, KeyKind.TAB -> Tap.LETTER
            KeyKind.DELETE -> Tap.DELETE
            else -> Tap.MODIFIER
        })
        click(when (k.kind) {
            KeyKind.CHAR, KeyKind.TAB -> ClickSynth.LETTER
            KeyKind.DELETE -> ClickSynth.DELETE
            else -> ClickSynth.MODIFIER
        })
    }

    private fun click(kind: Int) {
        if (soundOn) clicks?.play(kind)
    }

    // ------------------------------------------------------------------ accessibility

    private val a11y: AccessibilityManager? = context.getSystemService(AccessibilityManager::class.java)
    private var a11yFocus = View.NO_ID
    private var hovered = View.NO_ID
    private val screenLoc = IntArray(2)

    /** Keys, suggestions and bar buttons as virtual nodes; built only when a screen reader asks, never while drawing. */
    private val nodeProvider = object : AccessibilityNodeProvider() {
        override fun createAccessibilityNodeInfo(id: Int): AccessibilityNodeInfo? = nodeInfo(id)
        override fun performAction(id: Int, action: Int, args: Bundle?): Boolean =
            if (id == View.NO_ID) performAccessibilityAction(action, args) else nodeAction(id, action)
    }

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = nodeProvider

    /** Touch exploration: the node under the finger is announced as it moves over the keys. */
    override fun onHoverEvent(e: MotionEvent): Boolean {
        if (a11y?.isTouchExplorationEnabled != true) return super.onHoverEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> setHovered(nodeAt(e.x - kbLeft, e.y))
            MotionEvent.ACTION_HOVER_EXIT -> setHovered(View.NO_ID)
        }
        return true
    }

    private fun setHovered(id: Int) {
        if (id == hovered) return
        val old = hovered
        hovered = id
        if (id != View.NO_ID) sendNodeEvent(id, AccessibilityEvent.TYPE_VIEW_HOVER_ENTER)
        if (old != View.NO_ID) sendNodeEvent(old, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT)
    }

    /** Pages whose body is drawn and scrolled by the view itself, with only a bottom row of keys: the emoji and clipboard pages. */
    private val scrollPage get() = page == Page.EMOJI || page == Page.CLIPBOARD

    private fun clipNodeText(id: Int): String? {
        if (page != Page.CLIPBOARD) return null
        if (id == KeyA11y.CLIP_CLEAR) return "clear unpinned clips"
        if (id == KeyA11y.CLIP_TITLE) return ClipboardPage.TITLE
        if (id == KeyA11y.CLIP_EMPTY) return if (clips.isEmpty()) ClipboardPage.EMPTY else null
        val clip = clips.getOrNull(KeyA11y.clipRowOf(id)) ?: return null
        return KeyA11y.describeClip(KeyA11y.clipPartOf(id), clip.text, clip.pinned)
    }

    /** Where a clipboard node is, or null when it is not on screen. */
    private fun clipBounds(id: Int): Rect? {
        if (page != Page.CLIPBOARD) return null
        val l = kbLeft
        if (id == KeyA11y.CLIP_CLEAR) return Rect((l + clipPage.clearLeft).toInt(), 0, (l + kbW).toInt(), clipPage.headerH.toInt())
        if (id == KeyA11y.CLIP_TITLE) return Rect(l.toInt(), 0, (l + clipPage.clearLeft).toInt(), clipPage.headerH.toInt())
        if (id == KeyA11y.CLIP_EMPTY) return Rect(l.toInt(), clipPage.headerH.toInt(), (l + kbW).toInt(), (clipPage.headerH + clipPage.listH).toInt())
        val i = KeyA11y.clipRowOf(id)
        if (i !in clips.indices || !clipPage.visible(i)) return null
        val from = when (KeyA11y.clipPartOf(id)) { ClipboardPage.PIN -> clipPage.pinLeft; ClipboardPage.DELETE -> clipPage.deleteLeft; else -> 0f }
        val to = when (KeyA11y.clipPartOf(id)) { ClipboardPage.PIN -> clipPage.deleteLeft; ClipboardPage.DELETE -> kbW; else -> clipPage.pinLeft }
        return Rect((l + from).toInt(), clipPage.boundsTop(i).toInt(), (l + to).toInt(), clipPage.boundsBottom(i).toInt())
    }

    /** The two scroll actions of the clipboard page's list, for a screen reader that has no drag. */
    override fun performAccessibilityAction(action: Int, args: Bundle?): Boolean {
        if (page == Page.CLIPBOARD && (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD || action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
            val before = clipPage.scrollY
            clipPage.scrollBy(if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) clipPage.listH * 0.8f else -clipPage.listH * 0.8f)
            invalidate()
            nodesChanged()
            return clipPage.scrollY != before
        }
        return super.performAccessibilityAction(action, args)
    }

    /** The bar is where word suggestions go: not on a pad, the emoji or clipboard page, in a search, or under the language pill. */
    private val barCanSuggest get() = barCanChips && !keySet.pad
    /** Autofill chips may sit on the bar there and also on a pad (a code is nearly always typed on one), beside the return key. */
    private val barCanChips get() = !searchMode && !scrollPage && !languagePill
    /** ... and nothing lies over it: while autofill chips are on offer the bar offers no words, draws none and touches none. */
    private val barShowsSuggestions get() = barCanSuggest && !autofillOffered
    /**
     * A one-time code on offer on a pad (where a code is nearly always typed), as a pill left of the return key until
     * autofill chips take the bar: "Paste code" for a sensitive copy, or the digits of an ordinary copy that is only a code.
     */
    private val padCodePill get() = keySet.pad && clipLabel != null && !clipImage && barCanChips && !autofillOffered &&
        (clipCode || OneTimeCode.parse(clipLabel) != null)
    /** The cell is as wide as the middle key column, its rules in the gutters, so the words sit over the "2" as on iOS. */
    private fun padMiddleKey(): Key? = rows.firstOrNull()?.takeIf { it.size == 3 }?.get(1)
    private fun padCellLeft() = padMiddleKey()?.let { it.x - m.hGap / 2f } ?: m.margin
    private fun padCellRight() = padMiddleKey()?.let { it.x + it.w + m.hGap / 2f } ?: (barReturnLeft() - dp(2f))
    private fun padPillHit(x: Float) = padCodePill && x >= padCellLeft() && x <= padCellRight()

    /** The node at (x, y) in the keys' frame, or [View.NO_ID]. */
    private fun nodeAt(x: Float, y: Float): Int {
        if (page == Page.CLIPBOARD && y < gridBottom) {
            if (y < clipPage.headerH) return if (x >= clipPage.clearLeft) KeyA11y.CLIP_CLEAR else KeyA11y.CLIP_TITLE
            if (clips.isEmpty()) return KeyA11y.CLIP_EMPTY
            val row = clipPage.rowAt(y)
            return if (row < 0) View.NO_ID else KeyA11y.clipNodeId(row, clipPage.partAt(x))
        }
        if (y < m.barH && keySet.pad && padPillHit(x)) return KeyA11y.CLIP
        if (y < m.barH && !keySet.pad) {
            if (page == Page.EMOJI && !searchMode) return KeyA11y.SEARCH_PILL
            val slot = if (barShowsSuggestions) barTargetAt(x) else -1
            return when {
                slot == BAR_CLIP -> KeyA11y.CLIP
                slot == BAR_MIC -> KeyA11y.BAR_MIC
                slot in 0..2 -> KeyA11y.SUGGESTION0 + slot
                else -> View.NO_ID
            }
        }
        if (page == Page.EMOJI && y < gridBottom) return View.NO_ID
        return keyAt(x, y)?.let { nodeOf(it) } ?: View.NO_ID
    }

    private fun nodeOf(k: Key): Int {
        if (k === barReturn) return KeyA11y.BAR_RETURN
        // Plain index loops: this runs on every hover move.
        for (r in rows.indices) {
            val row = rows[r]
            for (c in row.indices) if (row[c] === k) return KeyA11y.keyId(r, c)
        }
        return View.NO_ID
    }

    private fun keyOf(id: Int): Key? = when {
        id == KeyA11y.BAR_RETURN -> if (keySet.pad) barReturn else null
        KeyA11y.isKey(id) -> rows.getOrNull(KeyA11y.rowOf(id))?.getOrNull(KeyA11y.colOf(id))?.takeIf { it.kind != KeyKind.SPACER }
        else -> null
    }

    private fun describeNode(id: Int): String? {
        keyOf(id)?.let { return KeyA11y.describe(it.kind, it.label, shiftState, returnLabel, lang.label.takeIf { manyLanguages }) }
        return when {
            KeyA11y.isSuggestion(id) -> if (barShowsSuggestions) suggestions[id - KeyA11y.SUGGESTION0] else null
            id == KeyA11y.CLIP -> if (barShowsSuggestions || padCodePill) clipLabel?.let { if (clipImage) "paste image from clipboard" else if (clipCode) "paste one-time code from clipboard"
            else OneTimeCode.parse(it)?.let { d -> "paste code ${d.toList().joinToString(" ")} from clipboard" } ?: "paste from clipboard: ${it.take(40)}" } else null
            id == KeyA11y.BAR_MIC -> if (barShowsSuggestions && micInBar) "voice typing" else null
            id == KeyA11y.SEARCH_PILL -> if (page == Page.EMOJI && !searchMode) "search emoji" else null
            KeyA11y.isClipNode(id) -> clipNodeText(id)
            else -> null
        }
    }

    /** The node's bounds in the view, or null when it is not on screen. */
    private fun nodeBounds(id: Int): Rect? {
        val k = keyOf(id)
        val l = kbLeft
        return when {
            k != null -> Rect((l + k.x).toInt(), k.y.toInt(), (l + k.x + k.w).toInt(), (k.y + k.h).toInt())
            KeyA11y.isSuggestion(id) -> {
                val slotW = barSlotW()
                val i = id - KeyA11y.SUGGESTION0
                Rect((l + slotW * i).toInt(), 0, (l + slotW * (i + 1)).toInt(), m.barH.toInt())
            }
            id == KeyA11y.CLIP && keySet.pad -> Rect((l + padCellLeft()).toInt(), dp(7f).toInt(), (l + padCellRight()).toInt(), (m.barH - dp(7f)).toInt())
            id == KeyA11y.CLIP -> Rect((l + barSlotW() * 2 + dp(4f)).toInt(), dp(7f).toInt(), (l + barSlotW() * 3 - dp(4f)).toInt(), (m.barH - dp(7f)).toInt())
            id == KeyA11y.BAR_MIC -> Rect((l + kbW - barMicW()).toInt(), 0, (l + kbW).toInt(), m.barH.toInt())
            id == KeyA11y.SEARCH_PILL -> Rect((l + dp(10f)).toInt(), dp(7f).toInt(), (l + kbW - dp(10f)).toInt(), (m.barH - dp(7f)).toInt())
            KeyA11y.isClipNode(id) -> clipBounds(id)
            else -> null
        }
    }

    private fun nodeInfo(id: Int): AccessibilityNodeInfo? {
        if (id == View.NO_ID) {
            val info = AccessibilityNodeInfo(this)
            onInitializeAccessibilityNodeInfo(info)
            forEachNode { info.addChild(this, it) }
            if (page == Page.CLIPBOARD) {
                info.isScrollable = true
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            }
            return info
        }
        val desc = describeNode(id) ?: return null
        val bounds = nodeBounds(id) ?: return null
        getLocationOnScreen(screenLoc)
        bounds.offset(screenLoc[0], screenLoc[1])
        val words = KeyA11y.isClipText(id) // the clipboard page's title and empty message are read, not pressed
        return AccessibilityNodeInfo(this, id).apply {
            packageName = context.packageName
            className = KeyA11y.nodeClass(id)
            contentDescription = desc
            setParent(this@KeyboardView)
            setBoundsInScreen(bounds)
            isVisibleToUser = true
            isEnabled = true
            isClickable = !words
            isHeading = id == KeyA11y.CLIP_TITLE
            isAccessibilityFocused = id == a11yFocus
            if (!words) addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
            for (a in KeyA11y.keyActions(keyOf(id)?.kind, showGlobe, clipboardOffered())) addAction(AccessibilityNodeInfo.AccessibilityAction(a.id, a.label))
            addAction(
                if (id == a11yFocus) AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS
                else AccessibilityNodeInfo.AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS,
            )
        }
    }

    private inline fun forEachNode(add: (Int) -> Unit) {
        if (barShowsSuggestions) {
            if (clipLabel != null) add(KeyA11y.CLIP)
            if (micInBar) add(KeyA11y.BAR_MIC)
            for (i in 0..2) if (suggestions[i] != null) add(KeyA11y.SUGGESTION0 + i)
        } else if (padCodePill) add(KeyA11y.CLIP)
        if (page == Page.EMOJI && !searchMode && !keySet.pad) add(KeyA11y.SEARCH_PILL)
        if (page == Page.CLIPBOARD) {
            add(KeyA11y.CLIP_TITLE)
            add(KeyA11y.CLIP_CLEAR)
            if (clips.isEmpty()) add(KeyA11y.CLIP_EMPTY)
            for (i in clipPage.firstVisible()..minOf(clipPage.lastVisible(), clips.size - 1))
                for (part in ClipboardPage.BODY..ClipboardPage.DELETE) add(KeyA11y.clipNodeId(i, part))
        }
        if (keySet.pad) add(KeyA11y.BAR_RETURN)
        for ((r, row) in rows.withIndex()) for ((c, k) in row.withIndex()) if (k.kind != KeyKind.SPACER) add(KeyA11y.keyId(r, c))
    }

    private fun nodeAction(id: Int, action: Int): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> {
            if (a11yFocus == id) false else {
                val old = a11yFocus
                a11yFocus = id
                if (old != View.NO_ID) sendNodeEvent(old, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
                sendNodeEvent(id, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
                true
            }
        }
        AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> {
            if (a11yFocus != id) false else {
                a11yFocus = View.NO_ID
                sendNodeEvent(id, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
                true
            }
        }
        AccessibilityNodeInfo.ACTION_CLICK -> activateNode(id).also { if (it) sendNodeEvent(id, AccessibilityEvent.TYPE_VIEW_CLICKED) }
        // A screen reader has no hold gesture: the emoji key's strip cells are actions on the key.
        else -> KeyA11y.keyActions(keyOf(id)?.kind, showGlobe, clipboardOffered()).firstOrNull { it.id == action }?.let { chooseItem(it.item); true } ?: false
    }

    /** A double tap from a screen reader: the same actions as a touch, through the same paths. */
    private fun activateNode(id: Int): Boolean {
        val k = keyOf(id)
        when {
            k != null -> {
                feedback(k)
                if (k.kind == KeyKind.DELETE) deleteKey(false) else perform(k)
            }
            KeyA11y.isSuggestion(id) -> {
                val slot = id - KeyA11y.SUGGESTION0
                if (!barShowsSuggestions || suggestions[slot] == null) return false
                click(ClickSynth.LETTER)
                callbacks?.onSuggestion(slot)
            }
            id == KeyA11y.BAR_MIC -> {
                if (!barShowsSuggestions || !micInBar) return false
                click(ClickSynth.LETTER)
                callbacks?.onVoice()
            }
            id == KeyA11y.CLIP -> {
                if (!(barShowsSuggestions || padCodePill) || clipLabel == null) return false
                click(ClickSynth.LETTER)
                callbacks?.onPaste()
            }
            id == KeyA11y.SEARCH_PILL && page == Page.EMOJI && !searchMode -> callbacks?.onEmojiSearch(true)
            KeyA11y.isClipNode(id) && !KeyA11y.isClipText(id) && page == Page.CLIPBOARD ->
                return if (id == KeyA11y.CLIP_CLEAR) clipAct(ClipboardPage.CLEAR, -1) else clipAct(KeyA11y.clipPartOf(id), KeyA11y.clipRowOf(id))
            else -> return false
        }
        return true
    }

    private fun sendNodeEvent(id: Int, type: Int) {
        if (a11y?.isEnabled != true) return
        val parent = parent ?: return
        val e = AccessibilityEvent(type)
        e.packageName = context.packageName
        e.className = KeyA11y.nodeClass(id)
        e.contentDescription = describeNode(id)
        e.isEnabled = true
        e.setSource(this, id)
        parent.requestSendAccessibilityEvent(this, e)
    }

    /** The keys, their words or the bar changed: a screen reader reads the nodes again. Nothing happens without one. */
    private fun nodesChanged() {
        if (a11y?.isEnabled != true) return
        val parent = parent ?: return
        val e = AccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        onInitializeAccessibilityEvent(e)
        e.contentChangeTypes = AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE
        parent.requestSendAccessibilityEvent(this, e)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacks(endClipNotice)
        clicks?.release()
        clicks = null
        dropTouches()
        velocity?.recycle()
        velocity = null
        layer?.recycle()
        layer = null
        layerCanvas = null
    }

    private companion object {
        /** The space bar's own label; anything else passed to [setSpaceLabel] is a language name shown for a moment. */
        const val SPACE = "space"
        const val TAG = "KB"
        /** How long after the keyboard is shown the strip is measured once more, in case the window had not settled. */
        const val INSET_RECHECK_MS = 300L
        const val MAX_POINTERS = 10
        const val MAX_PATH = 256
        const val TRAIL_POINTS = 60
        const val LONG_PRESS_MS = 380L
        /** How far past the emoji key's strip (or the key) a finger may stray before nothing is chosen. */
        const val STRIP_LEAVE_DP = 28f
        /** How far around the emoji key a finger still counts as resting on it, so a tremble chooses nothing. */
        const val STRIP_KEY_TOLERANCE_DP = 8f
        const val REPEAT_START_MS = 400L
        const val GLIDE_PROGRESS_MS = 70L
        const val WORD_DELETE_AFTER = 14
        /** The delete swipe: where it starts, the travel for each word, and the pace of the hold that reaches further. */
        const val REACH_START_DP = 22f
        const val REACH_STEP_DP = 30f
        const val MAX_REACH_WORDS = 40
        const val REACH_HOLD_MS = 900L
        const val REACH_WORD_MS = 300L
        const val REACH_LINE_MS = 420L
        const val REACH_HOLD_WORDS = 5
        const val MAX_HOLD_STEPS = 60
        const val TAB_SLIDE_MS = 170
        const val GLIDE_START_DISTANCE = 0.95f
        const val GLIDE_START_PATH = 1.4f
        /** Width of one match in the emoji search bar. */
        const val SEARCH_CELL_DP = 46f
        const val ONE_HAND_WIDTH = 0.8f
        const val SIDE_SLOP_DP = 12f
        const val LABEL_DP = 16f
        /** Finger travel per line on the trackpad: more than the 9 dp per character, as lines are a bigger jump. */
        const val TRACKPAD_LINE_DP = 24f
        /** The strip cell that switches language. The one-handed cells use the [Hand] values. */
        const val ITEM_GLOBE = Layouts.ITEM_GLOBE
        const val ITEM_SETTINGS = Layouts.ITEM_SETTINGS
        const val ITEM_CLIPBOARD = Layouts.ITEM_CLIPBOARD
        const val NOTICE_MS = 2500L
        const val BAR_PILL = 10
        const val BAR_CLOSE = 11
        const val BAR_CLIP = 12
        const val CLIP_CAPTION = "From clipboard"
        const val BAR_MIC = 13
        /** The radius of the panel's two top corners. */
        const val PANEL_CORNER_DP = 20f
        /** How far the pad's action word sits in from the right edge. */
        const val ACTION_INSET_DP = 16f
        /** Width of the microphone's place at the right end of the suggestion bar. */
        const val MIC_BAR_DP = 48f
        const val BAR_RESULT0 = 20
    }
}
