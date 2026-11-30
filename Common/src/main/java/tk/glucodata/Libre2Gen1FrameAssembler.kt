package tk.glucodata

/** Assembles a single Gen1 20/18/8-byte notification sequence. */
internal class Libre2Gen1FrameAssembler {
    private val frame = ByteArray(46)
    private var offset = 0

    fun reset() {
        offset = 0
    }

    fun append(fragment: ByteArray): ByteArray? {
        when (fragment.size) {
            20 -> offset = 0
            18 -> if (offset != 20) {
                reset()
                return null
            }
            8 -> if (offset != 38) {
                reset()
                return null
            }
            else -> {
                reset()
                return null
            }
        }
        fragment.copyInto(frame, offset)
        offset += fragment.size
        if (offset != frame.size) return null
        reset()
        // The next notification sequence must not mutate a completed frame.
        return frame.copyOf()
    }
}
