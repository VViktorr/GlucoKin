package tk.glucodata.drivers.libre2

import kotlin.math.floor

/** Selects and qualifies points for the persisted Gen1 history window. */
internal object Libre2Gen1HistoryMerge {
    fun apply(words: ShortArray) {
        val previous = words.copyOf(155)
        val rawFirst = word(words, 248)
        val outputFirst = word(words, 249)
        val maximum = word(words, 250)
        val minimum = word(words, 251)
        val isScan = words[252].toInt() != 0
        val outputCount = word(words, 253)
        val limitsEnabled = words[254].toInt() != 0
        val firstElapsed = word(words, 255).toLong() or (word(words, 256).toLong() shl 16) or
            (word(words, 257).toLong() shl 32) or (word(words, 258).toLong() shl 48)
        val warmup = word(words, 259)
        val wear = word(words, 260)
        val plausibleUntil = word(words, 261)
        for (i in 0 until 31) {
            val index = outputFirst + i
            val minute = (15 * index).toShort()
            val destination = i * 5
            words[destination] = 0
            words[destination + 1] = (-1).toShort()
            words[destination + 2] = minute
            words[destination + 3] = 0
            words[destination + 4] = 0
            if (i >= outputCount) continue

            val streamEarlier = !isScan && i + 1 < outputCount
            var reused = false
            for (slot in 0 until 155 step 5) {
                if (previous[slot + 2] == minute && (previous[slot + 1].toInt() != -1 || streamEarlier)) {
                    previous.copyInto(words, destination, slot, slot + 5)
                    reused = true
                    break
                }
            }
            val rawIndex = index - rawFirst
            if (reused || streamEarlier || rawIndex !in 0 until 31) continue

            val source = 155 + rawIndex * 3
            val value = Float.fromBits(word(words, source) or (word(words, source + 1) shl 16))
            val status = word(words, source + 2)
            val elapsed = firstElapsed + 15L * i
            if (limitsEnabled && (elapsed < warmup || elapsed > wear)) {
                words[destination + 1] = (status or 0x8000).toShort()
                continue
            }
            if (status == 0 && (!(value > 0f) ||
                    (limitsEnabled && elapsed < plausibleUntil && (value < minimum || value > maximum)))) {
                words[destination + 1] = 0x8000.toShort()
                continue
            }
            words[destination + 1] = status.toShort()
            words[destination + 3] = words[source]
            words[destination + 4] = words[source + 1]
            if (status == 0) {
                val rounded = floor(value.toDouble() + 0.5).toLong().toFloat().toLong().toInt() and 0xffff
                words[destination] = when {
                    rounded < minimum -> minimum - 1
                    rounded > maximum -> maximum + 1
                    else -> rounded
                }.toShort()
            }
        }
    }

    private fun word(words: ShortArray, index: Int): Int = words[index].toInt() and 0xffff
}
