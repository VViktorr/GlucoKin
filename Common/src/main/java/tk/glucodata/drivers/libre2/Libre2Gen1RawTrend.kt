package tk.glucodata.drivers.libre2

/** Aligns raw NFC trend minutes with nearby BLE readings without advancing the BLE cursor. */
internal object Libre2Gen1RawTrend {
    const val RAW_INPUT_MESSAGE_WORDS = 407

    fun applyRawInput(words: ShortArray, rawTrend: ShortArray?) {
        words[406] = 0
        if (rawTrend?.size != 16 || word(words, 6) > 96) return
        rawTrend.copyInto(words, 7, 0, 15)
        apply(words)
        words[406] = 1
    }

    fun apply(words: ShortArray) {
        val currentId = dword(words, 0)
        val now = dword(words, 2).toLong() and 0xffffffffL
        val limit = dword(words, 4)
        val anchors = word(words, 6)
        val raw = words.copyOfRange(7, 22)
        val candidates = ShortArray(75)
        var added = 0
        var invalid = 0
        var empty = 0
        var anchored = 0
        for (i in raw.indices) {
            val value = raw[i].toInt() and 0xffff
            if (value == 0) {
                empty++
                continue
            }
            val minutesBack = 15 - i
            val id = currentId.toLong() - minutesBack
            if (id !in 0L until limit.toLong()) {
                invalid++
                continue
            }
            var timestamp = now - minutesBack * 60L
            var closest = 31L
            for (anchor in 0 until anchors) {
                val slot = 22 + 4 * anchor
                val difference = id - dword(words, slot)
                val distance = kotlin.math.abs(difference)
                if (distance < closest) {
                    closest = distance
                    timestamp = (dword(words, slot + 2).toLong() and 0xffffffffL) + difference * 60
                }
            }
            if (timestamp !in 1598911201L..2145909599L || value !in 381..5019) {
                invalid++
                continue
            }
            val target = 5 * added++
            store(candidates, target, id.toInt())
            store(candidates, target + 2, timestamp.toInt())
            candidates[target + 4] = value.toShort()
            if (closest < 31) anchored++
        }
        words[0] = added.toShort()
        words[1] = invalid.toShort()
        words[2] = empty.toShort()
        words[3] = anchored.toShort()
        candidates.copyInto(words, 4)
    }

    private fun word(words: ShortArray, index: Int): Int = words[index].toInt() and 0xffff
    private fun dword(words: ShortArray, index: Int): Int = word(words, index) or (word(words, index + 1) shl 16)

    private fun store(words: ShortArray, index: Int, value: Int) {
        words[index] = value.toShort()
        words[index + 1] = (value ushr 16).toShort()
    }
}
