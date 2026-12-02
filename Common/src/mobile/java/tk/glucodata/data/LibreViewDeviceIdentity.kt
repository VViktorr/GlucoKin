package tk.glucodata.data

import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale

/** Explicit Libre 2 installation identity backup. No password, token,
 * glucose, sensor serial, sync flags or timestamps are exported.
 * The account digest is a local mismatch check, not authentication.
 */
internal object LibreViewDeviceIdentity {
    private const val HEADER = "GlucoKin-Libre2-Device-ID-v1"
    private const val MAX_BYTES = 256
    private val uuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private fun valid(id: String) = uuid.matches(id) && id.any { it != '0' && it != '-' }
    private fun accountDigest(email: String): String? {
        val normalized = email.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return null
        return MessageDigest.getInstance("SHA-256")
            .digest(("GlucoKin-Libre2:" + normalized).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 255) }
    }
    fun encode(id: String, email: String): ByteArray? {
        if (!valid(id)) return null
        val digest = accountDigest(email) ?: return null
        return "$HEADER\n$digest\n$id\n".toByteArray(Charsets.US_ASCII)
    }
    fun decode(input: InputStream, email: String): String? {
        val bytes = input.readNBytes(MAX_BYTES + 1)
        if (bytes.size > MAX_BYTES || bytes.any { (it.toInt() and 255) > 127 }) return null
        val fields = bytes.toString(Charsets.US_ASCII).split('\n')
        if (fields.size != 4 || fields[0] != HEADER || fields[3].isNotEmpty()) return null
        val digest = accountDigest(email) ?: return null
        if (fields[1] != digest || !valid(fields[2])) return null
        return fields[2]
    }
}
