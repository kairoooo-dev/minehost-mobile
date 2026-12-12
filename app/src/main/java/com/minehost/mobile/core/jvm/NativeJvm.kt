package com.minehost.mobile.core.jvm

object NativeJvm {
    init {
        System.loadLibrary("jvmlauncher")
    }

    external fun nativeChdir(path: String): Int

    external fun nativeStart(
        libJvm: String,
        javaHome: String,
        mainClass: String,
        initLog: String,
        jvmOptions: Array<String>,
        args: Array<String>,
        waitForThreads: Boolean,
        javaMajor: Int,
    ): Int

    fun chdir(path: String): Int = nativeChdir(path)
}

/** Called from the native launcher thread after the Java main method returns. */
object JvmExitCallback {
    @Volatile
    var listener: ((exitCode: Int, failed: Boolean) -> Unit)? = null

    @JvmStatic
    fun onExit(exitCode: Int, failed: Boolean) {
        listener?.invoke(exitCode, failed)
    }
}
