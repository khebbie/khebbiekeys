package org.futo.inputmethod.latin.llm

/**
 * JNI bridge to libkhebbie_llm.so (modern llama.cpp).
 * Keep this surface tiny; all logic lives in SentenceCorrector.kt.
 */
object KhebbieLlm {
    init {
        System.loadLibrary("khebbie_llm")
    }

    external fun nativeLoad(path: String, nCtx: Int, nThreads: Int): Long
    external fun nativeFormatChat(handle: Long, system: String, user: String): String?
    external fun nativeGenerate(handle: Long, prompt: String, maxTokens: Int): String?
    external fun nativeFree(handle: Long)
}
