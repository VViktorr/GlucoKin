package tk.glucodata

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tk.glucodata.drivers.libre2.Libre2Gen1Crypto

class Libre2Gen1NfcCryptoTest {
    @Test
    fun decryptsAllFramBlocksWithoutChangingTheRawScan() {
        val uid = byteArrayOf(0x90.toByte(), 0xf1.toByte(), 0xa4.toByte(), 5, 0, 0, 7, 0xe0.toByte())
        val patch = byteArrayOf(0x9d.toByte(), 8, 0x30, 1, 0x55, 0xaa.toByte())
        val raw = ByteArray(344) { (it * 37 + 23).toByte() }
        val original = raw.copyOf()

        // Synthetic vector using the native classic FRAM cipher parameters.
        val expected =
            "dc34391053f1fa0b05abb9db572cd86c1a1f5ad58c94b50ed95e2c7c1149336884a532ccf669af4a1dba72" +
            "47b2744d2d82ced109a94c208f2a83bbb3961e7b374d8757fd48a4829d94985736cc79207a0bacb4b81741" +
            "cd1848ed42110a1c4bfe1596dc216d3c57dc0c099c2a29a1b53b137dbf64b2195819e85b6b1977f471df10" +
            "4173afd88e4d55c9def364dc536f32d66a106a07eb0250152b66c39a36843648d078737d161814d1cf38f8" +
            "390bfa734ebb9bb6223397d1e6f6f10c1d61cc6903f40558e3b334c3daeb0593676e962445dfe61dbc567b" +
            "46069e10b4a10bfda05be58e84c62be182427ace8f82b603655d0eedc1190eee478bbbded3c3fdb3f973a1" +
            "c6656c878f73aa3e46ae685aad14b58aa5a0b3e2c07676cbd3092e3f46102b30cdb9c91fda32b22f8d328d" +
            "0238552d5b2e7c963a55f7851644c6a9680e4fe212a88877d2f7e53b0da843f30f5502a4394bcd2837b860"
        val decoded = expected.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        assertArrayEquals(decoded, Libre2Gen1Crypto.decryptFram(uid, patch, raw))
        assertArrayEquals(original, raw)
        assertNull(Libre2Gen1Crypto.decryptFram(uid, patch, raw.copyOf(343)))
    }
}
