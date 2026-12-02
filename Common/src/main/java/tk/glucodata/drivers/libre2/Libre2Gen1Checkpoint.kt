package tk.glucodata.drivers.libre2

import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SeekableByteChannel
import java.nio.file.Files
import java.nio.file.InvalidPathException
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
    const val INVALIDATE_MESSAGE_WORDS = 1282
    private const val INVALIDATE_NAME_OFFSET = 1026

    /** Retire only the checkpoint that the scan actually consumed. A newer BLE
     * checkpoint may have been published while the scan was processing.
     * 1 = invalidated or already absent, 2 = newer/unknown state retained, 0 = failure.
     */
    @Synchronized
    fun invalidateState(words: ShortArray) {
        if (words.size != INVALIDATE_MESSAGE_WORDS) return
        words[words.lastIndex] = 0
        val directoryLength = words[0].toInt()
        val nameLength = words[1].toInt()
        if (directoryLength !in 1..1024 || nameLength !in 0..255) return
        if ((0 until directoryLength).any { words[2 + it].toInt() !in -128..255 } ||
            (0 until nameLength).any { words[INVALIDATE_NAME_OFFSET + it].toInt() !in -128..255 }) return
        val directory = decodePath(ByteArray(directoryLength) { words[2 + it].toByte() }) ?: return
        val expectedBytes = ByteArray(nameLength) { words[INVALIDATE_NAME_OFFSET + it].toByte() }
        val expected = expectedBytes.toString(Charsets.UTF_8)
        if (!expected.toByteArray(Charsets.UTF_8).contentEquals(expectedBytes) ||
            expected.any { it == '\u0000' || it == '/' } ||
            (expected.isNotEmpty() && (!expected.startsWith("state") || expected == "state.lnk"))) return
        try {
            val link = directory.resolve("state.lnk")
            val current = linkedStateName(directory)
            if (current == null) {
                words[words.lastIndex] = if (Files.notExists(link)) 1 else 2
                return
            }
            if (expected.isEmpty() || current != expected) {
                words[words.lastIndex] = 2
                return
            }
            Files.deleteIfExists(link)
            words[words.lastIndex] = 1
            // The link is gone; a stale unreferenced file is safe to retain on failure.
            try {
                Files.deleteIfExists(directory.resolve(expected))
            } catch (_: IOException) {
            } catch (_: SecurityException) {
            }
        } catch (_: IOException) {
        } catch (_: SecurityException) {
        }
    }

    @JvmStatic
    fun reader(): Consumer<ShortArray> = Libre2Gen1Samples.Processor { words ->
        if (words.size == Libre2Gen1RecordLifecycle.ROSTER_METADATA_WORDS) {
            Libre2Gen1RecordLifecycle.planRosterMetadata(words)
        } else {
            readState(words)
        }
    }

    fun rosterHalfDays(wearMinutes: Int): Int = wearMinutes / (30 * 24) + 1

    @JvmStatic
    fun writeBluetoothRoster(words: ShortArray, destination: ByteBuffer): Boolean =
        when (words.size) {
            Libre2Gen1RecordLifecycle.ROSTER_LINK_WORDS -> Libre2Gen1RecordLifecycle.linkRosterRecord(words, destination)
            Libre2Gen1RecordLifecycle.ROSTER_RECORD_WORDS -> Libre2Gen1RecordLifecycle.writeRosterRecord(words, destination)
            1 -> if (writable(destination, 1) && words[0].toInt() in 1..255) {
                destination.put(0, words[0].toByte())
                true
            } else false
            2 -> if (writable(destination, 4)) {
                destination.duplicate().order(ByteOrder.LITTLE_ENDIAN).putInt(0,
                    (words[0].toInt() and 0xffff) or (words[1].toInt() shl 16))
                true
            } else false
            else -> false
        }

    /** Validates the reservation against the Gen1 identity and wear profile before native lookup. */
    /** Selects a write after native code has checked the roster under its lock. */
    @JvmStatic
    fun bluetoothRecordAction(exists: Boolean, create: Boolean): Int = when {
        exists == create -> 0
        create -> 1
        else -> 2
    }

    @JvmStatic
    fun bluetoothReservationHalfDays(uid: ByteArray, patch: ByteArray, serial: String, start: Long, wear: Int): Int {
        if (start !in 0L..0xffffffffL || Libre2Gen1RecordLifecycle.sensorSerial(uid, patch) != serial) return -1
        if (Libre2Gen1RecordLifecycle.nominalWearMinutes(patch[2].toInt() and 0xff) != wear) return -1
        return rosterHalfDays(wear)
    }

    @Synchronized
    fun readState(words: ShortArray) {
        if (words.isEmpty()) return
        val length = words[0].toInt()
        words[0] = 0
        words[words.lastIndex] = 0
        if (words.size != READ_MESSAGE_WORDS || length !in 1..1024) return
        if ((1..length).any { words[it].toInt() !in -128..255 }) return
        val encoded = ByteArray(length) { words[it + 1].toByte() }
        val directory = decodePath(encoded) ?: return
        words[words.lastIndex] = 1
        val basename = linkedStateName(directory) ?: return
        val name = basename.toByteArray(Charsets.UTF_8)
        val state = try {
            Files.newByteChannel(directory.resolve(basename)).use { channel ->
                val fileSize = channel.size()
                val header = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                if (!readFully(channel, header)) return
                val messageOffset = header.getInt(0).toLong()
                if (messageOffset < 16 || messageOffset > fileSize - 4) return

                channel.position(messageOffset)
                val lengthBuffer = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
                if (!readFully(channel, lengthBuffer)) return
                val messageSize = lengthBuffer.getInt(0)
                if (messageSize <= 0 || messageSize.toLong() > fileSize - messageOffset - 4) return
                // Gen1 recovery consumes MESS and the legacy FAKE marker only.
                // A message larger than the managed mapping cannot be restored safely.
                if (messageSize > STATE_BYTES - 20) {
                    words[words.lastIndex] = 0
                    return
                }

                if (fileSize <= STATE_BYTES) {
                    channel.position(0)
                    val original = ByteBuffer.allocate(fileSize.toInt())
                    if (!readFully(channel, original)) return
                    original.array()
                } else {
                    // Only MESS and the legacy FAKE marker are consumed by the Libre 2 backend.
                    val compact = ByteBuffer.allocate(20 + messageSize).order(ByteOrder.LITTLE_ENDIAN)
                    compact.putInt(0, 16)
                    compact.putInt(12, header.getInt(12))
                    compact.putInt(16, messageSize)
                    compact.position(20)
                    if (!readFully(channel, compact)) return
                    compact.array()
                }
            }
        } catch (_: IOException) {
            return
        } catch (_: SecurityException) {
            return
        }
        words[0] = name.size.toShort()
        name.forEachIndexed { index, byte -> words[index + 1] = byte.toShort() }
        words.fill(0, DATA_OFFSET, words.lastIndex)
        for (i in state.indices) {
            val slot = DATA_OFFSET + i / 2
            val value = (state[i].toInt() and 0xff) shl (8 * (i and 1))
            words[slot] = (words[slot].toInt() or value).toShort()
        }
    }

    private fun linkedStateName(directory: Path): String? {
        val name = readBounded(directory.resolve("state.lnk"), 256) ?: return null
        if (name.size !in 1..255 || name.any { it == 0.toByte() || it == '/'.code.toByte() }) return null
        val basename = name.toString(Charsets.UTF_8)
        if (!basename.startsWith("state") || basename == "state.lnk" ||
            !basename.toByteArray(Charsets.UTF_8).contentEquals(name)) return null
        return basename
    }

    private fun readFully(channel: SeekableByteChannel, buffer: ByteBuffer): Boolean {
        while (buffer.hasRemaining()) {
            if (channel.read(buffer) <= 0) return false
        }
        return true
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

    private fun decodePath(encoded: ByteArray): Path? {
        if (encoded.isEmpty()) return null
        val text = encoded.toString(Charsets.UTF_8)
        if (!text.toByteArray(Charsets.UTF_8).contentEquals(encoded)) return null
        return try { Path.of(text) } catch (_: InvalidPathException) { null }
    }

    private fun writable(buffer: ByteBuffer, size: Int): Boolean =
        buffer.capacity() == size && buffer.limit() == size && !buffer.isReadOnly

    // These views belong to the native record and are valid only inside the locked JNI call.
    @JvmStatic
    @Synchronized
    fun updateBluetoothRecord(path: ByteArray, clock: ByteBuffer, info: ByteBuffer, start: Long, patch: ByteArray): Boolean {
        if (!writable(clock, 4) || !writable(info, 10) || patch.size != 6 || start !in 0L..0xffffffffL) return false
        clock.order(ByteOrder.nativeOrder())
        info.order(ByteOrder.nativeOrder())
        val previousPatch = ByteArray(6) { info.get(4 + it) }
        if (!writeBluetoothBackup(path, clock.getInt(0).toUInt().toLong(), previousPatch)) return false
        patch.forEachIndexed { i, value -> info.put(4 + i, value) }
        info.putInt(0, 6)
        clock.putInt(0, start.toInt())
        return true
    }

    @JvmStatic
    @Synchronized
    fun restoreBluetoothRecord(path: ByteArray, clock: ByteBuffer, info: ByteBuffer, expectedStart: Long): Boolean {
        if (!writable(clock, 4) || !writable(info, 10)) return false
        clock.order(ByteOrder.nativeOrder())
        if (clock.getInt(0).toUInt().toLong() != expectedStart) return false
        val patch = ByteArray(6)
        val start = consumeBluetoothBackup(path, patch)
        if (start < 0) return false
        patch.forEachIndexed { i, value -> info.put(4 + i, value) }
        clock.putInt(0, start.toInt())
        return true
    }

    @JvmStatic
    @Synchronized
    fun writeBluetoothBackup(encodedPath: ByteArray, start: Long, patch: ByteArray): Boolean = try {
        if (patch.size != 6 || start !in 0L..0xffffffffL) {
            false
        } else {
            val bytes = ByteArray(10)
            for (i in 0 until 4) bytes[i] = (start ushr (8 * i)).toByte()
            patch.copyInto(bytes, 4)
            val path = decodePath(encodedPath)
            if (path == null) false else {
                writeAtomically(path, bytes)
                true
            }
        }
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }

    @JvmStatic
    @Synchronized
    fun consumeBluetoothBackup(encodedPath: ByteArray, patch: ByteArray): Long {
        if (patch.size != 6) return -1
        val path = decodePath(encodedPath) ?: return -1
        val bytes = readBounded(path, 11) ?: return -1
        if (bytes.size != 10) return -1
        try {
            if (!Files.deleteIfExists(path)) return -1
        } catch (_: IOException) {
            return -1
        } catch (_: SecurityException) {
            return -1
        }
        bytes.copyInto(patch, 0, 4)
        var start = 0L
        for (i in 0 until 4) start = start or ((bytes[i].toLong() and 0xff) shl (8 * i))
        return start
    }

    @JvmStatic
    fun resetBluetoothRecord(status: ByteBuffer): Boolean {
        if (!writable(status, 1)) return false
        status.put(0, 0)
        return true
    }

    @JvmStatic
    fun finishBluetoothRecord(
        currentStart: Long,
        expectedStart: Long,
        enabled: Boolean,
        address: String?,
        status: ByteBuffer,
        deviceAddress: ByteBuffer,
    ): Boolean {
        if (expectedStart !in 0L..0xffffffffL || (enabled && currentStart != expectedStart)) return false
        if (!writable(status, 1) || !writable(deviceAddress, 18)) return false
        if (enabled && address != null) {
            if (address.length != 17 || address.indices.any { index ->
                    val char = address[index]
                    if (index % 3 == 2) char != ':' else char !in '0'..'9' && char !in 'A'..'F'
                }) return false
            address.forEachIndexed { index, char -> deviceAddress.put(index, char.code.toByte()) }
            deviceAddress.put(17, 0)
        }
        status.put(0, if (enabled) 1 else 2)
        return true
    }

    @JvmStatic
    @Synchronized
    fun writeInfoRecord(encodedPath: ByteArray, record: ByteArray, fields: IntArray): Boolean {
        if (record.isEmpty() || record.size > 65535) return false
        val destination = decodePath(encodedPath) ?: return false
        val staged = record.copyOf()
        if (fields.isNotEmpty()) {
            // Legacy callers supplied the resolved Bluetooth timestamp and patch.
            // New Gen1 callers supply the original inputs and an explicit-patch flag.
            if (fields.size != 34 && fields.size != 35) return false
            val managedDefaults = fields.size == 35
            if (managedDefaults && fields[34] !in 0..1) return false
            val widths = intArrayOf(4, 4, 2, 2, 2, 4, 12, 10, 10)
            if (widths.indices.any { fields[it] !in 0..record.size - widths[it] }) return false
            val ordered = widths.indices.sortedBy { fields[it] }
            if (ordered.zipWithNext().any { (a, b) -> fields[a] + widths[a] > fields[b] }) return false
            if ((10..12).any { fields[it] !in 0..65535 } ||
                (14..33).any { fields[it] !in -128..255 }) return false
            val info = ByteBuffer.wrap(staged).order(ByteOrder.nativeOrder())
            info.putInt(fields[0], fields[9])
            info.putInt(fields[1], fields[9])
            info.putShort(fields[2], fields[10].toShort())
            info.putShort(fields[3], fields[11].toShort())
            info.putShort(fields[4], fields[12].toShort())
            val bluetoothStart = if (managedDefaults && fields[13] == 0) fields[9] else fields[13]
            info.putInt(fields[5], bluetoothStart)
            fun putBlob(offset: Int, source: Int, count: Int) {
                info.putInt(offset, count)
                for (i in 0 until count) info.put(offset + 4 + i, fields[source + i].toByte())
            }
            putBlob(fields[6], 14, 8)
            putBlob(fields[7], 22, 6)
            if (managedDefaults && fields[34] == 0) {
                val offset = fields[8]
                info.putInt(offset, 6)
                for (i in 0 until 6) {
                    info.put(offset + 4 + i, if (i < 4) fields[22 + i].toByte() else 0.toByte())
                }
            } else {
                putBlob(fields[8], 28, 6)
            }
        }
        return try {
            writeAtomically(destination, staged)
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    // Serialize publication, recovery and invalidation within the managed process.
    @Synchronized
    override fun test(encodedPath: ByteArray, state: ByteArray): Boolean {
        return try {
            val destination = decodePath(encodedPath) ?: return false
            val directory = destination.parent ?: return false
            if (state.isEmpty() || state.size > STATE_BYTES) return false
            val previous = linkedStateName(directory)
            val current = destination.fileName.toString()
            if (!current.startsWith("state") || current == "state.lnk" ||
                current.toByteArray(Charsets.UTF_8).size !in 1..255) return false
            writeAtomically(destination, state)
            writeAtomically(directory.resolve("state.lnk"), current.toByteArray(Charsets.UTF_8))
            // The new state and its link are already committed. Cleanup is best effort;
            // it must not report a failed checkpoint after a successful publication.
            if (previous != null && previous != current && previous.startsWith("state") &&
                previous != "state.lnk"
            ) {
                try {
                    Files.deleteIfExists(directory.resolve(previous))
                } catch (_: IOException) {
                    // A stale checkpoint can be left for later cleanup.
                } catch (_: SecurityException) {
                    // The newly committed state remains usable.
                }
            }
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    fun writeAtomically(destination: Path, bytes: ByteArray) {
        val parent = destination.parent ?: throw IOException("Missing parent directory")
        val temporary = Files.createTempFile(parent, ".gen1-state-", ".tmp")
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
