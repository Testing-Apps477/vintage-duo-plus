package desktop

/** Windows' own encryption for one user's secrets (DPAPI): only this Windows account can open what it sealed. */
object Secrets {
    private val ready = runCatching { System.loadLibrary("vdp_pad") }.isSuccess

    fun seal(secret: ByteArray): ByteArray? = if (ready) runCatching { protect(secret, true) }.getOrNull() else null
    fun open(sealed: ByteArray): ByteArray? = if (ready) runCatching { protect(sealed, false) }.getOrNull() else null

    private external fun protect(data: ByteArray, seal: Boolean): ByteArray?
}
