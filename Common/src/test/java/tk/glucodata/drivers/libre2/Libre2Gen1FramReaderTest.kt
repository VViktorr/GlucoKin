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
            commands.add(command)
            val block = command[2].toInt() and 255
            val count = (command[3].toInt() and 255) + 1
            byteArrayOf(0) + raw.copyOfRange(block * 8, (block + count) * 8)
        }
        assertTrue(result is Libre2Gen1FramReader.Result.Complete)
        assertArrayEquals(raw, (result as Libre2Gen1FramReader.Result.Complete).bytes)
        assertEquals(15, commands.size)
        assertArrayEquals(byteArrayOf(2, 0x23, 0, 2), commands.first())
        assertArrayEquals(byteArrayOf(2, 0x23, 42, 0), commands.last())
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
}
