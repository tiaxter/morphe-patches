package io.github.tiaxter.extension.whatsposed.summary

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.BatteryManager
import android.os.PowerManager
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

        /** A few minutes after the last summary, even if WhatsApp is still open. */
        WHEN_UNUSED("unused"),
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

    private val isAutomatic = LongMessages.minutes(preferences) != null
    private val savesBattery = preferences.getBoolean("summary_save_battery", true)

    /** Whether the battery is good enough to work before anything is asked for. */
    fun mayWorkAhead(context: Context): Boolean {
        if (!savesBattery) return true
        if (context.getSystemService(PowerManager::class.java).isPowerSaveMode) return false
        val battery = context.getSystemService(BatteryManager::class.java)
        // Not every phone knows the level: then it is 0 or less
        val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return battery.isCharging || level <= 0 || level >= MINIMUM_BATTERY
    }

    val needsScreen get() = load != Load.ON_REQUEST || unload == Unload.AFTER_CLOSING || isAutomatic

    private companion object {
        private const val MINIMUM_BATTERY = 20
    }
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
