package tk.glucodata.drivers.libre2

import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.function.BiPredicate
import java.util.function.Consumer

/** Reads and writes Gen1 checkpoints in the existing state file format. */
internal object Libre2Gen1Checkpoint : BiPredicate<ByteArray, ByteArray> {
    private const val STATE_BYTES = 4 * 4096
    private const val DATA_OFFSET = 1025
    const val READ_MESSAGE_WORDS = DATA_OFFSET + STATE_BYTES / 2 + 1

    @JvmStatic
    fun reader(): Consumer<ShortArray> = Consumer(::readState)

    fun readState(words: ShortArray) {
        val length = words[0].toInt()
        require(length in 1..1024)
        val directory = Path.of(ByteArray(length) { words[it + 1].toByte() }.toString(Charsets.UTF_8))
        words[0] = 0
        words[words.lastIndex] = 1
        val name = readBounded(directory.resolve("state.lnk"), 256) ?: return
        if (name.size !in 1..255 || name.any { it == 0.toByte() || it == '/'.code.toByte() }) return
        val basename = name.toString(Charsets.UTF_8)
        if (basename == "." || basename == ".." || !basename.toByteArray(Charsets.UTF_8).contentEquals(name)) return
        val state = readBounded(directory.resolve(basename), STATE_BYTES + 1) ?: return
        if (state.size > STATE_BYTES) {
            // A legacy file with a larger mapping still uses the native reader.
            words[words.lastIndex] = 0
            return
        }
        if (state.isEmpty()) return
        words[0] = name.size.toShort()
        name.forEachIndexed { index, byte -> words[index + 1] = byte.toShort() }
        words.fill(0, DATA_OFFSET, words.lastIndex)
        for (i in state.indices) {
            val slot = DATA_OFFSET + i / 2
            val value = (state[i].toInt() and 0xff) shl (8 * (i and 1))
            words[slot] = (words[slot].toInt() or value).toShort()
        }
    }

    private fun readBounded(path: Path, limit: Int): ByteArray? = try {
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(limit)
            var count = 0
            while (count < buffer.size) {
                val read = input.read(buffer, count, buffer.size - count)
                if (read < 0) break
                count += read
            }
            buffer.copyOf(count)
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    val bluetoothBackupReader: BiPredicate<ByteArray, ByteArray> = BiPredicate { encodedPath, destination ->
        val backup = readBounded(Path.of(encodedPath.toString(Charsets.UTF_8)), 11)
        if (destination.size != 10 || backup?.size != 10) false else {
            backup.copyInto(destination)
            true
        }
    }

    val bluetoothBackupWriter: BiPredicate<ByteArray, ByteArray> = BiPredicate { encodedPath, bytes ->
        try {
            if (bytes.size != 10) false else {
                writeAtomically(Path.of(encodedPath.toString(Charsets.UTF_8)), bytes)
                true
            }
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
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
