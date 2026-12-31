package io.github.tiaxter.extension.whatsposed.summary

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup

/**
 * Hides [view] until [show], and with [keepsSpace] leaves its place empty. Its visibility is not used, because WhatsApp
 * changes it when it uses the row again.
 */
internal class HiddenView(private val view: View, private val keepsSpace: Boolean = false) {

    private val height = view.layoutParams.height
    private val margins = (view.layoutParams as? ViewGroup.MarginLayoutParams)?.let { it.topMargin to it.bottomMargin }

    private val wasEnabled = view.isEnabled
    private val alpha = view.alpha

    init {
        view.clipBounds = Rect()
        // Not every version of Android respects empty bounds
        view.alpha = 0f
        // No taps on links that are not seen
        if (keepsSpace) view.isEnabled = false else change(0, margins?.let { 0 to 0 })
    }

    fun show() {
        view.clipBounds = null
        view.alpha = alpha
        if (keepsSpace) view.isEnabled = wasEnabled
        // Unless WhatsApp gave it another height
        else if (view.layoutParams.height == 0) change(height, margins)
    }

    private fun change(height: Int, margins: Pair<Int, Int>?) {
        val parameters = view.layoutParams
        parameters.height = height
        if (margins != null && parameters is ViewGroup.MarginLayoutParams) {
            parameters.topMargin = margins.first
            parameters.bottomMargin = margins.second
        }
        view.layoutParams = parameters
    }
}
