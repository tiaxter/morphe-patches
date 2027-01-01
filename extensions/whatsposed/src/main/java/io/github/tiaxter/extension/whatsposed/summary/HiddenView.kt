package io.github.tiaxter.extension.whatsposed.summary

import android.graphics.Rect
import android.view.View

/** Hides [view], that WhatsApp was showing, until [show]. With [keepsSpace] its place stays empty. */
internal class HiddenView(val view: View, val keepsSpace: Boolean = false) {

    private val wasEnabled = view.isEnabled
    private val alpha = view.alpha
    private var corrections = 0

    /** WhatsApp can show the view again without filling the row. */
    private val keepHidden = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        if (view.visibility != View.GONE && corrections++ < MAX_CORRECTIONS) view.post(::collapse)
    }
    private var isHidden = true

    init {
        view.clipBounds = Rect()
        // Not every version of Android respects empty bounds
        view.alpha = 0f
        if (keepsSpace) {
            // No taps on links that are not seen
            view.isEnabled = false
        } else {
            collapse()
            view.addOnLayoutChangeListener(keepHidden)
        }
    }

    // A height of 0 would leave the width, and some layouts do not respect it
    private fun collapse() {
        if (isHidden) view.visibility = View.GONE
    }

    fun show() {
        isHidden = false
        view.clipBounds = null
        view.alpha = alpha
        if (keepsSpace) {
            view.isEnabled = wasEnabled
        } else {
            view.removeOnLayoutChangeListener(keepHidden)
            view.visibility = View.VISIBLE
        }
    }

    private companion object {
        private const val MAX_CORRECTIONS = 5
    }
}
