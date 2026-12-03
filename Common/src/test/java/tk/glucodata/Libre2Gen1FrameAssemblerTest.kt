package tk.glucodata

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Libre2Gen1FrameAssemblerTest {
    @Test
    fun assemblesOneFrameAndDiscardsFragmentsFromTheRetiredLink() {
        val frame = ByteArray(46) { it.toByte() }
        val assembler = Libre2Gen1FrameAssembler()
        assertNull(assembler.append(frame.copyOfRange(0, 20)))
        assembler.reset()
        assertNull(assembler.append(frame.copyOfRange(20, 38)))
        assertNull(assembler.append(frame.copyOfRange(38, 46)))
        assertNull(assembler.append(frame.copyOfRange(0, 20)))
        assertNull(assembler.append(frame.copyOfRange(20, 38)))
        assertArrayEquals(frame, assembler.append(frame.copyOfRange(38, 46)))
        assertNull(assembler.append(frame.copyOfRange(38, 46)))
    }
    @Test
    fun rejectsOutOfOrderAndUnexpectedFragments() {
        val assembler = Libre2Gen1FrameAssembler()
        val frame = ByteArray(46) { it.toByte() }
        val first = frame.copyOfRange(0, 20)
        val middle = frame.copyOfRange(20, 38)
        val last = frame.copyOfRange(38, 46)
        assertNull(assembler.append(first))
        assertNull(assembler.append(ByteArray(7)))
        assertNull(assembler.append(middle))
        assertNull(assembler.append(last))
        assertNull(assembler.append(first))
        assertNull(assembler.append(middle))
        assertNull(assembler.append(middle))
        assertNull(assembler.append(last))
        assertNull(assembler.append(first))
        assertNull(assembler.append(middle))
        assertArrayEquals(frame, assembler.append(last))
    }

    @Test
    fun completedFrameIsIndependentOfTheNextSequence() {
        val assembler = Libre2Gen1FrameAssembler()
        val first = ByteArray(46) { it.toByte() }
        val second = ByteArray(46) { (it + 100).toByte() }
        fun append(frame: ByteArray): ByteArray? {
            assertNull(assembler.append(frame.copyOfRange(0, 20)))
            assertNull(assembler.append(frame.copyOfRange(20, 38)))
            return assembler.append(frame.copyOfRange(38, 46))
        }
        val result = append(first)
        assertArrayEquals(second, append(second))
        assertArrayEquals(first, result)
    }
}
