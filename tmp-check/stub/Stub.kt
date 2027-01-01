@file:Suppress("UNUSED_PARAMETER")
package com.google.ai.edge.litertlm
sealed class Backend { class GPU : Backend(); class CPU(n: Int? = null) : Backend() }
class EngineConfig(modelPath: String, backend: Backend, maxNumTokens: Int, cacheDir: String, speculativeDecodingConfig: SpeculativeDecodingConfig?)
class SpeculativeDecodingConfig(m: SpeculativeDecodingMode)
enum class SpeculativeDecodingMode { ADAPTIVE }
class Engine(c: EngineConfig) { fun initialize() {}; fun isInitialized() = true; fun close() {}; fun createSession(c: SessionConfig) = Session() }
class SamplerConfig(topK: Int, topP: Double, temperature: Double, seed: Int)
class SessionConfig(samplerConfig: SamplerConfig, maxOutputTokens: Int, applyPromptTemplate: Boolean)
sealed class InputData { class Text(t: String) : InputData() }
interface ResponseCallback { fun onNext(response: String); fun onDone(); fun onError(throwable: Throwable) }
class Session : AutoCloseable { fun clone() = this; fun cancelProcess() {}; override fun close() {}; fun runPrefill(l: List<InputData>) {}; fun generateContentStream(l: List<InputData>, c: ResponseCallback) {} }
