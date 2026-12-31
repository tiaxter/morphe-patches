package io.github.tiaxter.extension.whatsposed.summary

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.InputData
import com.google.ai.edge.litertlm.ResponseCallback
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.Session
import com.google.ai.edge.litertlm.SessionConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingMode
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch

/** LiteRT-LM by Google, on the graphics processor, or on the main one if the first does not work on this phone. */
internal class LiteRtEngine(
    private val context: Context, private val file: File, private val threads: Int, private val mayDraft: Boolean
) : SummaryEngine {

    private val gpu = GpuState(context)

    // Changed on the thread of the model, and also read on the main one to cancel
    private val lock = Any()
    private var running: Session? = null
    private var isCancelled = false

    override var isOnGpu = gpu.isUsable
        private set
    override val hasDrafter get() = mayDraft && isOnGpu && gpu.isDrafterUsable
    private var engine = open()

    /** Has read [readInstructions]. The summaries use copies of it. */
    private var reader: Session? = null
    private var readInstructions: String? = null

    private fun open(): Engine {
        while (isOnGpu) {
            try {
                return gpu.use(hasDrafter) { start(Backend.GPU()) }
            } catch (e: Exception) {
                giveUpGpu(e)
            }
        }
        return start(Backend.CPU(threads))
    }

    private fun start(backend: Backend): Engine {
        val engine = Engine(
            EngineConfig(
                modelPath = file.path,
                backend = backend,
                maxNumTokens = SummaryEngine.MAX_CONTEXT,
                // What is compiled for the graphics processor is kept there, so the next time it starts sooner
                cacheDir = context.cacheDir.path,
                // The summary is as good as without it. It is not faster on every phone, so this mode measures it, and
                // stops using it if it is slower
                speculativeDecodingConfig =
                    if (hasDrafter) SpeculativeDecodingConfig(SpeculativeDecodingMode.ADAPTIVE) else null
            )
        )
        engine.initialize()
        return engine
    }

    private fun giveUpGpu(cause: Exception) {
        Log.w(TAG, "The model does not work on the GPU" + if (hasDrafter) " with the drafter" else "", cause)
        gpu.giveUp(hasDrafter)
        isOnGpu = gpu.isUsable
    }

    /** Repeats [action] if it fails on the GPU: there without the drafter first, and then on the processor. */
    private fun <T> onGpuOrCpu(action: () -> T): T {
        while (isOnGpu) {
            try {
                return gpu.use(hasDrafter, action)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                giveUpGpu(e)
            }
            close()
            engine = open()
        }
        return action()
    }

    override fun setCancelled(cancelled: Boolean) = synchronized(lock) {
        isCancelled = cancelled
        if (cancelled) running?.cancelProcess()
        Unit
    }

    /** Runs [action] on [session], so that cancelling stops it. */
    private fun <T> cancellable(session: Session, action: () -> T): T {
        synchronized(lock) {
            if (isCancelled) throw CancellationException()
            running = session
        }
        try {
            return action()
        } finally {
            // When it is cancelled, a session can return early without an error, or fail
            val wasCancelled = synchronized(lock) {
                running = null
                isCancelled
            }
            if (wasCancelled) throw CancellationException()
        }
    }

    override fun prepare(instructions: String) {
        try {
            onGpuOrCpu { read(instructions) }
        } catch (_: CancellationException) {
            // The summary reads them again
        }
    }

    private fun read(instructions: String): Session {
        reader?.let { if (readInstructions == instructions) return it }
        closeReader()
        val session = engine.createSession(
            SessionConfig(
                // Close to the most likely words, because a summary must not be creative
                samplerConfig = SamplerConfig(topK = 40, topP = 0.9, temperature = 0.2, seed = 42),
                maxOutputTokens = SummaryEngine.MAX_TOKENS,
                // The prompt has it already
                applyPromptTemplate = false
            )
        )
        try {
            cancellable(session) { session.runPrefill(listOf(InputData.Text(instructions))) }
        } catch (e: Exception) {
            session.close()
            throw e
        }
        reader = session
        readInstructions = instructions
        return session
    }

    override fun summarize(
        instructions: String, transcript: String, ending: String, onText: (String) -> Unit
    ): String? {
        // There is no way to count the tokens before. In Italian and English they are longer than this
        if ((instructions.length + transcript.length + ending.length) / 3 + SummaryEngine.MAX_TOKENS >
            SummaryEngine.MAX_CONTEXT
        ) throw SummaryEngine.TextTooLong("${transcript.length} characters")

        // What people say must not be able to end their turn
        val text = transcript.replace("<|", "< |").replace("|>", "| >")
        return try {
            onGpuOrCpu {
                read(instructions).clone().use { session ->
                    cancellable(session) { write(session, text + ending, onText) }
                }
            }
        } catch (_: CancellationException) {
            null
        }
    }

    private fun write(session: Session, input: String, onText: (String) -> Unit): String {
        val answer = StringBuilder()
        val end = CountDownLatch(1)
        var error: Throwable? = null
        session.generateContentStream(listOf(InputData.Text(input)), object : ResponseCallback {
            override fun onNext(response: String) {
                answer.append(response)
                onText(answer.toString())
            }

            override fun onDone() = end.countDown()

            override fun onError(throwable: Throwable) {
                error = throwable
                end.countDown()
            }
        })
        end.await()
        error?.let { throw it }
        return answer.toString()
    }

    private fun closeReader() {
        reader?.close()
        reader = null
        readInstructions = null
    }

    override fun close() {
        try {
            closeReader()
            if (engine.isInitialized()) engine.close()
        } catch (e: Exception) {
            Log.w(TAG, "Cannot close the model", e)
        }
    }

    private companion object {
        private const val TAG = "VoiceSummary"
    }
}
