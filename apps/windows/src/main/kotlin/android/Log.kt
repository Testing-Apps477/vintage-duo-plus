package android.util

/** Warnings and errors go to the console. */
object Log {
    @JvmStatic fun d(tag: String, message: String): Int = 0
    @JvmStatic fun i(tag: String, message: String): Int = 0
    @JvmStatic fun w(tag: String, message: String, error: Throwable? = null): Int = print(tag, message, error)
    @JvmStatic fun e(tag: String, message: String, error: Throwable? = null): Int = print(tag, message, error)

    private fun print(tag: String, message: String, error: Throwable?): Int {
        System.err.println("$tag: $message")
        error?.printStackTrace()
        return 0
    }
}
