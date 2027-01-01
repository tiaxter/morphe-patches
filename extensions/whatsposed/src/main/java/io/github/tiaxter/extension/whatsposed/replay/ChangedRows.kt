package io.github.tiaxter.extension.whatsposed.replay

import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import io.github.tiaxter.extension.whatsposed.summary.VoiceMessages

/** Calls [onRow] on the main thread with each row of the open chat that WhatsApp has filled, or that has a new panel. */
internal class ChangedRows(private val messages: VoiceMessages, private val onRow: (ViewGroup) -> Unit) {

    private val main = Handler(Looper.getMainLooper())
    private val changed = LinkedHashSet<ViewGroup>()

    fun observe() {
        messages.observe { rows ->
            // WhatsApp fills many rows at once, and only then puts them in the list
            if (changed.isEmpty()) main.post(::update)
            changed += rows
        }
        VoiceMessages.observePanels(onRow)
    }

    private fun update() {
        val views = changed.toList()
        changed.clear()
        for (view in views) {
            if (messages.isRow(view)) onRow(view)
            else for (i in 0 until view.childCount) (view.getChildAt(i) as? ViewGroup)?.let(onRow)
        }
    }
}
