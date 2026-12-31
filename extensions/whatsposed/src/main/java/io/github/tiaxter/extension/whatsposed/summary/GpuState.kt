package io.github.tiaxter.extension.whatsposed.summary

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build

/**
 * Remembers whether the models work on the graphics processor. Some drivers close the whole process instead of
 * reporting an error, so what was running when it was closed is remembered too.
 */
internal class GpuState(private val context: Context) {

    private val state = context.getSharedPreferences("summary_gpu", Context.MODE_PRIVATE)

    var isUsable: Boolean
        get() = state.getString(KEY_BROKEN, null) != VERSION
        set(value) {
            // Written at once, because the process can be closed at any time
            state.edit().putString(KEY_BROKEN, if (value) null else VERSION).commit()
        }

    /** Whether the small model that comes with the main one, to write faster, works too. */
    var isDrafterUsable: Boolean
        get() = state.getString(KEY_DRAFTER_BROKEN, null) != VERSION
        private set(value) {
            state.edit().putString(KEY_DRAFTER_BROKEN, if (value) null else VERSION).commit()
        }

    init {
        if (state.getBoolean(KEY_RUNNING, false)) {
            if (hasCrashed()) giveUp(state.getBoolean(KEY_DRAFTING, false))
            state.edit().remove(KEY_RUNNING).commit()
        }
    }

    /** After a failure: if it was [withDrafter], the next attempt is without it, or else without the GPU. */
    fun giveUp(withDrafter: Boolean) {
        if (withDrafter) isDrafterUsable = false else isUsable = false
    }

    fun <T> use(withDrafter: Boolean, action: () -> T): T {
        state.edit().putBoolean(KEY_RUNNING, true).putBoolean(KEY_DRAFTING, withDrafter).commit()
        try {
            return action()
        } finally {
            state.edit().remove(KEY_RUNNING).commit()
        }
    }

    /** Android also closes the process when it needs memory, which says nothing about the graphics processor. */
    private fun hasCrashed(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return true
        val exits = context.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(context.packageName, 0, 20)
        val last = exits.firstOrNull { it.processName.endsWith(PROCESS) } ?: return true
        return last.reason == ApplicationExitInfo.REASON_CRASH_NATIVE || last.reason == ApplicationExitInfo.REASON_CRASH
    }

    private companion object {
        private const val KEY_BROKEN = "broken"
        private const val KEY_DRAFTER_BROKEN = "drafter_broken"
        private const val KEY_RUNNING = "running"
        private const val KEY_DRAFTING = "drafting"

        /** The one of the patch that adds the service. */
        private const val PROCESS = ":summary"

        /** Of LiteRT-LM: another one can work where this does not. */
        private const val VERSION = "0.21.0"
    }
}
