package com.markfoundry.keyboard

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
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
import com.markfoundry.keyboard.ime.TextReplacements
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
    private lateinit var replacementsHolder: LinearLayout
    private var density = 1f

    private fun dp(v: Int) = (v * density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        density = resources.displayMetrics.density
        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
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
        root.addView(section("Languages"))
        root.addView(card(
            toggle("Hinglish", "Hindi typed in English letters. The globe key switches between English and Hinglish; hold it for other keyboards.", prefs.hinglish) { prefs.hinglish = it },
        ))
        root.addView(section("Look"))
        root.addView(card(
            choiceRow("Theme", listOf("Automatic", "Light", "Dark"), prefs.theme) { prefs.theme = it },
            heightRow(),
        ))
        root.addView(section("Feel"))
        root.addView(card(
            toggle("Haptic feedback", "A tick on every key. Follows your phone's touch feedback setting.", prefs.haptics) { prefs.haptics = it },
            toggle("Key click sound", "A soft click on every key, at your phone's system volume. Silent mode mutes it.", prefs.sound) { prefs.sound = it },
        ))
        root.addView(section("Typing"))
        root.addView(card(
            toggle("Auto-Capitalization", "Capital letter at the start of a sentence.", prefs.autoCap) { prefs.autoCap = it },
            toggle("Auto-Correction", "Fix typos when you press space.", prefs.autocorrect) { prefs.autocorrect = it },
            toggle("Predictive", "Show words above the keys.", prefs.suggestions) { prefs.suggestions = it },
            toggle("Smart Punctuation", "Curly quotes, -- to a long dash and ... to an ellipsis.", prefs.smartPunct) { prefs.smartPunct = it },
            toggle("Enable Caps Lock", "Double-tap shift to type in capitals.", prefs.capsLock) { prefs.capsLock = it },
            toggle("Slide to Type", "Slide from letter to letter to type a word.", prefs.glide) { prefs.glide = it },
            toggle("Delete Slide-to-Type by Word", "Delete right after a slid word removes all of it.", prefs.glideDeleteByWord) {
                prefs.glideDeleteByWord = it
            },
            toggle("Character Preview", "Show a larger letter above your finger.", prefs.preview) { prefs.preview = it },
            toggle("\u201c.\u201d Shortcut", "Double-tap the space bar for a full stop and a space.", prefs.doubleSpace) { prefs.doubleSpace = it },
        ))
        replacements = TextReplacements(File(filesDir, TextReplacements.FILE_NAME)).also { it.load() }
        replacementsHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(section("Text Replacement"))
        root.addView(replacementsHolder)
        showReplacements()
        root.addView(section("Privacy"))
        root.addView(card(
            textRow("This keyboard has no internet permission, so nothing can be sent anywhere. Words it learns stay on this phone."),
            actionRow("Forget learned words") {
                prefs.clearWordsRequested = true
                Toast.makeText(this, "Learned words will be cleared", Toast.LENGTH_SHORT).show()
            },
        ))
        root.addView(label(
            "Word list: Android Open Source Project (Apache 2.0).\n" +
                "Next-word data: sentences from Tatoeba contributors, tatoeba.org (CC BY 2.0 FR).\n" +
                "Hinglish data: COMI-LINGUA by LingoIITGN (CC BY 4.0).\n" +
                "Emoji names: Unicode, Inc.\n" +
                "Typeface: Inter, The Inter Project Authors (SIL OFL 1.1).",
            12f, p.subtle, top = 22,
        ))

        setContentView(ScrollView(this).apply {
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

    /** One row per shortcut, then a row to add another. Rebuilt after every change. */
    private fun showReplacements() {
        val rows = replacements.all.map(::replacementRow) + addReplacementRow()
        replacementsHolder.removeAllViews()
        replacementsHolder.addView(card(*rows.toTypedArray()))
        replacementsHolder.addView(label(
            "Type a shortcut and press space to get its phrase. Delete right after brings the shortcut back. " +
                "${replacements.all.size} of ${TextReplacements.MAX_ENTRIES} used.",
            13f, p.subtle, top = 8,
        ).apply { setPadding(dp(4), 0, dp(4), 0) })
    }

    private fun saveReplacements() {
        replacements.save()
        prefs.replacementsVersion = prefs.replacementsVersion + 1
        showReplacements()
    }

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
            setPadding(dp(8), dp(8), 0, dp(8))
            setOnClickListener { replacements.remove(e.shortcut); saveReplacements() }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            addView(texts)
            addView(remove)
        }
    }

    private fun addReplacementRow(): View {
        fun input(hint: String, type: Int) = EditText(this).apply {
            this.hint = hint
            setHintTextColor(p.subtle)
            setTextColor(p.text)
            textSize = 17f
            inputType = type
            isSingleLine = true
            background = null
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val phrase = input("Phrase", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        // No suggestions, so the keyboard does not "correct" the shortcut while it is being typed.
        val shortcut = input("Shortcut", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        val add = actionRow("Add") {
            val error = replacements.add(shortcut.text.toString(), phrase.text.toString())
            if (error != null) Toast.makeText(this, error, Toast.LENGTH_SHORT).show() else saveReplacements()
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(phrase)
            addView(shortcut)
            addView(add)
        }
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

    private fun section(s: String) = label(s.uppercase(), 13f, p.subtle, bold = true, top = 26).apply {
        letterSpacing = 0.06f
        setPadding(dp(4), 0, 0, dp(8))
    }

    private fun card(vararg rows: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(p.card, 14)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        rows.forEachIndexed { i, r ->
            if (i > 0) addView(View(context).apply {
                setBackgroundColor(p.divider)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { leftMargin = dp(16) }
            })
            addView(r)
        }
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
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)).apply { topMargin = dp(16) }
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
        setPadding(dp(16), dp(14), dp(16), dp(14))
        setOnClickListener { onClick() }
    }

    /** A row of connected choices, as on the iPhone's segmented control. */
    private fun choiceRow(title: String, options: List<String>, selected: Int, onChange: (Int) -> Unit): View {
        val dark = p.bg == 0xFF000000.toInt()
        val chosen = if (dark) 0xFF636366.toInt() else Color.WHITE
        val segments = ArrayList<TextView>()
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(p.field, 9)
            setPadding(dp(2), dp(2), dp(2), dp(2))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
        }
        fun paint(sel: Int) = segments.forEachIndexed { i, t ->
            t.background = if (i == sel) rounded(chosen, 7) else null
            t.setTypeface(null, if (i == sel) Typeface.BOLD else Typeface.NORMAL)
        }
        options.forEachIndexed { i, name ->
            segments += TextView(this).apply {
                text = name
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(p.text)
                setPadding(0, dp(7), 0, dp(7))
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

    private fun heightRow(): View {
        val value = label(HEIGHT_NAMES[prefs.height], 15f, p.subtle)
        val bar = SeekBar(this).apply {
            max = HEIGHT_NAMES.size - 1
            progress = prefs.height
            progressTintList = ColorStateList.valueOf(p.accent)
            thumbTintList = ColorStateList.valueOf(p.accent)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar, progress: Int, fromUser: Boolean) {
                    prefs.height = progress
                    value.text = HEIGHT_NAMES[progress]
                }
                override fun onStartTrackingTouch(b: SeekBar) {}
                override fun onStopTrackingTouch(b: SeekBar) {}
            })
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(label("Keyboard height", 17f, p.text).apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
            addView(value.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT) })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(10))
            addView(head)
            addView(bar)
        }
    }

    private fun toggle(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(12) }
            addView(label(title, 17f, p.text))
            if (subtitle != null) addView(label(subtitle, 13f, p.subtle, top = 2))
        }
        val sw = Switch(this).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, value -> onChange(value) }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            addView(texts)
            addView(sw)
            setOnClickListener { sw.toggle() }
        }
    }
}
