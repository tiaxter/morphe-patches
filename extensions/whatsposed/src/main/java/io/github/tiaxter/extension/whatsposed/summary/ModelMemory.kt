package io.github.tiaxter.extension.whatsposed.summary

import android.app.Activity
import android.content.SharedPreferences
import io.github.tiaxter.extension.whatsposed.live.WhatsPosedBridge

/** The settings for when the model is loaded and when it leaves the memory. The values are those in arrays.xml. */
internal class ModelMemory(preferences: SharedPreferences) {

    enum class Load(val value: String) {
        ON_REQUEST("request"),
        ON_START("start"),

        /** When a voice message without a summary is on the screen. */
        ON_VOICE_MESSAGE("voice")
    }

    enum class Unload(val value: String) {
        AFTER_SUMMARY("summary"),
        AFTER_CLOSING("closing"),

        /** Only when the process of WhatsApp ends. */
        NEVER("never")
    }

    val load = preferences.getString("summary_load", null).let { value ->
        Load.entries.firstOrNull { it.value == value } ?: Load.ON_REQUEST
    }
    val unload = preferences.getString("summary_unload", null).let { value ->
        Unload.entries.firstOrNull { it.value == value } ?: Unload.AFTER_SUMMARY
    }

    val needsScreen get() = load != Load.ON_REQUEST || unload == Unload.AFTER_CLOSING
}

/** Whether WhatsApp is on the screen. Must be created while WhatsApp starts, before its first activity. */
internal class Screen(bridge: WhatsPosedBridge) {

    private val activities = HashSet<Any>()
    private val listeners = mutableListOf<(Activity) -> Unit>()
    val isOn get() = activities.isNotEmpty()

    init {
        fun observe(method: String, action: (Activity) -> Unit) =
            bridge.hook(Activity::class.java.getDeclaredMethod(method), isBefore = false) { instance, _ ->
                val wasOn = isOn
                (instance as? Activity)?.let {
                    action(it)
                    if (isOn != wasOn) listeners.forEach { listener -> listener(it) }
                }
            }
        // When another activity opens, it starts before the old one stops
        observe("onStart") { activities += it }
        observe("onStop") { activities -= it }
    }

    /** [listener] gets the activity that started or stopped. */
    fun onChange(listener: (Activity) -> Unit) {
        listeners += listener
    }
}
