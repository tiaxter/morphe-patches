package io.github.tiaxter.extension.whatsposed.summary

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup

/** Hides [view] until [show]. Its visibility is not used, because WhatsApp changes it when it uses the row again. */
internal class HiddenView(private val view: View) {

    private val height = view.layoutParams.height
    private val margins = (view.layoutParams as? ViewGroup.MarginLayoutParams)?.let { it.topMargin to it.bottomMargin }

    init {
        view.clipBounds = Rect()
        change(0, margins?.let { 0 to 0 })
    }

    fun show() {
        view.clipBounds = null
        // Unless WhatsApp gave it another height
        if (view.layoutParams.height == 0) change(height, margins)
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
