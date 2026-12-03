package tk.glucodata.drivers.libre2

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.util.TreeMap
import java.util.function.BiFunction

/** Maintains the native-compatible NFR1 trend archive for Gen1 sensors. */
internal object Libre2Gen1RawHistoryFile : BiFunction<ByteArray, ByteArray, IntArray> {
    private const val RECORD_BYTES = 12
    private const val HEADER_BYTES = 12
    private const val MAX_RECORDS = 100_000
    private const val MAGIC = 0x3152464e

    private data class Record(val time: Int, val id: Int, val raw: Int) {
        fun valid(): Boolean = id in 0 until MAX_RECORDS && time in 1598911201..2145909599 && raw in 381..5019
        fun write(output: ByteBuffer) {
            output.putInt(time)
            output.putInt(id)
            output.putInt(raw)
        }
    }

    override fun apply(filename: ByteArray, samples: ByteArray): IntArray {
        var known = 0
        return try {
            if (samples.size % RECORD_BYTES != 0 || samples.size / RECORD_BYTES > MAX_RECORDS ||
                filename.isEmpty()) return intArrayOf(0, 0, 0)
            val decoded = filename.toString(Charsets.UTF_8)
            if (!decoded.toByteArray(Charsets.UTF_8).contentEquals(filename)) return intArrayOf(0, 0, 0)
            val path = Path.of(decoded)
            val rows = load(path) ?: return intArrayOf(0, 0, 0)
            val incoming = ByteBuffer.wrap(samples).order(LITTLE_ENDIAN)
            var added = 0
            while (incoming.hasRemaining()) {
                val row = readRecord(incoming)
                if (!row.valid()) continue
                if (rows.putIfAbsent(row.id, row) == null) added++ else known++
            }
            if (added == 0) return intArrayOf(0, known, 1)
            if (rows.size > MAX_RECORDS) return intArrayOf(0, known, 0)
            val output = ByteBuffer.allocate(HEADER_BYTES + rows.size * RECORD_BYTES).order(LITTLE_ENDIAN)
            output.putInt(MAGIC)
            output.putInt(1)
            output.putInt(rows.size)
            for (row in rows.values) row.write(output)
            Libre2Gen1Checkpoint.writeAtomically(path, output.array())
            intArrayOf(added, known, 1)
        } catch (_: InvalidPathException) {
            intArrayOf(0, known, 0)
        } catch (_: IOException) {
            intArrayOf(0, known, 0)
        } catch (_: SecurityException) {
            intArrayOf(0, known, 0)
        }
    }

    private fun load(path: Path): TreeMap<Int, Record>? {
        val rows = TreeMap<Int, Record>()
        val bytes = try {
            val size = Files.size(path)
            if (size !in HEADER_BYTES.toLong()..(HEADER_BYTES + MAX_RECORDS * RECORD_BYTES).toLong()) return null
            Files.readAllBytes(path)
        } catch (_: NoSuchFileException) {
            return rows
        }
        if (bytes.size < HEADER_BYTES) return null
        val input = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN)
        if (input.int != MAGIC || input.int != 1) return null
        val count = input.int
        if (count !in 0..MAX_RECORDS || bytes.size != HEADER_BYTES + count * RECORD_BYTES) return null
        var previous = -1
        repeat(count) {
            val row = readRecord(input)
            if (!row.valid() || row.id <= previous) return null
            rows[row.id] = row
            previous = row.id
        }
        return rows
    }

    private fun readRecord(input: ByteBuffer): Record = Record(input.int, input.int, input.int)
}
