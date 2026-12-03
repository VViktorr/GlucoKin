package tk.glucodata.drivers.libre2

/** Runs the complete Gen1 numeric evaluation for BLE and NFC in one JNI call. */
internal object Libre2Gen1NumericPipeline {
    const val MESSAGE_WORDS = 1200
    const val CONFIGURATION_PIPELINE_WORDS = 1830
    const val FRAME_PIPELINE_WORDS = 1840
    const val PROJECTED_FRAME_WORDS = 1980
    const val FRAME_PROJECTION_OFFSET = 1840
    const val FRAME_PROJECTION_MARKER = 1978

    /** Validate and update the decoded cache, then evaluate and persist the frame.
     * A rejected frame leaves the original configuration untouched.
     * Disposition 4 is a rejected configuration checksum (not a sensor error).
     */
    fun processFrame(words: ShortArray, update: (ShortArray) -> Unit) {
        words[1825] = 0
        val project = words.size == PROJECTED_FRAME_WORDS
        if (project) words[FRAME_PROJECTION_MARKER] = 0
        if (!Libre2Gen1ActivationState.configurationChecksumValid(words)) {
            words[1824] = 4
            words[1825] = 1
            return
        }
        val scanFlags = words[626]
        val working = words.copyOf(CONFIGURATION_PIPELINE_WORDS)
        // Slot 626 is an input flag in the frame protocol, but an output marker
        // in the cache-update protocol. Never treat a scan flag as a successful update.
        working[626] = 0
        update(working)
        if (working[626].toInt() != 1) return
        working[624] = scanFlags
        processConfiguration(working)
        if (working[1825].toInt() != 1) return
        words[1824] = working[1824]
        if (working[1824].toInt() == 0) {
            working.copyInto(words, 0, 0, 1824)
            words[1826] = working[1826]
            if (project) {
                val projection = ShortArray(Libre2Gen1ReadingResult.PERSISTED_RESULT_MESSAGE_WORDS)
                // Configuration's persisted result is at byte 0x374, length 360.
                working.copyInto(projection, 0, 0x374 / 2, 0x374 / 2 + 180)
                projection[180] = if ((scanFlags.toInt() and 1) != 0) 0 else 1
                Libre2Gen1ReadingResult.projectPersisted(projection)
                projection.copyInto(words, FRAME_PROJECTION_OFFSET, 0, 138)
                words[FRAME_PROJECTION_MARKER] = projection[181]
            }
        }
        words[1825] = 1
    }

    /** Run the existing three managed stages without round trips through native structs.
     * Output: configuration [0,624), numeric result [624,1824), disposition and marker.
     */
    fun processConfiguration(words: ShortArray) {
        words[1825] = 0
        val input = words.copyOf(625)
        Libre2Gen1NumericInputs.apply(input)
        val disposition = unsigned(input, 437)
        words[1824] = disposition.toShort()
        if (disposition != 0) {
            words[1825] = 1
            return
        }
        val numeric = ShortArray(MESSAGE_WORDS)
        input.copyInto(numeric, 0, 0, 240)
        input.copyInto(numeric, 240, 274, 429)
        numeric[395] = input[240]
        input.copyInto(numeric, 396, 241, 243)
        numeric[398] = input[244]
        numeric[399] = input[243]
        numeric[400] = input[435]
        numeric[401] = input[436]
        numeric[402] = input[430]
        numeric[403] = input[429]
        numeric[404] = input[432]
        numeric[405] = input[433]
        numeric[406] = input[255]
        numeric[407] = input[259]
        numeric[408] = input[258]
        numeric[409] = input[256]
        numeric[410] = input[257]
        numeric[411] = input[260]
        input.copyInto(numeric, 412, 245, 248)
        numeric[416] = input[261]
        numeric[417] = input[268]
        numeric[418] = input[273]
        input.copyInto(numeric, 419, 269, 273)
        input.copyInto(numeric, 423, 262, 268)
        numeric[429] = input[254]
        input.copyInto(numeric, 430, 248, 252)
        apply(numeric)

        val writer = words.copyOf(899)
        numeric.copyInto(writer, 624, 1008, 1014)
        for (i in 0 until 32) {
            numeric.copyInto(writer, 630 + 3 * i, 752 + 2 * i, 754 + 2 * i)
            writer[632 + 3 * i] = numeric[880 + i]
        }
        numeric.copyInto(writer, 726, 1039, 1194)
        writer[881] = input[240]
        writer[882] = numeric[1031]
        writer[883] = numeric[1028]
        writer[884] = numeric[1032]
        writer[885] = numeric[1033]
        writer[886] = numeric[1038]
        writer[887] = numeric[1030]
        writer[888] = numeric[1036]
        writer[889] = 0 // The existing managed NumericResult initializes input_rejected to false.
        writer[890] = input[254]
        writer[891] = input[430]
        writer[892] = input[429]
        writer[893] = numeric[1034]
        writer[894] = numeric[1035]
        numeric.copyInto(writer, 895, 1020, 1024)
        Libre2Gen1StateWriter.apply(writer)
        writer.copyInto(words, 0, 0, 624)
        numeric.copyInto(words, 624)
        words[1826] = input[240]
        words[1825] = 1
    }

    fun apply(words: ShortArray) {
        // Input consists of both raw windows, the prior history and the numeric parameters.
        val previousHistory = words.copyOfRange(240, 395)
        val age = unsigned(words, 395)
        val elapsed = (unsigned(words, 396).toLong() or (unsigned(words, 397).toLong() shl 16))
        val wear = unsigned(words, 398)
        val warmup = unsigned(words, 399)
        val ti = unsigned(words, 400)
        val hi = unsigned(words, 401)
        val historyFirst = unsigned(words, 402)
        val historyLast = unsigned(words, 403)
        val historyCount = (historyLast - 1).coerceIn(0, 31)
        val previousMinute = unsigned(words, 417)
        val quality = shortArrayOf(words[ti * 5 + 4], words[ti * 5], words[413],
            hi.toShort(), age.toShort(), words[396], words[397], wear.toShort())
        Libre2Gen1NumericInputs.qualifyCurrent(quality)

        val trend = calibrate(words, 0, 16)
        val history = calibrate(words, 80, 32)
        val correction = ShortArray(108)
        val filtered = ShortArray(96)
        for (i in 0 until 32) {
            history.copyInto(filtered, 3 * i, 480 + 2 * i, 482 + 2 * i)
            filtered[3 * i + 2] = history[5 * i + 4]
        }
        filtered.copyInto(correction)
        words.copyInto(correction, 96, 423, 429)
        correction[102] = age.toShort()
        correction[103] = historyFirst.toShort()
        correction[104] = historyLast.toShort()
        correction[105] = if (words[404].toInt() == 0) historyFirst.toShort() else words[404]
        correction[106] = words[405]
        correction[107] = words[406]
        Libre2Gen1SignalCorrection.apply(correction)
        Libre2Gen1HistoryFilter.apply(filtered)
        for (i in 0 until 32) {
            val status = 3 * i + 2
            if (i > hi) {
                filtered[status - 2] = 0
                filtered[status - 1] = 0
                filtered[status] = 0x8000.toShort()
            }
        }

        val current = ShortArray(156)
        for (i in 0 until 16) {
            trend.copyInto(current, 3 * i, 480 + 2 * i, 482 + 2 * i)
            current[3 * i + 2] = trend[5 * i + 4]
        }
        filtered.copyInto(current, 48)
        current[144] = age.toShort()
        current[145] = ti.toShort()
        current[146] = hi.toShort()
        current[147] = if (previousMinute == 0) (-1).toShort() else (age - previousMinute).toShort()
        current[148] = words[418]
        current[149] = quality[1]
        if (words[411].toInt() != 0) words.copyInto(current, 150, 419, 421)
        words.copyInto(current, 152, 421, 423)
        correction.copyInto(current, 154, 70, 72)
        Libre2Gen1CurrentProjection.apply(current)

        val reading = ShortArray(24)
        current.copyInto(reading, 0, 4, 10)
        trend.copyInto(reading, 6, 162 + 10 * ti, 164 + 10 * ti)
        words.copyInto(reading, 8, 407, 411)
        words.copyInto(reading, 12, 399, 400)
        words.copyInto(reading, 13, 396, 398)
        reading[15] = trend[5 * ti + 4]
        reading[16] = quality[0]
        reading[17] = current[14]
        reading[18] = current[15]
        current.copyInto(reading, 19, 10, 14)
        reading[23] = quality[1]
        Libre2Gen1ReadingResult.apply(reading)

        val reportedHistory = ShortArray(262)
        if (historyCount != 0) {
            val projected = ShortArray(158)
            filtered.copyInto(projected)
            correction.copyInto(projected, 96, 6, 68)
            Libre2Gen1ReportedHistory.apply(projected)
            previousHistory.copyInto(reportedHistory)
            projected.copyInto(reportedHistory, 155, 0, 93)
            val delay = unsigned(words, 416)
            val reportedIndex = if (delay == 2) historyLast else (age - delay).coerceAtLeast(0) / 15
            val outputFirst = maxOf(1, reportedIndex - 31)
            reportedHistory[248] = historyFirst.toShort()
            reportedHistory[249] = outputFirst.toShort()
            reportedHistory[250] = words[408]
            reportedHistory[251] = words[407]
            reportedHistory[252] = words[429]
            reportedHistory[253] = historyCount.toShort()
            reportedHistory[254] = 1
            val firstElapsed = elapsed - age + 15L * outputFirst
            for (i in 0 until 4) reportedHistory[255 + i] = (firstElapsed ushr (16 * i)).toShort()
            reportedHistory[259] = 10
            reportedHistory[260] = wear.toShort()
            reportedHistory[261] = warmup.toShort()
            Libre2Gen1HistoryMerge.apply(reportedHistory)
        }

        // Output replaces the input. Keep native NumericResult's fields, including intermediates.
        trend.copyInto(words, 0, 0, 80)
        words[5 * ti + 4] = (words[5 * ti + 4].toInt() or reading[9].toInt()).toShort()
        history.copyInto(words, 80, 0, 160)
        for (i in 0 until 32) {
            val sourceStatus = history[5 * i + 4]
            words[880 + i] = sourceStatus
            if (i <= hi) {
                val status = filtered[3 * i + 2]
                words[84 + 5 * i] = if (status.toInt() == 0) 0 else (sourceStatus.toInt() or status.toInt()).toShort()
            }
        }
        trend.copyInto(words, 240, 160, 320)
        history.copyInto(words, 400, 160, 480)
        trend.copyInto(words, 720, 480, 512)
        history.copyInto(words, 752, 480, 544)
        correction.copyInto(words, 816, 6, 70)
        filtered.copyInto(words, 912)
        correction.copyInto(words, 1008, 0, 6)
        correction.copyInto(words, 1014, 70, 72)
        current.copyInto(words, 1016, 0, 4)
        reading.copyInto(words, 1020, 0, 8)
        reading.copyInto(words, 1028, 8, 18)
        words[1038] = historyCount.toShort()
        reportedHistory.copyInto(words, 1039, 0, 155)
    }

    private fun calibrate(input: ShortArray, start: Int, count: Int): ShortArray =
        ShortArray(552).also { words ->
            input.copyInto(words, 0, start, start + 5 * count)
            words[544] = count.toShort()
            input.copyInto(words, 545, 412, 416)
            input.copyInto(words, 548, 430, 434)
            Libre2Gen1RawCalibration.apply(words)
        }

    private fun unsigned(words: ShortArray, index: Int): Int = words[index].toInt() and 0xffff
}
