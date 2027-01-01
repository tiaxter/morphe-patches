package io.github.tiaxter.extension.whatsposed.summary

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import io.github.tiaxter.extension.whatsposed.contextOf
import io.github.tiaxter.extension.whatsposed.string
import java.lang.reflect.Proxy
import java.text.NumberFormat

/**
 * The choice of the model in the settings of WhatsPosed: one list for those on the GPU and one for those on the CPU,
 * which a ListPreference cannot show. [preference] is a plain androidx Preference. The patch checks what is found by
 * name here.
 */
internal class SummaryModelSetting private constructor(private val preference: Any, private val knownStringId: Int) {

    private val context = contextOf(preference)
    private val preferences: SharedPreferences =
        context.getSharedPreferences("${context.packageName}_preferences", Context.MODE_PRIVATE)

    private fun setUp() {
        showChosen()
        val listener = preferenceClass.getDeclaredField("mOnClickListener").apply { isAccessible = true }
        listener.set(preference, Proxy.newProxyInstance(listener.type.classLoader, arrayOf(listener.type)) { proxy, method, arguments ->
            when (method.name) {
                "onPreferenceClick" -> {
                    try {
                        showList()
                    } catch (e: Exception) {
                        Log.e(TAG, "Cannot show the models", e)
                    }
                    true
                }
                "equals" -> proxy === arguments?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                else -> method.name
            }
        })
    }

    private val preferenceClass = generateSequence<Class<*>>(preference.javaClass) { it.superclass }
        .first { it.name == "androidx.preference.Preference" }

    private fun showChosen() {
        preferenceClass.getMethod("setSummary", CharSequence::class.java)
            .invoke(
                preference,
                SummaryModel.chosen(preferences)
                    ?.let { text("summary_model_sum", "${it.plainName} · ${if (it.usesGpu) "GPU" else "CPU"}") }
                    ?: text("summary_model_missing")
            )
    }

    private fun showList() {
        var dialog: Dialog? = null
        val chosen = SummaryModel.chosen(preferences)
        val group = RadioGroup(context).apply { setPadding(dp(24), dp(8), dp(24), dp(8)) }

        fun addChoice(model: SummaryModel?, label: CharSequence) {
            val button = RadioButton(context).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(color(android.R.attr.textColorPrimary))
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(48)
                setPadding(dp(12), dp(6), 0, dp(6))
                isChecked = model == chosen
                setOnClickListener {
                    // WhatsPosed then asks to restart WhatsApp
                    preferences.edit().putString(KEY, model?.id ?: NONE).apply()
                    showChosen()
                    if (model == null) VoiceSummary.removeUnusedModels(preference)
                    dialog?.dismiss()
                }
            }
            group.addView(button, RadioGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }

        addChoice(null, withDetails(text("summary_model_none"), text("summary_model_none_sum"), DETAILS_SIZE))
        for ((isOnGpu, models) in SummaryModel.all.groupBy { it.usesGpu }) {
            group.addView(
                title(if (isOnGpu) "GPU" else "CPU", text(if (isOnGpu) "summary_model_gpu" else "summary_model_cpu")),
                RadioGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            )
            models.forEach { addChoice(it, withDetails(it.plainName, details(it), DETAILS_SIZE)) }
        }

        val scroll = ScrollView(context).apply { addView(group) }
        dialog = dialog(scroll).apply {
            show()
            getButton(AlertDialog.BUTTON_NEGATIVE)?.isAllCaps = false
        }
        scroll.post {
            val button = group.findViewById<View>(group.checkedRadioButtonId) ?: return@post
            if (button.bottom > scroll.height) scroll.scrollTo(0, button.top - scroll.height / 2)
        }
    }

    /** Looks like the other dialogs of WhatsPosed. R8 left their builder without the methods that this needs. */
    private fun dialog(content: View): AlertDialog =
        AlertDialog.Builder(context)
            .setTitle(text("summary_model"))
            .setView(content)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
            .apply {
                val background = GradientDrawable().apply {
                    cornerRadius = dp(28).toFloat()
                    color = themeColor("colorSurfaceContainerHigh") ?: color(android.R.attr.colorBackground)
                }
                window?.setBackgroundDrawable(InsetDrawable(background, dp(24)))
            }

    /** A colour of the Material theme of WhatsPosed. */
    private fun themeColor(name: String): ColorStateList? {
        val attribute = context.resources.getIdentifier(
            name, "attr", context.resources.getResourcePackageName(knownStringId)
        )
        val value = TypedValue()
        if (attribute == 0 || !context.theme.resolveAttribute(attribute, value, true)) return null
        return color(attribute)
    }

    private fun title(name: String, details: String) = TextView(context).apply {
        text = withDetails(name, details, DETAILS_SIZE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(color(android.R.attr.colorPrimary))
        setPadding(0, dp(16), 0, dp(4))
        isAccessibilityHeading = true
    }

    private fun details(model: SummaryModel): String {
        val size = NumberFormat.getInstance(context.resources.configuration.locales[0])
            .apply { maximumFractionDigits = 1 }
            .format(model.megabytes / 1000.0)
        val description = text("summary_model_" + model.id.replace(Regex("[^a-z0-9]"), "_"))
        return text("summary_model_size", description, size, model.minimumMemoryGb)
    }

    private fun withDetails(name: String, details: String, size: Float) = SpannableStringBuilder(name).apply {
        append('\n').append(details)
        val start = name.length + 1
        setSpan(RelativeSizeSpan(size), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(
            ForegroundColorSpan(color(android.R.attr.textColorSecondary).defaultColor),
            start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
    }

    private val SummaryModel.plainName get() = name.removeSuffix(" (GPU)")

    private fun color(attribute: Int): ColorStateList {
        val attributes = context.obtainStyledAttributes(intArrayOf(attribute))
        try {
            return attributes.getColorStateList(0) ?: ColorStateList.valueOf(attributes.getColor(0, 0))
        } finally {
            attributes.recycle()
        }
    }

    private fun text(name: String, vararg arguments: Any) = context.string(knownStringId, name, *arguments).orEmpty()

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    companion object {
        private const val TAG = "SummaryModelSetting"
        private const val KEY = "summary_model"
        private const val NONE = "none"
        private const val DETAILS_SIZE = 0.85f

        /** Called when the settings are opened, with the preference of the model. */
        @JvmStatic
        fun setUp(preference: Any?, knownStringId: Int) {
            if (preference == null) return
            try {
                SummaryModelSetting(preference, knownStringId).setUp()
            } catch (e: Exception) {
                // The other settings must work anyway
                Log.e(TAG, "The model cannot be chosen", e)
            }
        }
    }
}
