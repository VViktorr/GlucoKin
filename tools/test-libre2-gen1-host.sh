#!/usr/bin/env bash
# Run the Android-independent Libre 2 Gen1 JUnit tests with local JVM dependencies.
# Usage: tools/test-libre2-gen1-host.sh /path/to/jars
# The directory must contain the Kotlin compiler and its runtime dependencies,
# kotlin-stdlib, JUnit 4 and Hamcrest Core jars. No Gradle, Android SDK or network.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
jars="${1:-${LIBRE2_GEN1_TEST_JARS:-}}"
if [[ $# -gt 1 || -z "$jars" || ! -d "$jars" ]]; then
    echo "Usage: $0 /path/to/jars (or set LIBRE2_GEN1_TEST_JARS)" >&2
    exit 2
fi
jars="$(cd "$jars" && pwd)"

find_jar() {
    local pattern="$1"
    local -a matches
    shopt -s nullglob
    matches=("$jars"/$pattern)
    if [[ ${#matches[@]} -ne 1 ]]; then
        echo "Expected exactly one $pattern in $jars, found ${#matches[@]}" >&2
        return 2
    fi
    printf '%s\n' "${matches[0]}"
}

find_jar 'kotlin-compiler-embeddable-*.jar' >/dev/null
stdlib="$(find_jar 'kotlin-stdlib-[0-9]*.jar')"
junit="$(find_jar 'junit-4*.jar')"
hamcrest="$(find_jar 'hamcrest-core-*.jar')"
classpath="$stdlib:$junit:$hamcrest"
output="$(mktemp -d)"
trap 'rm -rf -- "$output"' EXIT

src="$root/Common/src/main/java/tk/glucodata/drivers/libre2"
tests="$root/Common/src/test/java/tk/glucodata"
java -cp "$jars/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib -no-reflect -classpath "$classpath" -d "$output" \
    "$src"/Libre2Gen1*.kt "$src/Libre2Gen2Crypto.kt" "$src/Libre2WearEstimate.kt" \
    "$src/../../Libre2Gen1FrameAssembler.kt" "$tests/Libre2Gen1FrameAssemblerTest.kt" \
    "$tests/drivers/libre2/Libre2Gen1FramReaderTest.kt" \
    "$tests/Libre2Gen1NfcCryptoTest.kt" "$tests/Libre2WearEstimateTest.kt" \
    "$tests/drivers/libre2/Libre2Gen1StorageTests.kt" "$tests/drivers/libre2/Libre2Gen1PipelineTests.kt" \
    "$tests/drivers/libre2/Libre2Gen1UserCalibrationTest.kt" \
    "$tests/drivers/libre2/Libre2Gen1LibreViewHistoryTest.kt"

java -cp "$output:$classpath" org.junit.runner.JUnitCore \
    tk.glucodata.Libre2Gen1FrameAssemblerTest \
    tk.glucodata.drivers.libre2.Libre2Gen1FramReaderTest \
    tk.glucodata.Libre2Gen1NfcCryptoTest \
    tk.glucodata.Libre2WearEstimateTest \
    tk.glucodata.drivers.libre2.Libre2Gen1StorageTests \
    tk.glucodata.drivers.libre2.Libre2Gen1PipelineTests \
    tk.glucodata.drivers.libre2.Libre2Gen1UserCalibrationTest \
    tk.glucodata.drivers.libre2.Libre2Gen1LibreViewHistoryTest
