package io.github.tiaxter.extension.whatsposed.unread

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.Configuration
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Shows the progress and then the summary, above the list of the chats. */
internal class UnreadDialog(activity: Activity, title: String, onClosed: () -> Unit) {

    private val density = activity.resources.displayMetrics.density
    private val note = text(activity, 13f).apply { alpha = 0.7f }
    private val body = text(activity, 16f).apply {
        setLineSpacing(0f, 1.15f)
        setPadding(0, dp(12), 0, 0)
    }
    private val dialog = AlertDialog.Builder(
        activity,
        if (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        ) android.R.style.Theme_DeviceDefault_Dialog_Alert
        else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
    )
        .setTitle(title)
        .setView(ScrollView(activity).apply {
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(24), dp(8), dp(24), dp(8))
                addView(note)
                addView(body)
            }, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        .setNegativeButton(android.R.string.cancel, null)
        // Replaced in show, because this one would close the dialog
        .setPositiveButton(android.R.string.copy, null)
        .setOnDismissListener { onClosed() }
        .create()

    init {
        // A touch outside would throw away a summary that took time
        dialog.setCanceledOnTouchOutside(false)
        dialog.show()
        show(null, "")
    }

    /** What was read and what was not. */
    fun setNote(text: String) {
        note.text = text
    }

    /** [action] is the other button, with its label. */
    fun show(action: Pair<CharSequence, () -> Unit>?, text: String) {
        if (body.text.toString() != text) body.text = text
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            visibility = if (action == null) View.GONE else View.VISIBLE
            this.text = action?.first
            setOnClickListener { action?.second?.invoke() }
        }
    }

    fun showResult(text: String) {
        body.setTextIsSelectable(true)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setText(android.R.string.ok)
        val context = dialog.context
        show(context.getText(android.R.string.copy) to {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, text))
        }, text)
    }

    private fun text(activity: Activity, size: Float) =
        TextView(activity).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            setTextColor(
                if (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                    Configuration.UI_MODE_NIGHT_YES
                ) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt()
            )
        }

    private fun dp(value: Int) = (value * density).toInt()
}
