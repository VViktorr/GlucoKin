package tk.glucodata.drivers.libre2

import kotlin.math.ceil
import kotlin.math.floor

/** Serializes a Gen1 result into the existing little-endian configuration block. */
internal object Libre2Gen1StateWriter {
    fun apply(words: ShortArray) {
        val configuration = ByteArray(0x4e0)
        for (i in 0 until configuration.size / 2) putWord(configuration, 2 * i, words[i].toInt())

        for (i in 0 until 3) copyFloat(words, 624 + 2 * i, configuration, 0x34 + 4 * i)
        if (words[889].toInt() == 0) {
            cacheFactoryHistory(configuration, words)
        }

        val result = 0x374
        configuration.fill(0, result, result + 0x168)
        for (i in 0 until 6) putWord(configuration, result + 2 * i, words[881 + i].toInt())
        if (words[890].toInt() != 0) {
            val footerAge = getWord(configuration, 0x184)
            val framAge = getWord(configuration, 0xe)
            if (footerAge != 0 && framAge > footerAge) putWord(configuration, result + 12, framAge - footerAge)
        }
        putWord(configuration, result + 14, words[887].toInt())
        copyFloat(words, 895, configuration, result + 16)
        copyFloat(words, 897, configuration, result + 20)
        putWord(configuration, result + 24, words[889].toInt())
        putWord(configuration, result + 32, words[893].toInt())
        putWord(configuration, result + 36, words[894].toInt())
        putWord(configuration, result + 40, 1)
        putWord(configuration, result + 46, words[888].toInt())
        for (i in 0 until 155) putWord(configuration, result + 48 + 2 * i, words[726 + i].toInt())

        val checksumPosition = configuration.size - 2
        putWord(configuration, checksumPosition, Libre2Gen2Crypto.crc16(configuration, 0, checksumPosition))
        for (i in 0 until configuration.size / 2) words[i] = getWord(configuration, 2 * i).toShort()
    }

    private fun cacheFactoryHistory(configuration: ByteArray, words: ShortArray) {
        var previous = getWord(configuration, 0x32)
        val first = words[891].toInt() and 0xffff
        val last = words[892].toInt() and 0xffff
        for (i in 0 until 32) {
            val index = first + i
            if (index > last) break
            if (index <= previous) continue
            for (missing in previous + 1 until index) configuration[0x40 + (missing - 1) % 320] = (-1).toByte()
            previous = index
            putWord(configuration, 0x32, index)
            val source = 630 + 3 * i
            val value = if (words[source + 2].toInt() != 0) {
                255
            } else {
                val bits = (words[source].toInt() and 0xffff) or (words[source + 1].toInt() shl 16)
                val glucose = Float.fromBits(bits).toDouble()
                val rounded = if (glucose < 0) ceil(glucose - 0.5) else floor(glucose + 0.5)
                (rounded.toLong().toInt() + 128).toShort().toInt().coerceIn(0, 254)
            }
            configuration[0x40 + (index - 1) % 320] = value.toByte()
        }
    }

    private fun copyFloat(words: ShortArray, index: Int, bytes: ByteArray, offset: Int) {
        putWord(bytes, offset, words[index].toInt())
        putWord(bytes, offset + 2, words[index + 1].toInt())
    }

    private fun putWord(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = value.toByte()
        bytes[offset + 1] = (value ushr 8).toByte()
    }

    private fun getWord(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)
}
