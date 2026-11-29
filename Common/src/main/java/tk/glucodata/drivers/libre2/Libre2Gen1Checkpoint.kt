package tk.glucodata.drivers.libre2

import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.util.function.BiPredicate

/** Writes BLE checkpoints using the same state file and state.lnk as the native reader. */
internal object Libre2Gen1Checkpoint : BiPredicate<ByteArray, ByteArray> {
    override fun test(encodedPath: ByteArray, state: ByteArray): Boolean {
        return try {
            val destination = Path.of(encodedPath.toString(Charsets.UTF_8))
            val directory = destination.parent ?: return false
            if (state.isEmpty()) {
                // NFC already populated the state through a native shared mapping.
                FileChannel.open(destination, WRITE).use { it.force(true) }
            } else {
                writeAtomically(destination, state)
            }
            writeAtomically(directory.resolve("state.lnk"), destination.fileName.toString().toByteArray(Charsets.UTF_8))
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun writeAtomically(destination: Path, bytes: ByteArray) {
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
