package tk.glucodata.drivers.libre2

import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.function.BiPredicate

/** Writes Gen1 checkpoints using the same state file and state.lnk as the native reader. */
internal object Libre2Gen1Checkpoint : BiPredicate<ByteArray, ByteArray> {
    const val READ_LINK_MESSAGE_WORDS = 1027

    fun readLink(words: ShortArray) {
        val length = words[0].toInt()
        require(length in 1..1024)
        val directory = ByteArray(length) { words[it + 1].toByte() }.toString(Charsets.UTF_8)
        val name = try {
            Files.newInputStream(Path.of(directory).resolve("state.lnk")).use { input ->
                val buffer = ByteArray(256)
                var count = 0
                while (count < buffer.size) {
                    val read = input.read(buffer, count, buffer.size - count)
                    if (read < 0) break
                    count += read
                }
                buffer.copyOf(count)
            }
        } catch (_: IOException) {
            byteArrayOf()
        } catch (_: SecurityException) {
            byteArrayOf()
        }
        val valid = name.size in 1..255 && name.none { it == 0.toByte() || it == '/'.code.toByte() } &&
            !name.contentEquals(byteArrayOf(46)) && !name.contentEquals(byteArrayOf(46, 46))
        words[0] = if (valid) name.size.toShort() else 0
        if (valid) name.forEachIndexed { index, byte -> words[index + 1] = byte.toShort() }
        words[1026] = 1
    }

    override fun test(encodedPath: ByteArray, state: ByteArray): Boolean {
        return try {
            val destination = Path.of(encodedPath.toString(Charsets.UTF_8))
            val directory = destination.parent ?: return false
            if (state.isEmpty()) return false
            writeAtomically(destination, state)
            writeAtomically(directory.resolve("state.lnk"), destination.fileName.toString().toByteArray(Charsets.UTF_8))
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    fun writeAtomically(destination: Path, bytes: ByteArray) {
        val temporary = Files.createTempFile(destination.parent, ".gen1-state-", ".tmp")
        try {
            FileOutputStream(temporary.toFile()).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            Files.move(temporary, destination, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }
}
