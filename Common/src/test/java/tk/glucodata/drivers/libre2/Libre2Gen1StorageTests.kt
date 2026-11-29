package tk.glucodata.drivers.libre2

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Libre2Gen1StorageTests {
    @Test
    fun historyAndPollWritersPreserveNeighbors() {
        val processor = Libre2Gen1Checkpoint.reader() as Libre2Gen1Samples.Processor
        for (size in listOf(1, 2, 4, 12, 20, 32)) {
            val store = ByteBuffer.allocateDirect(size + 4).order(ByteOrder.LITTLE_ENDIAN)
            store.putShort(0, 123)
            store.putShort(size + 2, 321)
            val slot = store.duplicate().position(2).limit(size + 2).slice()
            val values = ShortArray((size + 1) / 2) { (0xcafe + it).toShort() }
            assertTrue(processor.writeRecord(values, slot))
            repeat(size) { index ->
                assertEquals((values[index / 2].toInt() ushr (8 * (index % 2))).toByte(), store.get(index + 2))
            }
            assertEquals(123.toShort(), store.getShort(0))
            assertEquals(321.toShort(), store.getShort(size + 2))
            assertFalse(processor.writeRecord(values, slot.asReadOnlyBuffer()))
        }
    }

    @Test
    fun failedOrStaleActivationLeavesSharedRecordUnchanged() {
        val directory = Files.createTempDirectory("gen1-activation")
        try {
            val backup = directory.resolve("bluetooth.bak")
            val path = backup.toString().encodeToByteArray()
            val clock = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).putInt(0, 40)
            val fields = ByteBuffer.allocateDirect(10).order(ByteOrder.nativeOrder()).putInt(0, 6)
            val original = byteArrayOf(1, 2, 3, 4, 5, 6)
            val patch = byteArrayOf(9, 8, 7, 6, 5, 4)
            original.forEachIndexed { i, byte -> fields.put(4 + i, byte) }

            assertFalse(Libre2Gen1Checkpoint.updateBluetoothRecord(
                directory.resolve("missing/bluetooth.bak").toString().encodeToByteArray(), clock, fields, 41, patch,
            ))
            assertEquals(40, clock.getInt(0))
            assertTrue(Libre2Gen1Checkpoint.updateBluetoothRecord(path, clock, fields, 41, patch))
            assertFalse(Libre2Gen1Checkpoint.restoreBluetoothRecord(path, clock, fields, 42))
            assertEquals(41, clock.getInt(0))
            assertArrayEquals(patch, ByteArray(6) { fields.get(4 + it) })

            assertTrue(Libre2Gen1Checkpoint.restoreBluetoothRecord(path, clock, fields, 41))
            assertEquals(40, clock.getInt(0))
            assertArrayEquals(original, ByteArray(6) { fields.get(4 + it) })
            assertFalse(Files.exists(backup))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun checkpointPublicationRetiresOldStateOnlyAfterSuccess() {
        val directory = Files.createTempDirectory("gen1-checkpoint")
        try {
            val old = directory.resolve("state20261129090000")
            val next = directory.resolve("state20261129100000")
            val link = directory.resolve("state.lnk")
            val first = byteArrayOf(1, 2, 3)
            val second = byteArrayOf(4, 5, 6)
            fun save(path: java.nio.file.Path, bytes: ByteArray) =
                Libre2Gen1Checkpoint.test(path.toString().encodeToByteArray(), bytes)

            assertTrue(save(old, first))
            assertFalse(save(next, ByteArray(0)))
            assertTrue(Files.exists(old))
            assertEquals(old.fileName.toString(), Files.readString(link))
            assertTrue(save(next, second))
            assertFalse(Files.exists(old))
            assertArrayEquals(second, Files.readAllBytes(next))
            assertEquals(next.fileName.toString(), Files.readString(link))
            assertTrue(save(next, first))
            assertArrayEquals(first, Files.readAllBytes(next))

            val unrelated = directory.resolve("info.dat")
            Files.write(unrelated, second)
            Files.writeString(link, unrelated.fileName.toString())
            assertTrue(save(next, first))
            assertArrayEquals(second, Files.readAllBytes(unrelated))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun loginCounterRejectsOldCredentialsAndWrapsAt32Bits() {
        val counter = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).putInt(0, -1)
        val patch = ByteArray(6)
        val differentPatch = patch.copyOf().also { it[5] = 1 }
        assertFalse(Libre2Gen1Login.commitCounter(10, 11, patch, patch, -1, counter))
        assertFalse(Libre2Gen1Login.commitCounter(10, 10, patch, differentPatch, -1, counter))
        assertEquals(-1, counter.getInt(0))
        assertTrue(Libre2Gen1Login.commitCounter(10, 10, patch, patch, -1, counter))
        assertEquals(0, counter.getInt(0))
        assertFalse(Libre2Gen1Login.commitCounter(10, 10, patch, patch, -1, counter))
    }
}
