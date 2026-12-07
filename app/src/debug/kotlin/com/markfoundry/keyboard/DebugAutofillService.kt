package com.markfoundry.keyboard

import android.app.PendingIntent
import android.app.slice.Slice
import android.app.slice.SliceSpec
import android.net.Uri
import android.content.Intent
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.InlinePresentation
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.view.View
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import com.markfoundry.keyboard.ui.ChipStyle
import android.app.assist.AssistStructure

/**
 * Debug builds only: stands in for the phone's autofill service (Google's, Samsung's) so the keyboard's chips can be seen and
 * tried without a real text message. A field hinted `smsOTPCode` is offered a code "From Messages"; a field hinted `username`
 * is offered two saved logins. Select it with
 * `adb shell settings put secure autofill_service com.markfoundry.keyboard/.DebugAutofillService`.
 */
class DebugAutofillService : AutofillService() {
    private class Target(val id: AutofillId, val hint: String)

    override fun onFillRequest(request: FillRequest, cancel: CancellationSignal, callback: FillCallback) {
        val structure = request.fillContexts.last().structure
        val targets = ArrayList<Target>()
        for (i in 0 until structure.windowNodeCount) walk(structure.getWindowNodeAt(i).rootViewNode, targets)
        val inline = request.inlineSuggestionsRequest
        val specs = inline?.inlinePresentationSpecs.orEmpty()
        val response = FillResponse.Builder()
        var any = false
        for (t in targets) {
            val rows = when (t.hint) {
                "smsOTPCode" -> listOf(Row("482913", "From Messages"))
                View.AUTOFILL_HINT_USERNAME -> listOf(Row("alex@example.com", "Saved login"), Row("work@example.com", "Saved login"))
                else -> continue
            }
            for ((n, row) in rows.withIndex()) {
                val menu = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply { setTextViewText(android.R.id.text1, row.title) }
                val ds = Dataset.Builder(menu).setValue(t.id, AutofillValue.forText(row.title), menu)
                (specs.getOrNull(n) ?: specs.lastOrNull())?.let { spec ->
                    ds.setInlinePresentation(InlinePresentation(chip(row), spec, false))
                }
                response.addDataset(ds.build())
                any = true
            }
        }
        if (any) callback.onSuccess(response.build()) else callback.onSuccess(null)
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) = callback.onSuccess()

    private class Row(val title: String, val subtitle: String)

    /**
     * What a chip says, in the format the system's renderer reads (the one of androidx.autofill, written out by hand so
     * that even the debug build has no AndroidX): a title, a caption and the intent for a long press.
     */
    private fun chip(row: Row): Slice {
        val b = Slice.Builder(Uri.parse("inline.slice"), SliceSpec(ChipStyle.V1, 1))
        b.addText(row.title, null, listOf("inline_title"))
        b.addText(row.subtitle, null, listOf("inline_subtitle"))
        b.addAction(attribution(), Slice.Builder(b).addHints(listOf("inline_attribution")).build(), null)
        b.addText("${row.title}, ${row.subtitle}", null, listOf("inline_content_description"))
        return b.build()
    }

    private fun attribution() = PendingIntent.getActivity(this, 0, Intent(this, FieldsDebugActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun walk(node: AssistStructure.ViewNode, out: MutableList<Target>) {
        val id = node.autofillId
        val hint = node.autofillHints?.firstOrNull()
        if (id != null && hint != null) out += Target(id, hint)
        for (i in 0 until node.childCount) walk(node.getChildAt(i), out)
    }
}
