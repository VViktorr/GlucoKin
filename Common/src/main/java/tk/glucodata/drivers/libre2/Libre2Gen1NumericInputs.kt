package tk.glucodata.drivers.libre2

/** Reads the saved configuration and builds the working trend and history windows. */
internal object Libre2Gen1NumericInputs {
    fun apply(words: ShortArray) {
        val configuration = words.copyOf(624)
        val age = word(configuration, 0x10)
        val elapsed = ((dword(configuration, 4) - dword(configuration, 0)) and 0xffffffffL) / 60L
        val scanFlags = words[624].toInt() and 0xffff
        val isFinalScan = (scanFlags and 2) != 0
        val graceMinutes = if (isFinalScan) 24 * 60 else 12 * 60
        val nominalWear = word(configuration, 0x14)
        val wear = minOf(nominalWear + graceMinutes, 65535)
        val previousMinute = word(configuration, 0x374)
        val previousHistory = completedHistory(previousMinute)
        val lastHistory = completedHistory(age)
        val firstHistory = maxOf(1, age / 15 - 31)
        val newFirst = maxOf(firstHistory, previousHistory + 1)
        val ti = minOf(15, maxOf(0, age - 1))
        val hi = (age / 15 - firstHistory).coerceIn(0, 31)
        val latest = maxOf(0, lastHistory - firstHistory)
        val shift = firstHistory - maxOf(1, lastHistory - 31)

        configuration.copyInto(words, 0, 0x194 / 2, 0x194 / 2 + 80)
        for (i in 0 until 32) {
            val target = 80 + i * 5
            if (i + shift < 32) {
                val source = 0x234 / 2 + (i + shift) * 5
                configuration.copyInto(words, target, source, source + 5)
            } else {
                words.fill(0, target, target + 4)
                words[target + 4] = 0x8000.toShort()
            }
        }
        if (hi > latest) {
            val target = 80 + hi * 5
            words.fill(0, target, target + 4)
            words[target + 4] = 0x8000.toShort()
        }
        val trendFirst = maxOf(0L, ti + 10L - elapsed)
        val trendLast = minOf(ti.toLong(), ti + wear.toLong() - elapsed)
        qualify(words, 0, 16, ti, trendFirst, trendLast)
        val history = historyWindow(latest, age, elapsed, wear)
        qualify(words, 80, 32, latest, history.first, history.last)

        words[240] = age.toShort()
        words[241] = elapsed.toShort()
        words[242] = (elapsed ushr 16).toShort()
        words[243] = word(configuration, 0x12).toShort()
        words[244] = wear.toShort()
        words[245] = word(configuration, 0x180).toShort()
        words[246] = word(configuration, 0x182).toShort()
        words[247] = word(configuration, 0x1a).toShort()
        configuration.copyInto(words, 248, 0x18c / 2, 0x18c / 2 + 2)
        configuration.copyInto(words, 250, 0x188 / 2, 0x188 / 2 + 2)
        words[252] = byte(configuration, 0x191).toShort()
        words[253] = byte(configuration, 0x192).toShort()
        words[254] = (scanFlags and 1).toShort()
        words[255] = byte(configuration, 0x30).toShort()
        words[256] = configuration[0x16 / 2]
        words[257] = configuration[0x18 / 2]
        words[258] = configuration[0x1c / 2]
        words[259] = configuration[0x1e / 2]
        val flags = byte(configuration, 0x193)
        words[260] = if (flags and 1 == 0) 1 else 0
        words[261] = if (flags and 4 != 0) 2 else 0
        configuration.copyInto(words, 262, 0x34 / 2, 0x34 / 2 + 6)
        words[268] = previousMinute.toShort()
        configuration.copyInto(words, 269, 0x384 / 2, 0x384 / 2 + 4)
        words[273] = word(configuration, 0x382).toShort()
        configuration.copyInto(words, 274, 0x3a4 / 2, 0x3a4 / 2 + 155)
        words[429] = lastHistory.toShort()
        words[430] = firstHistory.toShort()
        words[431] = previousHistory.toShort()
        words[432] = newFirst.toShort()
        words[433] = (newFirst - firstHistory).toShort()
        words[434] = (lastHistory - newFirst + 1).toShort()
        words[435] = ti.toShort()
        words[436] = hi.toShort()
        words[437] = when {
            age < previousMinute -> 1
            elapsed <= wear -> 0
            age <= nominalWear -> 2
            else -> 3
        }
    }

    /** Selects the newest record's quality and whether trend estimation needs history. */
    fun qualifyCurrent(words: ShortArray) {
        val status = words[0].toInt() and 0xffff
        val rawAdc = words[1].toInt()
        val adcLower = words[2].toInt()
        val latestHistory = words[3].toInt() and 0xffff
        val age = words[4].toInt() and 0xffff
        val elapsed = (words[5].toLong() and 0xffff) or ((words[6].toLong() and 0xffff) shl 16)
        val wear = words[7].toInt() and 0xffff
        val history = historyWindow(latestHistory, age, elapsed, wear)
        words[0] = (status or if (rawAdc <= adcLower) 0x8000 else 0).toShort()
        words[1] = if (history.last > history.first) 1 else 0
    }

    private fun historyWindow(latest: Int, age: Int, elapsed: Long, wear: Int): LongRange {
        val aligned = elapsed - (age + 13) % 15
        val first = maxOf(0L, latest - Math.floorDiv(aligned - 10, 15L))
        val last = latest - maxOf(0L, (aligned - wear + 14) / 15)
        return first..last
    }

    private fun qualify(words: ShortArray, start: Int, count: Int, latest: Int, first: Long, last: Long) {
        for (i in 0 until count) {
            if (i > latest || i < first || i > last) words[start + i * 5 + 4] = 0x8000.toShort()
        }
    }

    private fun completedHistory(minute: Int): Int = maxOf(0, minute - 2) / 15

    private fun byte(words: ShortArray, offset: Int): Int =
        (words[offset / 2].toInt() ushr (8 * (offset and 1))) and 0xff

    private fun word(words: ShortArray, offset: Int): Int = words[offset / 2].toInt() and 0xffff

    private fun dword(words: ShortArray, offset: Int): Long =
        word(words, offset).toLong() or (word(words, offset + 2).toLong() shl 16)
}
