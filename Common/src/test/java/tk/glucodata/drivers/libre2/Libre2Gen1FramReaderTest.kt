package tk.glucodata.drivers.libre2

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Libre2Gen1FramReaderTest {
    @Test
    fun readsAll43BlocksWithOneFinalBlock() {
        val raw = ByteArray(344) { (it * 31).toByte() }
        val commands = mutableListOf<ByteArray>()
        val result = Libre2Gen1FramReader.read { command ->
            commands.add(command.copyOf())
            val block = command[2].toInt() and 255
            val count = (command[3].toInt() and 255) + 1
            byteArrayOf(0) + raw.copyOfRange(block * 8, (block + count) * 8)
        }
        assertTrue(result is Libre2Gen1FramReader.Result.Complete)
        assertArrayEquals(raw, (result as Libre2Gen1FramReader.Result.Complete).bytes)
        val expectedCommands = (0 until 43 step 3).map { block ->
            val count = minOf(3, 43 - block)
            byteArrayOf(2, 0x23, block.toByte(), (count - 1).toByte())
        }
        assertEquals(expectedCommands.size, commands.size)
        expectedCommands.forEachIndexed { index, expected ->
            assertArrayEquals(expected, commands[index])
        }
    }

    @Test
    fun rejectsTruncatedMissingAndErrorResponsesWithoutReturningPartialFram() {
        for ((response, reason) in listOf(
            null to "no-valid-response",
            byteArrayOf(0, 1) to "short-response",
            byteArrayOf(1) to "invalid-response",
            byteArrayOf() to "invalid-response",
        )) {
            var calls = 0
            val result = Libre2Gen1FramReader.read {
                calls++
                if (calls == 1) ByteArray(25) else response
            }
            assertEquals(Libre2Gen1FramReader.Result.Failed(3, 3, reason), result)
            assertEquals(2, calls)
        }
    }

    @Test
    fun rejectsFinalBlockFailuresAfterAllEarlierBatchesWithoutReturningPartialFram() {
        for ((response, reason) in listOf(
            null to "no-valid-response",
            byteArrayOf(1) to "invalid-response",
            byteArrayOf(0, 0x7f) to "short-response",
        )) {
            var calls = 0
            val result = Libre2Gen1FramReader.read { command ->
                calls++
                val block = command[2].toInt() and 0xff
                val count = (command[3].toInt() and 0xff) + 1
                if (block == 42) response else byteArrayOf(0) + ByteArray(count * 8)
            }
            assertEquals(Libre2Gen1FramReader.Result.Failed(42, 1, reason), result)
            assertEquals(15, calls)
        }
    }

    @Test
    fun rejectsFullLengthFinalBlockErrorWithSignedStatusByte() {
        var calls = 0
        val result = Libre2Gen1FramReader.read { command ->
            calls++
            val block = command[2].toInt() and 0xff
            val count = (command[3].toInt() and 0xff) + 1
            if (block == 42) byteArrayOf(0x81.toByte()) + ByteArray(count * 8)
            else byteArrayOf(0) + ByteArray(count * 8)
        }
        assertEquals(
            Libre2Gen1FramReader.Result.Failed(42, 1, "invalid-response"),
            result,
        )
        assertEquals(15, calls)
    }
}
