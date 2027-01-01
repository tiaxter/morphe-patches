package io.github.tiaxter.extension.whatsposed.summary

import android.view.View
import android.view.ViewTreeObserver

// The chat must not stop, even if each layout asks for another one
private const val MAX_SKIPPED = 2
private var skipped = 0

/**
 * Calls [action] once, after the next layout and before it is drawn. If [action] changes the layout, that frame is
 * skipped, so that what was there before is not seen.
 */
internal fun View.beforeDraw(action: () -> Unit) {
    val view = this
    val observer = viewTreeObserver
    observer.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            // It can be another one, if the view was attached in the meantime
            (if (observer.isAlive) observer else view.viewTreeObserver).removeOnPreDrawListener(this)
            action()
            skipped = if (view.isLayoutRequested && skipped < MAX_SKIPPED) skipped + 1 else 0
            return skipped == 0
        }
    })
}
