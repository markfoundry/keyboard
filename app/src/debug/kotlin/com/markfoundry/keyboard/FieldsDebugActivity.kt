package com.markfoundry.keyboard

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.os.PersistableBundle
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Debug builds only. One text field per input type the keyboard treats differently. Open with
 * `am start -n com.markfoundry.keyboard/.FieldsDebugActivity --es focus url` to land in a field with the keyboard up.
 */
class FieldsDebugActivity : Activity() {
    private class Spec(val name: String, val type: Int, val options: Int = 0, val hint: String? = null)

    private val specs = listOf(
        Spec("text", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE),
        Spec("email", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, EditorInfo.IME_ACTION_NEXT),
        Spec("url", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI, EditorInfo.IME_ACTION_GO),
        Spec("number", InputType.TYPE_CLASS_NUMBER, EditorInfo.IME_ACTION_DONE),
        Spec("decimal", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL, EditorInfo.IME_ACTION_NEXT),
        Spec("signed", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED, EditorInfo.IME_ACTION_DONE),
        Spec("phone", InputType.TYPE_CLASS_PHONE, EditorInfo.IME_ACTION_DONE),
        Spec("password", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, EditorInfo.IME_ACTION_DONE),
        Spec("nosuggest", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS),
        Spec("search", InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEARCH),
        Spec("send", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, EditorInfo.IME_ACTION_SEND),
        Spec("next", InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_NEXT),
        // With DebugAutofillService selected, these two are offered chips: a code from a text message, and two saved logins.
        Spec("otp", InputType.TYPE_CLASS_NUMBER, EditorInfo.IME_ACTION_DONE, "smsOTPCode"),
        Spec("login", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, EditorInfo.IME_ACTION_NEXT, View.AUTOFILL_HINT_USERNAME),
    )
    private val fields = HashMap<String, EditText>()
    private var pending: EditText? = null

    @SuppressLint("SetTextI18n") // debug screen, English only
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * d).toInt(), (16 * d).toInt(), (16 * d).toInt(), (16 * d).toInt())
        }
        root.addView(Button(this).apply {
            isFocusable = false
            text = "send (empties the text field)"
            setOnClickListener { fields["text"]?.setText("") }
        })
        // Like a messaging app's "Copy code": a number on the clipboard, marked sensitive or not.
        for ((label, sensitive) in listOf("copy code 481516 (sensitive)" to true, "copy code 481516 (plain)" to false)) {
            root.addView(Button(this).apply {
                isFocusable = false
                text = label
                setOnClickListener { copyCode(sensitive) }
            })
        }
        for (s in specs) {
            root.addView(TextView(this).apply { text = s.name })
            val field = EditText(this).apply {
                inputType = s.type
                imeOptions = s.options
                hint = s.name
                contentDescription = s.name
                s.hint?.let { setAutofillHints(it) }
            }
            fields[s.name] = field
            root.addView(field)
        }
        setContentView(ScrollView(this).apply { addView(root) })
        focus(intent)
    }

    private fun copyCode(sensitive: Boolean) {
        val clip = ClipData.newPlainText("code", "481516")
        if (sensitive) clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        focus(intent)
    }

    private fun focus(intent: Intent?) {
        val field = fields[intent?.getStringExtra("focus") ?: return] ?: return
        field.requestFocus()
        pending = field
        if (hasWindowFocus()) showPending()
    }

    // The keyboard can only be asked for once the window has focus, which on a cold start comes later.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) showPending()
    }

    private fun showPending() {
        val field = pending ?: return
        pending = null
        // Give the input method a moment to bind to the newly focused field, or the request is dropped.
        field.postDelayed({ (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(field, 0) }, 250)
    }
}
