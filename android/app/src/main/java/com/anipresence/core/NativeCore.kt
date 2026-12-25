package com.anipresence.core

/**
 * JNI entry point implemented in Rust (`rust/src/jni_bridge.rs`).
 * Class name/package must match the Rust symbol:
 * `Java_com_anipresence_core_NativeCore_analyze`.
 */
class NativeCore private constructor() {
    external fun analyze(inputJson: String): String

    companion object {
        fun create(): NativeCore? = try {
            System.loadLibrary("anipresence_core")
            NativeCore()
        } catch (t: Throwable) {
            null
        }
    }
}

/** Safe facade: returns null when the Rust library is unavailable. */
object NativeCoreBridge {
    private val instance: NativeCore? by lazy { NativeCore.create() }

    val available: Boolean get() = instance != null

    fun analyze(inputJson: String): String? = try {
        instance?.analyze(inputJson)
    } catch (t: Throwable) {
        null
    }
}
