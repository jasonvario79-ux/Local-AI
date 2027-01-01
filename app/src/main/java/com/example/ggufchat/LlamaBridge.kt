package com.example.ggufchat

fun interface TokenCallback {
    /** Return false to stop generation. */
    fun onToken(bytes: ByteArray): Boolean
}

class LlamaBridge {
    companion object {
        init { System.loadLibrary("llama_jni") }
    }

    external fun nativeLoad(path: String, nCtx: Int, nThreads: Int, nBatch: Int, ramBudgetMb: Int): Boolean
    external fun nativeGenerate(
        roles: Array<String>, contents: Array<ByteArray>,
        temp: Float, maxTokens: Int, cb: TokenCallback
    ): Int
    external fun nativeFree()
    external fun nativeSpeed(): Float
    external fun nativeContextUsed(): Int
    external fun nativeContextCapacity(): Int
}