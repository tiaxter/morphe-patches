package io.github.tiaxter.extension.whatsposed.summary

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.tiaxter.extension.whatsposed.live.Icon

/** The two round buttons, one above the other, next to the bubble of a voice message. */
internal class MessageButtons private constructor(private val row: ViewGroup, private val column: LinearLayout) {

    /** The colour of the circles. */
    private var background = 0

    /** Where the player was when the buttons were placed. */
    private var playerX = 0f

    /** The icon of what is shown is crossed out, because a tap hides it. */
    fun show(isTranscriptShown: Boolean, isSummaryShown: Boolean) {
        column.visibility = View.VISIBLE
        column.getChildAt(0).isSelected = isTranscriptShown
        column.getChildAt(1).isSelected = isSummaryShown
    }

    /** The place right below the player, in the bubble. */
    fun below(): Pair<LinearLayout, Int>? {
        val bubble = row.find(BUBBLE) as? LinearLayout ?: return null
        if (bubble.orientation != LinearLayout.VERTICAL) return null
        val player = player(bubble) ?: return null
        return bubble to bubble.indexOfChild(player) + 1
    }

    /** The part of [bubble] with the picture. */
    private fun player(bubble: View): View? =
        generateSequence(row.find(PICTURE)) { it.parent as? View }.firstOrNull { it.parent === bubble }

    /**
     * Moves the buttons with the bubble, when it is dragged to reply. WhatsApp moves only its own views, so this is done
     * before each frame.
     */
    private fun follow() {
        val player = row.find(BUBBLE)?.let(::player) ?: return
        val distance = player.xInRow() - playerX
        if (column.translationX != distance) column.translationX = distance
    }

    /** With what moves it while it is dragged, that is not in its bounds. */
    private fun View.xInRow(): Float {
        var x = 0f
        var view = this
        while (view !== row) {
            val parent = view.parent as? View ?: break
            x += view.x - parent.scrollX
            view = parent
        }
        return x
    }

    /**
     * Puts the buttons at the right of the bubble, or at its left if there is no room, as in sent messages. The row of
     * WhatsApp has a layout of its own that does not know them, so this is done after it.
     */
    private fun place() {
        val bubble = row.find(BUBBLE) ?: return
        val player = row.find(PICTURE)?.parent as? View ?: bubble
        val size = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        column.measure(size, size)
        val width = column.measuredWidth
        val height = column.measuredHeight
        val gap = row.dp(GAP)

        val bounds = bubble.boundsInRow()
        val left = when {
            bounds.right + gap + width <= row.width -> bounds.right + gap
            bounds.left - gap - width >= 0 -> bounds.left - gap - width
            else -> row.width - width
        }
        val top = (player.boundsInRow().centerY() - height / 2).coerceAtMost(row.height - height).coerceAtLeast(0)
        column.layout(left, top, left + width, top + height)
        // A layout during a drag can keep the distance, or not
        playerX = player(bubble)?.let { it.boundsInRow().left.toFloat() } ?: 0f
    }

    /** The buttons look like small bubbles of the same message. */
    private fun paint(accent: Int) {
        val bubble = row.find(BUBBLE)?.boundsInRow() ?: return
        val kind = kind(bubble)
        val color = colors[kind]
        paint(accent, color ?: if (kind.first) 0xFF1F2C34.toInt() else 0xFFFFFFFF.toInt())
        if (color != null || (attempts[kind] ?: 0) >= MAX_ATTEMPTS) return

        // The row cannot be drawn while it is laid out
        attempts[kind] = (attempts[kind] ?: 0) + 1
        row.post {
            val picture = row.find(PICTURE)
            if (picture != null && row.isAttachedToWindow && row.width > 0) {
                val bounds = picture.boundsInRow()
                // Only next to the picture, because the summary has a colour of its own
                val area = Rect(bubble.left, bounds.top, bubble.right, bounds.bottom)
                BubbleColor.of(row, area, bounds)?.let {
                    colors[kind] = it
                    paint(accent, it)
                }
            }
        }
    }

    /**
     * If the time of the message is in the bubble and over nothing else. Without a line of text below the player, WhatsApp
     * can move it next to the length of the message, but not in every bubble.
     */
    fun isTimeClear(): Boolean {
        val bubble = row.find(BUBBLE) as? ViewGroup ?: return false
        val date = row.find(DATE) ?: return false
        val picture = row.find(PICTURE)?.boundsInRow() ?: return false
        val time = date.boundsInRow()
        if (time.isEmpty || !bubble.boundsInRow().contains(time)) return false
        // The player is at the height of the picture
        if (Rect.intersects(time, picture) || time.top < picture.centerY()) return false

        fun isCovered(view: View): Boolean = when {
            view === date || view.visibility != View.VISIBLE -> false
            view is ViewGroup -> (0 until view.childCount).any { isCovered(view.getChildAt(it)) }
            view is TextView -> textBounds(view)?.let { Rect.intersects(it, time) } == true
            else -> false
        }
        return !isCovered(bubble)
    }

    /** Where the words are, because the view can be as wide as the bubble. */
    private fun textBounds(view: TextView): Rect? {
        val layout = view.layout?.takeIf { view.text.isNotBlank() } ?: return null
        val bounds = view.boundsInRow()
        val lines = 0 until layout.lineCount
        val start = bounds.left + view.totalPaddingLeft
        return Rect(
            start + lines.minOf { layout.getLineLeft(it) }.toInt(), bounds.top,
            start + lines.maxOf { layout.getLineRight(it) }.toInt(), bounds.bottom
        )
    }

    private fun kind(bubble: Rect): Pair<Boolean, Boolean> {
        val isDark = row.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        // Sent messages have another colour, and are at the right
        return isDark to (bubble.left > row.width - bubble.right)
    }

    /** [accent], unless it cannot be read on the bubble. */
    fun readable(accent: Int): Int {
        val color = row.find(BUBBLE)?.let { colors[kind(it.boundsInRow())] } ?: return accent
        return BubbleColor.readable(accent, color or (0xFF shl 24))
    }

    private fun paint(accent: Int, color: Int) {
        if (background == color) return
        background = color
        val iconColor = BubbleColor.readable(accent, color or (0xFF shl 24))
        listOf(Icon.transcript(), Icon.sparkles()).forEachIndexed { index, icon ->
            val button = column.getChildAt(index) as ImageView
            val circle = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
            }
            val ripple = ColorStateList.valueOf(iconColor and 0xFFFFFF or (0x55 shl 24))
            button.background = RippleDrawable(ripple, circle, null)
            button.setImageDrawable(StateListDrawable().apply {
                val size = row.dp(ICON_SIZE)
                addState(intArrayOf(android.R.attr.state_selected), Icon(size, iconColor, icon, isSlashed = true))
                addState(intArrayOf(), Icon(size, iconColor, icon))
            })
        }
    }

    private fun View.boundsInRow() = Rect(0, 0, width, height).also { row.offsetDescendantRectToMyCoords(this, it) }

    companion object {
        private const val TAG = "VoiceSummary"

        // Names of WhatsApp. Only voice messages have the picture of who speaks, next to the player
        private const val BUBBLE = "main_layout"
        private const val PICTURE = "conversation_row_voice_note_profile_avatar"

        private const val DATE = "date_wrapper"

        private const val SIZE = 26
        private const val ICON_SIZE = 15
        private const val GAP = 6
        private var isLayoutReported = false

        // By dark theme and sent message
        private val colors = HashMap<Pair<Boolean, Boolean>, Int>()
        private val attempts = HashMap<Pair<Boolean, Boolean>, Int>()
        private const val MAX_ATTEMPTS = 5

        /** If [view] has more than a part of the message in it: the player, the time or the whole bubble. */
        fun isMessage(view: ViewGroup) = listOf(PICTURE, DATE, BUBBLE).any { view.find(it) != null }

        fun find(row: ViewGroup): MessageButtons? =
            row.findViewWithTag<LinearLayout>(VoiceSummary.BUTTONS)?.let { MessageButtons(row, it) }

        /** Returns null if [row] is not a voice message, or has another layout than the known one. */
        fun add(
            row: ViewGroup, accent: Int, transcribe: String, summarize: String,
            onTranscribe: () -> Unit, onSummarize: () -> Unit
        ): MessageButtons? {
            if (row.find(PICTURE) == null) return null
            if (row.find(BUBBLE) == null) {
                if (!isLayoutReported) Log.w(TAG, "No place for the buttons")
                isLayoutReported = true
                return null
            }

            fun button(description: String, onClick: () -> Unit) = ImageView(row.context).apply {
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = description
                setOnClickListener { onClick() }
            }

            val size = row.dp(SIZE)
            val column = LinearLayout(row.context).apply {
                tag = VoiceSummary.BUTTONS
                orientation = LinearLayout.VERTICAL
                addView(button(transcribe, onTranscribe), LinearLayout.LayoutParams(size, size))
                addView(
                    button(summarize, onSummarize),
                    LinearLayout.LayoutParams(size, size).apply { topMargin = dp(GAP) }
                )
            }
            row.addView(column, ViewGroup.LayoutParams(size, size * 2 + row.dp(GAP)))
            val buttons = MessageButtons(row, column)
            row.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                try {
                    if (column.visibility == View.VISIBLE) {
                        buttons.place()
                        buttons.paint(accent)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Cannot place the buttons", e)
                }
            }
            val follow = ViewTreeObserver.OnPreDrawListener {
                if (column.visibility == View.VISIBLE) buttons.follow()
                true
            }
            row.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) = view.viewTreeObserver.addOnPreDrawListener(follow)
                override fun onViewDetachedFromWindow(view: View) = view.viewTreeObserver.removeOnPreDrawListener(follow)
            })
            if (row.isAttachedToWindow) row.viewTreeObserver.addOnPreDrawListener(follow)
            return buttons
        }

        private fun View.find(name: String): View? =
            resources.getIdentifier(name, "id", context.packageName).takeIf { it != 0 }?.let { findViewById(it) }

        private fun View.dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    }
}
