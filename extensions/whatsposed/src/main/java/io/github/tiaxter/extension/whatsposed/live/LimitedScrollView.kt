package io.github.tiaxter.extension.whatsposed.live

import android.content.Context
import android.widget.ScrollView

/** As high as its content, up to [maxHeight]. */
internal class LimitedScrollView(context: Context, private val maxHeight: Int) : ScrollView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = super.onMeasure(
        widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST)
    )
}
