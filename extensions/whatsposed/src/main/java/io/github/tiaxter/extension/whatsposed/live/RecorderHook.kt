package io.github.tiaxter.extension.whatsposed.live

import android.util.Log
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Follows the voice messages that WhatsApp records. The listener is called on the thread of WhatsApp. */
internal class RecorderHook(
    private val bridge: WhatsPosedBridge,
    private val listener: Listener
) {

    /** What WhatsApp asks of the microphone; null when unknown. */
    class Input(val source: Int?, val rate: Int?)

    interface Listener {
        /** Also when recording resumes after a pause. */
        fun onStarted(recorder: Any, input: Input)
        fun onPaused(recorder: Any)
        fun onStopped(recorder: Any)

        /** The recorder is gone, stopped or not. */
        fun onReleased(recorder: Any)
    }

    private val inputs = Collections.synchronizedMap(WeakHashMap<Any, Input>())
    private val methodsHooked = AtomicBoolean()

    fun install(loader: ClassLoader) {
        val recorder = CLASSES.firstNotNullOfOrNull { runCatching { loader.loadClass(it) }.getOrNull() }
            ?: throw ClassNotFoundException("OpusRecorder")
        recorder.declaredConstructors.forEach { constructor ->
            bridge.hook(constructor, isBefore = false) { instance, arguments ->
                if (instance == null) return@hook
                inputs[instance] = readInput(arguments)
                // The methods are native: they are hooked once the constructor has made WhatsApp load its library
                // and link them, because linking a method that is already hooked is not safe everywhere.
                if (methodsHooked.compareAndSet(false, true)) hookMethods(recorder)
            }
        }
    }

    private fun hookMethods(recorder: Class<*>) {
        fun method(name: String): Method? =
            recorder.declaredMethods.firstOrNull { it.name == name && it.parameterTypes.isEmpty() }

        fun hook(name: String, isBefore: Boolean, action: (Any) -> Unit) {
            val method = method(name) ?: throw NoSuchMethodException("OpusRecorder.$name")
            bridge.hook(method, isBefore) { instance, _ -> if (instance != null) action(instance) }
        }
        // Ends first: without them, starting would leave the window open
        hook("stop", isBefore = true, listener::onStopped)
        hook(if (method("freeNative") != null) "freeNative" else "close", isBefore = true, listener::onReleased)
        hook("pause", isBefore = true, listener::onPaused)
        hook("start", isBefore = false) { listener.onStarted(it, inputs[it] ?: Input(null, null)) }
    }

    private fun readInput(arguments: Array<*>): Input {
        val config = arguments.firstOrNull { it?.javaClass?.simpleName == "OpusRecorderConfig" }
        fun read(name: String): Int? = config?.runCatching {
            javaClass.getDeclaredField(name).apply { isAccessible = true }.getInt(this)
        }?.onFailure { Log.w(TAG, "OpusRecorderConfig has no $name", it) }?.getOrNull()
        return Input(read("audioSource"), read("sampleRate")?.takeIf { it > 0 })
    }

    private companion object {
        private const val TAG = "LiveTranscription"
        private val CLASSES =
            listOf("com.whatsapp.infra.media.util.OpusRecorder", "com.whatsapp.util.OpusRecorder")
    }
}
