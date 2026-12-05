package com.markfoundry.keyboard

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.util.Linkify
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.markfoundry.keyboard.engine.ClipboardHistory
import com.markfoundry.keyboard.ime.TextReplacements
import com.markfoundry.keyboard.ui.HapticLevels
import com.markfoundry.keyboard.ui.AccentDot
import com.markfoundry.keyboard.ui.KeyHaptics
import com.markfoundry.keyboard.ui.SwatchStrip
import com.markfoundry.keyboard.ui.Tap
import com.markfoundry.keyboard.ui.Theme
import com.markfoundry.keyboard.ui.ThemePreview
import java.io.File

/** Set-up and options. Plain framework views only, so it adds almost nothing to the download. */
class SettingsActivity : Activity() {
    private class Palette(
        val bg: Int, val card: Int, val text: Int, val subtle: Int, val divider: Int, val accent: Int, val ok: Int, val field: Int,
    )

    private lateinit var prefs: Prefs
    private lateinit var p: Palette
    private lateinit var statusDot: View
    private lateinit var statusTitle: TextView
    private lateinit var statusBody: TextView
    private lateinit var statusButton: Button
    private lateinit var replacements: TextReplacements
    private lateinit var replacementsList: LinearLayout
    private lateinit var replacementsNote: TextView
    private lateinit var replacementPhrase: EditText
    private lateinit var replacementShortcut: EditText
    private var forgetDialog: AlertDialog? = null
    private var dark = false
    private var density = 1f

    private fun dp(v: Int) = (v * density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        density = resources.displayMetrics.density
        dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        p = if (dark) Palette(0xFF000000.toInt(), 0xFF1C1C1E.toInt(), Color.WHITE, 0xFF98989D.toInt(), 0xFF38383A.toInt(), 0xFF0A84FF.toInt(), 0xFF30D158.toInt(), 0xFF2C2C2E.toInt())
        else Palette(0xFFF2F2F7.toInt(), Color.WHITE, Color.BLACK, 0xFF6C6C70.toInt(), 0xFFE5E5EA.toInt(), 0xFF007AFF.toInt(), 0xFF34C759.toInt(), 0xFFF2F2F7.toInt())
        window.setBackgroundDrawable(ColorDrawable(p.bg))

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(32))
        }
        root.addView(label("Keyboard", 32f, p.text, bold = true))
        root.addView(label("Fast and clean. Nothing you type ever leaves this phone.", 16f, p.subtle, top = 6))

        root.addView(statusCard())
        root.addView(section("Try it"))
        root.addView(card(tryField()))
        addLanguages(root)
        root.addView(section("Look"))
        root.addView(card(
            *themeSection(),
            stepRow("Keyboard height", HEIGHT_NAMES, prefs.height) { prefs.height = it },
        ))
        root.addView(section("Feel"))
        root.addView(card(
            toggle("Haptic feedback", "A buzz on every key. Follows your phone's touch feedback setting.", prefs.haptics) { prefs.haptics = it },
            stepRow("Haptic strength", HapticLevels.NAMES, prefs.hapticLevel) { level ->
                prefs.hapticLevel = level
                buzzPreview(level)
            },
            toggle("Key click sound", "A soft click on every key, at your phone's system volume. Silent mode mutes it.", prefs.sound) { prefs.sound = it },
        ))
        root.addView(section("Typing"))
        root.addView(card(
            toggle("Auto-Capitalization", "Capital letter at the start of a sentence.", prefs.autoCap) { prefs.autoCap = it },
            toggle("Auto-Correction", "Fix typos when you press space.", prefs.autocorrect) { prefs.autocorrect = it },
            toggle("Predictive", "Show words above the keys.", prefs.suggestions) { prefs.suggestions = it },
            toggle("Emoji Suggestions", "Offer an emoji for the word you are typing, like pizza or love.", prefs.emojiSuggest) { prefs.emojiSuggest = it },
            toggle("Smart Punctuation", "Curly quotes, -- to a long dash and ... to an ellipsis.", prefs.smartPunct) { prefs.smartPunct = it },
            toggle("Enable Caps Lock", "Double-tap shift to type in capitals.", prefs.capsLock) { prefs.capsLock = it },
            toggle("Slide to Type", "Slide from letter to letter to type a word.", prefs.glide) { prefs.glide = it },
            toggle("Delete Slide-to-Type by Word", "Delete right after a slid word removes all of it.", prefs.glideDeleteByWord) {
                prefs.glideDeleteByWord = it
            },
            toggle("Character Preview", "Show a larger letter above your finger.", prefs.preview) { prefs.preview = it },
            toggle("\u201c.\u201d Shortcut", "Double-tap the space bar for a full stop and a space.", prefs.doubleSpace) { prefs.doubleSpace = it },
        ))
        root.addView(section("Clipboard"))
        root.addView(clipboardSection())
        replacements = TextReplacements(File(filesDir, TextReplacements.FILE_NAME)).also { it.load() }
        root.addView(section("Keyboard"))
        root.addView(card(
            toggle("Voice Typing Key", "A microphone at the right end of the bar that switches to your phone's own voice typing. This keyboard never records anything.", prefs.voice) { prefs.voice = it },
            toggle("Show in Apps", "Put this keyboard's icon in your app list. Off by default: the list stays clean and these settings are one tap away. Hold the emoji key on this keyboard and tap the gear, or use your phone's keyboard settings.", iconShown()) { setIconShown(it) },
        ))
        root.addView(section("Text Replacement"))
        root.addView(replacementsCard())
        root.addView(replacementsNote)
        showReplacements()
        root.addView(section("Privacy"))
        root.addView(card(
            textRow("This keyboard has no internet permission, so nothing can be sent anywhere. Words it learns stay on this phone."),
            actionRow("Forget learned words") { confirmForget() },
        ))
        root.addView(section("Licences"))
        root.addView(card(*CREDITS.map(::creditRow).toTypedArray()))

        setContentView(ScrollView(this).apply {
            id = R.id.settings_scroll
            isVerticalScrollBarEnabled = false
            addView(root)
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        })
        // Needs the window's decor view, so only after setContentView.
        window.insetsController?.setSystemBarsAppearance(
            if (dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    override fun onDestroy() {
        forgetDialog?.dismiss()
        super.onDestroy()
    }

    /** The keyboard picker is a dialog over this screen, so coming back is a focus change, not a resume. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) refreshStatus()
    }

    private fun refreshStatus() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val selected = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.startsWith("$packageName/") == true
        val dot = statusDot.background as GradientDrawable
        when {
            selected -> {
                dot.setColor(p.ok)
                statusTitle.text = "Ready"
                statusBody.text = "This is your keyboard. Open any app and start typing."
                statusButton.visibility = View.GONE
            }
            enabled -> {
                dot.setColor(0xFFFF9F0A.toInt())
                statusTitle.text = "One more step"
                statusBody.text = "Pick this keyboard from the list that appears."
                statusButton.text = "Switch to this keyboard"
                statusButton.setOnClickListener { imm.showInputMethodPicker() }
                statusButton.visibility = View.VISIBLE
            }
            else -> {
                dot.setColor(0xFFFF453A.toInt())
                statusTitle.text = "Not turned on yet"
                statusBody.text = "Turn on Keyboard in your phone's keyboard list, then come back."
                statusButton.text = "Turn on keyboard"
                statusButton.setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
                statusButton.visibility = View.VISIBLE
            }
        }
    }

    // ------------------------------------------------------------------ text replacement

    /** The saved shortcuts, then the row to add another. Only the saved list is rebuilt after a change, so typing and focus survive. */
    private fun replacementsCard(): View {
        replacementsList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        replacementsNote = label("", 13f, p.subtle, top = 8).apply { setPadding(dp(4), 0, dp(4), 0) }
        return card(replacementsList, addReplacementRow(), dividers = false)
    }

    private fun showReplacements() {
        replacementsList.removeAllViews()
        replacements.all.forEach { replacementsList.addView(replacementRow(it)) }
        replacementsNote.text = "Type a shortcut and press space to get its phrase. Delete right after brings the shortcut back. " +
            "${replacements.all.size} of ${TextReplacements.MAX_ENTRIES} used."
    }

    private fun saveReplacements() {
        replacements.save()
        prefs.replacementsVersion = prefs.replacementsVersion + 1
        showReplacements()
    }

    /** A saved shortcut with its Remove button, and the divider under it. */
    private fun replacementRow(e: TextReplacements.Entry): View {
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(12) }
            addView(label(e.phrase, 17f, p.text))
            addView(label(e.shortcut, 13f, p.subtle, top = 2))
        }
        val remove = TextView(this).apply {
            text = "Remove"
            textSize = 15f
            setTextColor(p.accent)
            gravity = Gravity.CENTER
            minWidth = dp(48)
            minHeight = dp(48)
            setPadding(dp(8), 0, dp(8), 0)
            contentDescription = "Remove ${e.shortcut}"
            foreground = ripple()
            setOnClickListener { replacements.remove(e.shortcut); saveReplacements() }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(4), dp(8), dp(4))
            addView(texts)
            addView(remove)
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(row)
            addView(divider())
        }
    }

    private fun addReplacementRow(): View {
        fun input(fieldId: Int, hint: String, type: Int) = EditText(this).apply {
            id = fieldId
            this.hint = hint
            setHintTextColor(p.subtle)
            setTextColor(p.text)
            textSize = 17f
            inputType = type
            isSingleLine = true
            background = null
            minHeight = dp(48)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        replacementPhrase = input(R.id.settings_replacement_phrase, "Phrase", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        // No suggestions, so the keyboard does not "correct" the shortcut while it is being typed.
        replacementShortcut = input(R.id.settings_replacement_shortcut, "Shortcut", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        val add = actionRow("Add") {
            val error = replacements.add(replacementShortcut.text.toString(), replacementPhrase.text.toString())
            if (error != null) {
                Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
            } else {
                replacementPhrase.text.clear()
                replacementShortcut.text.clear()
                replacementPhrase.requestFocus()
                saveReplacements()
            }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(replacementPhrase)
            addView(replacementShortcut)
            addView(add)
        }
    }

    // ------------------------------------------------------------------ privacy

    private val launcher get() = ComponentName(packageName, "$packageName.LauncherAlias")

    /**
     * The icon is an alias that is switched off in the manifest. That is deliberate: since Android 10 an app that asks for
     * any permission and ships a launcher entry that is on by default gets a plain App Info icon back when that entry is
     * switched off at run time, so "hide" can only work as "never on by default". Showing it is the switch; putting it back
     * to the default removes the icon completely.
     */
    private fun iconShown() = packageManager.getComponentEnabledSetting(launcher) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    private fun setIconShown(show: Boolean) {
        packageManager.setComponentEnabledSetting(
            launcher,
            if (show) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP,
        )
    }

    private fun confirmForget() = confirm(
        "Forget learned words?", "Every word the keyboard has learned from your typing is removed. This cannot be undone.", "Forget",
    ) {
        prefs.clearWordsRequested = true
        Toast.makeText(this, "Learned words will be cleared", Toast.LENGTH_SHORT).show()
    }

    /** A dialog for something that cannot be undone: Cancel, and a red [action]. */
    private fun confirm(title: String, message: String, action: String, onYes: () -> Unit) {
        forgetDialog = AlertDialog.Builder(this, if (dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
            .setTitle(title)
            .setMessage(message)
            .setNegativeButton("Cancel", null)
            .setPositiveButton(action) { _, _ -> onYes() }
            .show()
            .also { it.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(0xFFFF453A.toInt()) }
    }

    // ------------------------------------------------------------------ look

    /**
     * The theme picker: a tile per look drawn in its own colours, Classic's own automatic, light or dark choice (shown
     * while Classic is the look) and the accent row. The open keyboard follows through the prefs listener.
     */
    private fun themeSection(): Array<View> {
        val previews = ArrayList<ThemePreview>()
        val tiles = ArrayList<View>()
        val dots = ArrayList<AccentDot>()
        val classicMode = choiceRow("Classic colours", Theme.MODE_NAMES, prefs.theme) { prefs.theme = it; refreshLook(previews, tiles, dots) }
        val looks = SwatchStrip(this, dp(140), dp(8))
        Theme.PRESET_NAMES.forEachIndexed { i, name ->
            val preview = ThemePreview(this).apply { edge = p.divider; ring = p.accent }.also { previews += it }
            tiles += LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                contentDescription = name
                isClickable = true
                foreground = ripple()
                addView(preview)
                addView(label(name, 14f, p.text).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(4)) })
                setOnClickListener { prefs.themePreset = i; refreshLook(previews, tiles, dots, classicMode) }
            }.also { looks.addView(it) }
        }
        val accents = SwatchStrip(this, dp(AccentDot.MIN_DP), dp(2))
        Theme.ACCENT_NAMES.forEachIndexed { i, name ->
            dots += AccentDot(this).apply {
                contentDescription = "$name accent"
                isClickable = true
                foreground = ripple()
                setOnClickListener { prefs.accent = i; refreshLook(previews, tiles, dots, classicMode) }
            }.also { accents.addView(it) }
        }
        refreshLook(previews, tiles, dots, classicMode)
        fun titled(title: String, body: View) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(14))
            addView(label(title, 17f, p.text))
            addView(body.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) } })
        }
        // Classic's choice sits in the theme's own row, so hiding it leaves no stray divider behind.
        val theme = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(titled("Theme", looks))
            addView(classicMode)
        }
        return arrayOf(theme, titled("Accent colour", accents))
    }

    /** Redraws every tile for what is saved now: each look in the chosen accent, each accent in the chosen look. */
    private fun refreshLook(previews: List<ThemePreview>, tiles: List<View>, dots: List<AccentDot>, classicMode: View? = null) {
        previews.forEachIndexed { i, v ->
            v.theme = Theme.of(i, prefs.theme, prefs.accent, dark)
            v.chosen = i == prefs.themePreset
            v.invalidate()
            tiles[i].isSelected = v.chosen
            tiles[i].stateDescription = if (v.chosen) "Selected" else "Not selected"
        }
        dots.forEachIndexed { i, v ->
            v.theme = Theme.of(prefs.themePreset, prefs.theme, i, dark)
            v.chosen = i == prefs.accent
            v.invalidate()
            v.isSelected = v.chosen
            v.stateDescription = if (v.chosen) "Selected" else "Not selected"
        }
        classicMode?.visibility = if (prefs.themePreset == Theme.CLASSIC) View.VISIBLE else View.GONE
    }

    // ------------------------------------------------------------------ clipboard

    /** The copied-text pill in the bar, the history behind the emoji key, and the way to wipe it. */
    private fun clipboardSection(): View = card(
        toggle("Clipboard in the Bar", "Show what you just copied (text, or a screenshot where the app takes images) at the right end of the bar for 2 minutes. Hold it to put it away. Passwords and anything an app marks sensitive are never shown.", prefs.clipboard) { prefs.clipboard = it },
        toggle(
            "Clipboard History",
            "Keep what you copy for an hour, in memory only, and list it under the emoji key, where a clip can be pinned. Pinned clips are saved on this phone until you unpin them. " +
                "Nothing is recorded while you type in a password or incognito field or when an app marks the copy sensitive, and the list stays hidden while the phone is locked.",
            prefs.clipboardHistory,
        ) { prefs.clipboardHistory = it },
        actionRow("Clear clipboard history") { confirmClearClips() },
    )

    private fun confirmClearClips() = confirm(
        "Clear clipboard history?", "Every clip kept here is removed, and so is every pinned clip. This cannot be undone.", "Clear",
    ) {
        // The pins file goes at once, so this works with the keyboard not running; a running keyboard empties its memory when it sees the request.
        File(filesDir, ClipboardHistory.FILE_NAME).delete()
        prefs.clearClipboardRequested = true
        Toast.makeText(this, "Clipboard history cleared", Toast.LENGTH_SHORT).show()
    }

    // ------------------------------------------------------------------ licences

    /** One credit: what it is, the licence, the licence text's address and what was changed from the original. */
    private class Credit(val what: String, val licence: String, val link: String, val changes: String)

    private fun creditRow(c: Credit): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(12))
        addView(label(c.what, 15f, p.text))
        addView(label("${c.licence}\n${c.link}\nChanges made: ${c.changes}", 13f, p.subtle, top = 2).apply {
            setLinkTextColor(p.accent)
            Linkify.addLinks(this, Linkify.WEB_URLS)
        })
    }

    // ------------------------------------------------------------------ view helpers

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun label(s: String, size: Float, color: Int, bold: Boolean = false, top: Int = 0) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(top) }
    }

    /**
     * The Languages section: a line on how to switch, then one switch per language this build can type, under the
     * language's own name. The last language left on cannot be switched off, so its switch goes back on.
     */
    private fun addLanguages(root: LinearLayout) {
        root.addView(section("Languages"))
        root.addView(label(
            "Hold the emoji key and let go on the globe to go to the next language you switched on here. The space bar shows its name for a moment.",
            13f, p.subtle, top = 6,
        ).apply { setPadding(dp(16), 0, dp(16), dp(8)) })
        val rows = prefs.available.map { lang ->
            val about = when {
                lang.mixesEnglish -> "Hindi typed in English letters."
                lang.layout.name == "QWERTY" -> null
                else -> "${lang.layout.name} keys."
            }
            toggle(lang.label, about, lang.id in prefs.languages) { on ->
                prefs.setLanguageEnabled(lang.id, on)
                if (!on && lang.id in prefs.languages) keepOn(lang.id)
            }.also { it.tag = lang.id }
        }
        root.addView(card(*rows.toTypedArray()).also { languageRows = it })
    }

    private var languageRows: ViewGroup? = null

    private fun keepOn(id: String) {
        (languageRows?.findViewWithTag<View>(id) as? Switch)?.isChecked = true
        Toast.makeText(this, "At least one language stays on", Toast.LENGTH_SHORT).show()
    }

    private fun section(s: String) = label(s.uppercase(), 13f, p.subtle, bold = true, top = 26).apply {
        isAccessibilityHeading = true
        letterSpacing = 0.06f
        setPadding(dp(4), 0, 0, dp(8))
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(p.divider)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { leftMargin = dp(16) }
    }

    /** Rows on a rounded card, a divider between them unless the rows bring their own. Clipped so press feedback keeps the corners. */
    private fun card(vararg rows: View, dividers: Boolean = true) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(p.card, 14)
        clipToOutline = true
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        rows.forEachIndexed { i, r ->
            if (i > 0 && dividers) addView(divider())
            addView(r)
        }
    }

    /** The theme's press highlight, to lay over a tappable view. */
    private fun ripple(): Drawable? {
        val a = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        return try { a.getDrawable(0) } finally { a.recycle() }
    }

    private fun statusCard(): View {
        statusDot = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.ok) }
            layoutParams = LinearLayout.LayoutParams(dp(12), dp(12)).apply { rightMargin = dp(10); topMargin = dp(2) }
        }
        statusTitle = label("", 18f, p.text, bold = true)
        statusBody = label("", 15f, p.subtle, top = 4)
        statusButton = Button(this).apply {
            isAllCaps = false
            textSize = 16f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            stateListAnimator = null
            background = rounded(p.accent, 12)
            // Grows with the text instead of clipping it at large font sizes.
            minHeight = dp(50)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) }
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(statusDot)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(statusTitle)
                addView(statusBody)
            })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(p.card, 14)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(22) }
            addView(head)
            addView(statusButton)
        }
    }

    private fun tryField() = EditText(this).apply {
        id = R.id.settings_try_field
        hint = "Tap here and type"
        setHintTextColor(p.subtle)
        setTextColor(p.text)
        textSize = 17f
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        minLines = 3
        gravity = Gravity.TOP
        background = null
        setPadding(dp(16), dp(14), dp(16), dp(14))
    }

    private fun textRow(s: String) = label(s, 15f, p.subtle).apply { setPadding(dp(16), dp(14), dp(16), dp(14)) }

    private fun actionRow(title: String, onClick: () -> Unit) = TextView(this).apply {
        text = title
        textSize = 17f
        setTextColor(p.accent)
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(48)
        setPadding(dp(16), dp(10), dp(16), dp(10))
        foreground = ripple()
        setOnClickListener { onClick() }
    }

    /** A row of connected choices (a segmented control). */
    private fun choiceRow(title: String, options: List<String>, selected: Int, onChange: (Int) -> Unit): View {
        val dark = p.bg == 0xFF000000.toInt()
        val chosen = if (dark) 0xFF636366.toInt() else Color.WHITE
        val segments = ArrayList<TextView>()
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(p.field, 9)
            clipToOutline = true
            setPadding(dp(2), dp(2), dp(2), dp(2))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
        }
        fun paint(sel: Int) = segments.forEachIndexed { i, t ->
            t.background = if (i == sel) rounded(chosen, 7) else null
            t.isSelected = i == sel
            t.setTypeface(null, if (i == sel) Typeface.BOLD else Typeface.NORMAL)
        }
        options.forEachIndexed { i, name ->
            segments += TextView(this).apply {
                text = name
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(p.text)
                minHeight = dp(48)
                foreground = ripple()
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { paint(i); onChange(i) }
            }.also { bar.addView(it) }
        }
        paint(selected)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(14))
            addView(label(title, 17f, p.text))
            addView(bar)
        }
    }

    /** A row with a slider that steps through [names]: the choice is saved as it moves, and [onChange] hears each step. */
    private fun stepRow(title: String, names: List<String>, selected: Int, onChange: (Int) -> Unit): View {
        val value = label(names[selected], 15f, p.subtle)
        val bar = SeekBar(this).apply {
            max = names.size - 1
            progress = selected
            minimumHeight = dp(48)
            contentDescription = title
            stateDescription = names[selected]
            progressTintList = ColorStateList.valueOf(p.accent)
            thumbTintList = ColorStateList.valueOf(p.accent)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar, progress: Int, fromUser: Boolean) {
                    value.text = names[progress]
                    b.stateDescription = names[progress]
                    onChange(progress)
                }
                override fun onStartTrackingTouch(b: SeekBar) {}
                override fun onStopTrackingTouch(b: SeekBar) {}
            })
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(label(title, 17f, p.text).apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
            addView(value.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT) })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(10))
            addView(head)
            addView(bar)
        }
    }

    private var previewHaptics: KeyHaptics? = null

    /** The slider's feel: a letter tap and a modifier tap at the step just chosen, so the strength can be judged by hand. */
    private fun buzzPreview(level: Int) {
        val h = previewHaptics ?: KeyHaptics(this).also { previewHaptics = it }
        h.level = level
        h.play(Tap.LETTER)
    }

    /** The whole row is the switch, so a tap anywhere on it toggles and TalkBack reads title, description and state as one control. */
    private fun toggle(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit): View = Switch(this).apply {
        val t = SpannableStringBuilder(title)
        if (subtitle != null) {
            t.append('\n')
            val from = t.length
            t.append(subtitle)
            t.setSpan(RelativeSizeSpan(13f / 17f), from, t.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            t.setSpan(ForegroundColorSpan(p.subtle), from, t.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        text = t
        textSize = 17f
        setTextColor(p.text)
        setLineSpacing(dp(2).toFloat(), 1f)
        switchPadding = dp(12)
        minHeight = dp(56)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        foreground = ripple()
        isChecked = checked
        setOnCheckedChangeListener { _, value -> onChange(value) }
    }

    private companion object {
        val CREDITS = listOf(
            Credit(
                "Word list: The Android Open Source Project (LatinIME), copyright 2008",
                "Apache License 2.0", "https://www.apache.org/licenses/LICENSE-2.0",
                "filtered by frequency and repacked into a compact file.",
            ),
            Credit(
                "Next-word data: sentences from Tatoeba contributors, tatoeba.org",
                "Creative Commons Attribution 2.0 France (CC BY 2.0 FR)", "https://creativecommons.org/licenses/by/2.0/fr/",
                "only word-pair counts are kept; no sentences are included.",
            ),
            Credit(
                "Hinglish data: COMI-LINGUA by LingoIITGN",
                "Creative Commons Attribution 4.0 (CC BY 4.0)", "https://creativecommons.org/licenses/by/4.0/",
                "only word counts and word-pair counts are kept; no comments are included.",
            ),
            Credit(
                "Emoji names and keywords: Unicode, Inc.",
                "Unicode License v3", "https://www.unicode.org/license.txt",
                "converted into a compact list of names and keywords.",
            ),
            Credit(
                "Typeface: Inter, The Inter Project Authors",
                "SIL Open Font License 1.1", "https://openfontlicense.org",
                "subset to the characters this keyboard uses.",
            ),
        )
    }
}
