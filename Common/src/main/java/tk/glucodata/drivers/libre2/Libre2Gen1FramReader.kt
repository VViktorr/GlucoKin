package tk.glucodata.drivers.libre2

/** Gen1 ISO15693 FRAM block assembly, independent of Android's NFC transport. */
internal object Libre2Gen1FramReader {
    private const val BLOCK_SIZE = 8
    private const val MAX_BLOCKS_PER_READ = 3

    sealed interface Result {
        data class Complete(val bytes: ByteArray) : Result
        data class Failed(val block: Int, val count: Int, val reason: String) : Result
    }

    fun read(exchange: (ByteArray) -> ByteArray?): Result {
        val fram = ByteArray(Libre2Gen1Crypto.FRAM_SIZE)
        val blockCount = fram.size / BLOCK_SIZE
        var block = 0
        while (block < blockCount) {
            val count = minOf(MAX_BLOCKS_PER_READ, blockCount - block)
            val command = byteArrayOf(2, 0x23, block.toByte(), (count - 1).toByte())
            val response = exchange(command)
                ?: return Result.Failed(block, count, "no-valid-response")
            if (response.isEmpty() || (response[0].toInt() and 1) != 0)
                return Result.Failed(block, count, "invalid-response")
            val size = count * BLOCK_SIZE
            if (response.size < size + 1)
                return Result.Failed(block, count, "short-response")
            response.copyInto(fram, block * BLOCK_SIZE, startIndex = 1, endIndex = size + 1)
            block += count
        }
        return Result.Complete(fram)
    }
}
