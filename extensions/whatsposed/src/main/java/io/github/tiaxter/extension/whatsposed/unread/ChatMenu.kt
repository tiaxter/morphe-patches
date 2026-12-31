package io.github.tiaxter.extension.whatsposed.unread

import android.app.Activity
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.TextView
import io.github.tiaxter.extension.whatsposed.live.Icon
import io.github.tiaxter.extension.whatsposed.live.WhatsPosedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap
import java.util.concurrent.Executors

/** Adds an item to the menu ⋮ of the selected chat, only if [isOffered] for it. */
internal class ChatMenu(
    private val bridge: WhatsPosedBridge,
    private val title: (Activity) -> String,
    /** Called on a thread of its own. */
    private val isOffered: (activity: Activity, chat: String) -> Boolean,
    private val onClick: (activity: Activity, chat: String) -> Unit
) {
    /** What the menu was prepared for: with the same count in the same menu, the selection did not change. */
    private class Prepared(val menu: WeakReference<Menu>, val title: String) {
        var hasItem = false
        var isCorrected = false
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, TAG).apply { isDaemon = true } }

    // Used on the main thread
    private val observed = WeakHashMap<Activity, Unit>()
    private val prepared = WeakHashMap<Activity, Prepared>()
    private val kept = HashSet<Method>()

    fun observe() {
        bridge.hook(Activity::class.java.getDeclaredMethod("onResume"), isBefore = false) { activity, _ ->
            if (activity is Activity && activity.javaClass.simpleName in ACTIVITIES) observe(activity)
        }
    }

    private fun observe(activity: Activity) {
        if (observed.put(activity, Unit) != null) return
        val reference = WeakReference(activity)
        activity.window.decorView.viewTreeObserver.addOnGlobalLayoutListener(
            ViewTreeObserver.OnGlobalLayoutListener { reference.get()?.let { guard { update(it) } } }
        )
    }

    /** Called at every layout of the list, so it must do nothing if nothing changed. */
    private fun update(activity: Activity) {
        val bar = barOf(activity)
        val menu = bar?.let(ChatSelection::menuOf)
        if (bar == null || menu == null) {
            prepared.remove(activity)
            return
        }
        val title = titleOf(bar)
        val old = prepared[activity]
        if (old != null && old.menu.get() === menu && old.title == title &&
            old.hasItem == (menu.findItem(ITEM) != null)
        ) {
            if (old.hasItem && !old.isCorrected && bar.findViewById<View>(ITEM) != null) {
                old.isCorrected = true
                Log.w(TAG, "WhatsApp put the item in the bar")
                menu.findItem(ITEM).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
            }
            return
        }

        val new = Prepared(WeakReference(menu), title)
        prepared[activity] = new
        menu.removeItem(ITEM)
        // The number is not there yet at the first layout
        val chat = selectedIn(menu, title) ?: return
        worker.execute {
            val isOffered = try {
                isOffered(activity, chat)
            } catch (e: Exception) {
                Log.e(TAG, "Cannot read the chat", e)
                false
            }
            Log.i(TAG, if (isOffered) "The chat has unread messages" else "The chat has no number of unread messages")
            if (isOffered) main.post { guard { if (prepared[activity] === new) add(activity, menu, new) } }
        }
    }

    private fun add(activity: Activity, menu: Menu, prepared: Prepared) {
        prepared.hasItem = true
        if (menu.findItem(ITEM) != null) return
        val item = menu.add(Menu.NONE, ITEM, Menu.NONE, title(activity))
        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        // WhatsApp gives it the colour of the other icons when the menu opens
        val size = (ICON_SIZE * activity.resources.displayMetrics.density).toInt()
        item.icon = Icon(size, Color.GRAY, Icon.sparkles())
        item.setOnMenuItemClickListener {
            guard {
                val bar = barOf(activity)
                // The selection could be another one with the same count
                val chat = bar?.let { selectedIn(menu, titleOf(it)) }
                if (chat != null) {
                    bar.findViewById<View>(id(activity, "action_mode_close_button"))?.performClick()
                    onClick(activity, chat)
                }
            }
            true
        }
        keepInMenu(item)
    }

    /**
     * When ⋮ is tapped, just before its menu opens, WhatsApp moves to the bar every item with an id that it does not
     * know. This puts back only the one of this class. The method is of Android, so its name does not change.
     */
    private fun keepInMenu(item: MenuItem) {
        val method = item.javaClass.getMethod("setShowAsAction", Int::class.java)
        if (!kept.add(method)) return
        bridge.hook(method, isBefore = false) { changed, arguments ->
            if (changed is MenuItem && changed.itemId == ITEM && arguments[0] != MenuItem.SHOW_AS_ACTION_NEVER) {
                changed.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
            }
        }
    }

    /** The selected chat, if the number that WhatsApp shows says that it is the only one. */
    private fun selectedIn(menu: Menu, title: String): String? =
        if (title.toIntOrNull() == 1) ChatSelection.find(menu) else null

    private fun barOf(activity: Activity): View? =
        activity.findViewById<View>(id(activity, "action_mode_bar"))?.takeIf { it.isShown }

    /** The number of selected chats, as WhatsApp shows it. */
    private fun titleOf(bar: View): String {
        val views = ArrayDeque<View>().apply { add(bar) }
        while (views.isNotEmpty()) {
            val view = views.removeFirst()
            if (view.javaClass.name.endsWith("ActionMenuView")) continue
            if (view is TextView && view.text.isNotBlank()) return view.text.toString().trim()
            if (view is ViewGroup) for (i in 0 until view.childCount) views += view.getChildAt(i)
        }
        return ""
    }

    private val ids = HashMap<String, Int>()

    private fun id(activity: Activity, name: String) =
        ids.getOrPut(name) { activity.resources.getIdentifier(name, "id", activity.packageName) }

    /** An error here must not reach WhatsApp. */
    private fun guard(action: () -> Unit) {
        try {
            action()
        } catch (e: Throwable) {
            Log.e(TAG, "Menu of the chats failed", e)
        }
    }

    companion object {
        private const val TAG = "UnreadSummary"
        private const val ICON_SIZE = 24

        /** Any number that WhatsApp does not use. */
        const val ITEM = 0x54585255

        private val ACTIVITIES = setOf("HomeActivity", "ArchivedConversationsActivity")
    }
}
