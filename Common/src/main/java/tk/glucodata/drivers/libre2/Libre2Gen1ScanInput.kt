package tk.glucodata.drivers.libre2

/** Prepares the complete Gen1 NFC input in Kotlin before entering the shared database. */
internal class Libre2Gen1ScanInput private constructor(
    val decoded: ByteArray?,
    val records: ShortArray?,
    val divisors: FloatArray?,
) {
    val processor = Libre2Gen1Samples.nfcProcessor(records, divisors,
        if (divisors != null) decoded?.let(Libre2Gen1Samples::rawScanTrend) else null,
        if (divisors != null) decoded?.let(Libre2Gen1Samples::rawScanHistory) else null)

    fun wearSample(scannedAtMs: Long): Libre2WearSample? =
        decoded?.let { Libre2WearSample.fromFram(it, scannedAtMs) }

    companion object {
        fun prepare(uid: ByteArray, patch: ByteArray, raw: ByteArray): Libre2Gen1ScanInput {
            val decoded = if (Libre2Gen1RecordLifecycle.securityGeneration(patch) == 1)
                Libre2Gen1Crypto.decryptFram(uid, patch, raw) else null
            val records = decoded?.let(Libre2Gen1Samples::prepareFram)
            // Calibration is needed only for a checksum-verified, readable scan.
            // Retain the verified unstarted FRAM so the existing activation path can use it.
            val divisors = if (records != null &&
                Libre2Gen1Samples.admission(records, true) == 2)
                Libre2Gen1Samples.factoryDivisors(records) else null
            return Libre2Gen1ScanInput(decoded, records, divisors)
        }
    }
}
