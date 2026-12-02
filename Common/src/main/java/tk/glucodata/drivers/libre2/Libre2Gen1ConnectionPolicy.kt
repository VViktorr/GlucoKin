package tk.glucodata.drivers.libre2

/** Gen1 reconnect and outage policy, independent of Android GATT and JNI. */
internal object Libre2Gen1ConnectionPolicy {
    const val CONNECT_TIMEOUT_MS = 120_000L
    const val STREAM_SILENCE_MS = 150_000L
    const val RECOVERY_COOLDOWN_MS = 120_000L
    const val RELINK_DELAY_MS = 6_000L
    const val DISCONNECT_TIMEOUT_MS = 2_000L
    const val HANDSHAKE_TIMEOUT_MS = 12_000L
    const val MAX_LOGIN_BUSY_RETRIES = 2
    const val LOGIN_BUSY_RETRY_MS = 150L
    private val recoveryDelays = longArrayOf(8_000L, 12_000L, 24_000L)

    fun needsReconnect(streaming: Boolean, disconnecting: Boolean, lastFrame: Long, now: Long): Boolean =
        disconnecting || (streaming && (lastFrame < 0L || now - lastFrame >= STREAM_SILENCE_MS))

    fun shouldEscalate(failures: Int, gapAt: Long, now: Long): Boolean =
        failures >= 3 && gapAt >= 0L && now - gapAt >= STREAM_SILENCE_MS

    fun mayArmEscalation(wearable: Boolean, attempts: Int, armed: Boolean): Boolean =
        !wearable && attempts < recoveryDelays.size && !armed

    fun recoverySkip(attempts: Int, remainingMs: Long): String? = when {
        attempts >= recoveryDelays.size -> "outage-limit"
        remainingMs > 0L -> "cooldown"
        else -> null
    }

    fun recoveryDelay(attempt: Int): Long = recoveryDelays[attempt - 1]

    fun countFailedAttempt(packets: Int, owns: Boolean, wearable: Boolean, gapAt: Long): Boolean =
        packets == 0 && owns && !wearable && gapAt >= 0L

    fun shouldResetRadio(status: Int, awaitingFirstValidFrame: Boolean): Boolean =
        status == 19 && awaitingFirstValidFrame

    fun retryBusyWrite(retries: Int): Boolean = retries < MAX_LOGIN_BUSY_RETRIES
}
