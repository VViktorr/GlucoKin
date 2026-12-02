package tk.glucodata.drivers.libre2

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.MessageDigest

/** Encodes detached sensor files. Callers must acquire a consistent snapshot first. */
internal object Libre2Gen1BackupArchive {
    private const val MAGIC = 0x474B4231 // GKB1
    private const val HASH_BYTES = 32
    private const val MAX_FILE_BYTES = 8 * 1024 * 1024
    const val MAX_ARCHIVE_BYTES = 24 * 1024 * 1024
    private val required = setOf(
        "info.dat", "data.dat", "current.dat", "polls.dat", "rawpolls.dat", "temppolls.dat", "trends.dat"
    )
    private val optional = setOf("nfc-raw-history.dat")
    private val checkpoint = Regex("state[A-Za-z0-9._-]{1,250}")

    private fun validFiles(files: Map<String, ByteArray>): Boolean {
        if (!files.keys.containsAll(required) ||
            files.values.any { it.isEmpty() || it.size > MAX_FILE_BYTES }) return false
        val link = files["state.lnk"]
        if (link != null && link.size !in 1..255) return false
        val target = link?.toString(Charsets.US_ASCII)
        if (target != null && (target == "state.lnk" || !checkpoint.matches(target) ||
                !files.containsKey(target))) return false
        return files.keys.all { it in required || it in optional ||
            (target != null && (it == "state.lnk" || it == target)) }
    }

    fun encode(files: Map<String, ByteArray>): ByteArray {
        require(validFiles(files))
        require(files.values.sumOf { it.size.toLong() } + 4096 <= MAX_ARCHIVE_BYTES)
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { output ->
            output.writeInt(MAGIC)
            output.writeByte(files.size)
            files.toSortedMap().forEach { (name, bytes) ->
                output.writeUTF(name)
                output.writeInt(bytes.size)
                output.write(MessageDigest.getInstance("SHA-256").digest(bytes))
                output.write(bytes)
            }
        }
        return buffer.toByteArray()
    }

    fun decode(archive: ByteArray): Map<String, ByteArray>? {
        if (archive.size > MAX_ARCHIVE_BYTES) return null
        return runCatching {
            DataInputStream(ByteArrayInputStream(archive)).use { input ->
                require(input.readInt() == MAGIC)
                val count = input.readUnsignedByte()
                require(count in required.size..required.size + optional.size + 2)
                val files = LinkedHashMap<String, ByteArray>(count)
                val digest = MessageDigest.getInstance("SHA-256")
                repeat(count) {
                    val name = input.readUTF()
                    require(name.length <= 255 && name !in files)
                    val size = input.readInt()
                    require(size in 1..MAX_FILE_BYTES && size <= input.available() - HASH_BYTES)
                    val expected = ByteArray(HASH_BYTES).also(input::readFully)
                    val bytes = ByteArray(size).also(input::readFully)
                    require(MessageDigest.isEqual(expected, digest.digest(bytes)))
                    files[name] = bytes
                }
                require(input.available() == 0 && validFiles(files))
                files.toMap()
            }
        }.getOrNull()
    }
}
