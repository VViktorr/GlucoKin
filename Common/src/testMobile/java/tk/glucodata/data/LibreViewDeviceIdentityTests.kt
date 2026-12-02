package tk.glucodata.data

import org.junit.Assert.*
import org.junit.Test

class LibreViewDeviceIdentityTests {
    private val id = "12345678-1234-1234-1234-123456789abc"
    private val account = "example@example.invalid"

    @Test fun roundTripAndCaseNormalization() {
        val bytes = LibreViewDeviceIdentity.encode(id, account)!!
        assertEquals(id, LibreViewDeviceIdentity.decode(bytes.inputStream(), " EXAMPLE@EXAMPLE.INVALID "))
        assertFalse(bytes.toString(Charsets.US_ASCII).contains(account))
        assertNull(LibreViewDeviceIdentity.decode(bytes.inputStream(), "other@example.invalid"))
    }

    @Test fun rejectsMalformedOrOversizedFiles() {
        assertNull(LibreViewDeviceIdentity.encode("invalid", account))
        assertNull(LibreViewDeviceIdentity.encode("00000000-0000-0000-0000-000000000000", account))
        assertNull(LibreViewDeviceIdentity.encode(id, " "))
        val bytes = LibreViewDeviceIdentity.encode(id, account)!!
        assertNull(LibreViewDeviceIdentity.decode((bytes + byteArrayOf(1)).inputStream(), account))
        assertNull(LibreViewDeviceIdentity.decode(ByteArray(257).inputStream(), account))
        assertNull(LibreViewDeviceIdentity.decode(bytes.copyOf(bytes.size-1).inputStream(), account))
    }
}
