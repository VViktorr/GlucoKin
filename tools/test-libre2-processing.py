#!/usr/bin/env python3
"""Run the production Libre 2 history, sensor-error, frame and wear rules on made-up values.

Requires a host C++20 compiler (CXX or c++).
"""
from pathlib import Path
import os
import re
import shlex
import subprocess
import sys
import tempfile

root = Path(__file__).resolve().parents[1]
cpp = root / 'Common/src/main/cpp'
source = (cpp / 'SensorGlucoseData.hpp').read_text()


def extract(signature, source=source):
    start = source.index(signature)
    end = source.index('{', start) + 1
    depth = 1
    while depth:
        if source[end] == '{': depth += 1
        elif source[end] == '}': depth -= 1
        end += 1
    return source[start:end]


def verify_nfr1_jni_contract():
    """Guard the Java/Kotlin/C++ ABI and the managed Gen1 writer dispatch."""
    java = (root / 'Common/src/main/java/tk/glucodata/Natives.java').read_text()
    nfc = (root / 'Common/src/main/java/tk/glucodata/Libre2Gen1Nfc.kt').read_text()
    kotlin_writer = (root / 'Common/src/main/java/tk/glucodata/drivers/libre2/Libre2Gen1RawHistoryFile.kt').read_text()
    native = (cpp / 'g.cpp').read_text()
    archive = (cpp / 'NfcRawHistory.hpp').read_text()
    scan_history = (cpp / 'share/savehistory.cpp').read_text()

    checks = [
        ('Natives.nfcdataGen1 exposes BiFunction<byte[], byte[], int[]>',
         re.search(r'public\s+static\s+native\s+int\s+nfcdataGen1\s*\([\s\S]*?java\.util\.function\.BiFunction<byte\[\],\s*byte\[\],\s*int\[\]>\s+rawHistoryWriter\s*,\s*Class<\?>\s+infoWriter', java)),
        ('JNI entry accepts the raw-history writer object',
         re.search(r'fromjava\(nfcdataGen1\)\s*\([^)]*jobject\s+rawHistoryWriter\s*,\s*jclass\s+infoWriter\s*\)', native)),
        ('JNI invokes the erased BiFunction.apply(Object, Object): Object ABI',
         re.search(r'GetMethodID\(type,\s*"apply",\s*"\(Ljava/lang/Object;Ljava/lang/Object;\)Ljava/lang/Object;"\)', native)),
        ('JNI rejects a missing Gen1 raw-history writer',
         re.search(r'!rawHistoryWriter', native)),
        ('Kotlin writer implements the matching BiFunction type',
         re.search(r'internal\s+object\s+Libre2Gen1RawHistoryFile\s*:\s*BiFunction<ByteArray,\s*ByteArray,\s*IntArray>', kotlin_writer)),
        ('Kotlin writer returns the three-field result array',
         re.search(r'override\s+fun\s+apply\(filename:\s*ByteArray,\s*samples:\s*ByteArray\):\s*IntArray', kotlin_writer)),
        ('Gen1 NFC passes the managed raw-history writer to JNI',
         re.search(r'Natives\.nfcdataGen1\(\s*uid,\s*info,\s*fram,\s*input\.decoded,\s*input\.records,\s*input\.divisors,\s*input\.processor,\s*Libre2Gen1Checkpoint,\s*Libre2Gen1RawHistoryFile,\s*Libre2Gen1Checkpoint::class\.java\s*\)', nfc, re.S)),
        ('native archive mutex protects the managed writer dispatch',
         re.search(r'std::lock_guard<std::mutex>\s+lock\(fileMutex\);[\s\S]*?if\s*\(writer\)\s*return\s*\(\*writer\)\(path_,\s*incoming\);', archive)),
        ('Gen1 uses the managed writer while other Libre 2 paths retain native persistence',
         re.search(r'const\s+bool\s+managedGen1\s*=\s*processor\s*&&\s*generation\s*==\s*1;', scan_history)
         and re.search(r'const\s+auto\s+result\s*=\s*managedGen1\s*\?\s*\(\*writer\)\(save,\s*rows\)\s*:\s*save\.saveNfcRawHistory\(rows\);', scan_history)),
    ]
    for label, matched in checks:
        if not matched:
            raise SystemExit(f'NFR1 JNI contract drift: {label}')

    installed = native.find('datptr->gen1RawHistoryWriter = &persistRawHistory;')
    processed = native.find('auto [alg, scanda] = ab.ProcessOne(datptr);', installed)
    if installed < 0 or processed < 0:
        raise SystemExit('NFR1 JNI contract drift: managed writer is not installed before synchronous NFC processing')

    print('PASS: Gen1 NFR1 Java/Kotlin/C++ BiFunction ABI, callback wiring, native mutex and non-Gen1 fallback')


verify_nfr1_jni_contract()


def verify_gen1_bluetooth_action_contract():
    checkpoint = root / 'Common/src/main/java/tk/glucodata/drivers/libre2/Libre2Gen1Checkpoint.kt'
    keep_rules = root / 'Common/proguard-rules.my'
    native = (cpp / 'libre2.cpp').read_text()
    write_record = extract('fromjava(writeLibre2Gen1StreamingRecord)', native)
    if not re.search(r'GetStaticMethodID\(backupCodec,\s*"bluetoothRecordAction",\s*"\(ZZ\)I"\)', write_record):
        raise SystemExit('Gen1 BLE record action: JNI signature changed')

    source = re.sub(r'/\*[\s\S]*?\*/|//[^\n]*', '', checkpoint.read_text())
    kotlin_action = re.search(
        r'@JvmStatic\s+fun bluetoothRecordAction\(exists: Boolean, create: Boolean\): Int'
        r'\s*=\s*when\s*\{([^}]*)\}', source)
    if not kotlin_action:
        raise SystemExit('Gen1 BLE record action: Kotlin static method changed')
    expected_actions = ['exists == create -> 0', 'create -> 1', 'else -> 2']
    if [' '.join(line.split()) for line in kotlin_action[1].splitlines() if line.strip()] != expected_actions:
        raise SystemExit('Gen1 BLE record action: Kotlin action codes changed')
    native_actions = (
        r'if\s*\(action\s*==\s*0\)\s*return\s+1\s*;',
        r'if\s*\(action\s*==\s*1\s*&&\s*!hist\)\s*\{[\s\S]*?return createBluetoothRecord\(',
        r'if\s*\(action\s*!=\s*2\s*\|\|\s*!hist\)\s*return\s+-1\s*;\s*'
        r'if\s*\(!updateGen1BluetoothRecord\(',
    )
    if not all(re.search(pattern, write_record) for pattern in native_actions):
        raise SystemExit('Gen1 BLE record action: native dispatch codes changed')

    rules = re.sub(r'#[^\n]*', '', keep_rules.read_text())
    keep_block = re.search(
        r'-keepclassmembers\s+class\s+tk\.glucodata\.drivers\.libre2\.Libre2Gen1Checkpoint\s*\{([^}]*)\}',
        rules)
    if not keep_block or not re.search(
        r'^\s*public static int bluetoothRecordAction\(boolean, boolean\);\s*$', keep_block[1], re.M):
        raise SystemExit('Gen1 BLE record action: active R8 keep signature is missing')
    print('PASS: Gen1 BLE record action JNI and R8 contract')


verify_gen1_bluetooth_action_contract()


# The error fields and constants, up to the first method that uses them.
start = source.index('  bool sensorerror = false;')
fields = source[start:source.index('  bool receivingPackets(', start)]
constants = '\n'.join(re.findall(r'^  static constexpr \w+ sensorError\w+ = .*;$', source, re.M))
methods = '\n'.join(extract(s) for s in [
    'void setSensorError(', 'void clearSensorError(', 'bool hasSensorError(',
    'bool receivingPackets(', 'bool isScanNeeded(',
])
sensor = '\n'.join([fields, constants, methods])
# From the JNI call down to the backend's verdict on the frame.
ble_source = (cpp / 'libre2.cpp').read_text()
frames = '\n'.join([
    extract('enum class Gen1PollOutcome', ble_source) + ';\n' + extract('static Gen1PollOutcome saveGen1Poll(', ble_source),
    extract('enum class BleStateAction', ble_source) + ';',
    extract('struct BleStatePlan', ble_source) + ';',
    extract('static BleStatePlan planBleState(', ble_source),
    extract('const AlgorithmResults *  libre2stream::processTooth(', ble_source),
    extract('extern "C" JNIEXPORT jlong JNICALL fromjava(processTooth)(', (cpp / 'g.cpp').read_text()),
])
history_source = (cpp / 'share/savehistory.cpp').read_text()
glucose_start = source.index('struct Glucose {')
glucose_valid_start = source.index('bool valid() const {', glucose_start)
glucose_valid_end = source.index('}', glucose_valid_start)
glucose_valid_body = source[glucose_valid_start:glucose_valid_end]
glucose_valid_match = re.search(r'return\s+(.+?);', glucose_valid_body, re.S)
if not glucose_valid_match:
    raise SystemExit("Could not extract production Glucose::valid predicate")
glucose_valid_expression = glucose_valid_match.group(1).replace('glu[1]', 'value')
scan_comment = history_source.index('/* An NFC scan carries')
scan_writer_start = history_source.index('bool saveSputnik_PG2(', scan_comment)
scan_timestamp_match = re.search(r'const\s+uint32_t\s+was\s*=\s*(.+?);', history_source[scan_writer_start:])
if not scan_timestamp_match:
    raise SystemExit("Could not extract production Gen1 NFC timestamp expression")
timestamp_methods = (
    "static std::uint32_t productionGen1ScanTimestamp(time_t nutime, int nuid, int id) {\n"
    f"    return static_cast<std::uint32_t>({scan_timestamp_match.group(1)});\n"
    "}\n"
    "static bool productionGen1GlucoseValid(std::uint32_t time, int id, std::uint16_t value) {\n"
    f"    return {glucose_valid_expression};\n"
    "}\n"
)
history_writer = '\n'.join([
    extract('static bool writeGen1HistorySlot(', history_source),
    extract('bool addStreamHistory(', history_source),
])
scan_publication = extract('static void finishGen1ScanHistory(', history_source)
fixtures = ['libre2-processing', 'libre2-frames', 'libre2-wear', 'libre2-history-write',
            'libre2-scan-timestamp', 'libre2-nfr1-history', 'libre2-scan-publication']
selected = sys.argv[1:] or fixtures
if any(name not in fixtures for name in selected):
    raise SystemExit("Unknown Libre 2 fixture")
with tempfile.TemporaryDirectory(prefix='libre2-processing-') as directory:
    for name in selected:
        fixture = (root / f'tools/fixtures/{name}.cpp').read_text()
        fixture = fixture.replace('/* SENSOR_METHODS */', sensor).replace('/* FRAME_METHODS */', frames)
        fixture = fixture.replace('/* HISTORY_WRITER_METHODS */', history_writer)
        fixture = fixture.replace('/* GEN1_SCAN_TIMESTAMP_METHODS */', timestamp_methods)
        fixture = fixture.replace('/* GEN1_SCAN_PUBLICATION */', scan_publication)
        test = Path(directory) / f'{name}.cpp'
        binary = Path(directory) / name
        test.write_text(fixture)
        subprocess.run(shlex.split(os.environ.get('CXX', 'c++')) + [
            '-std=c++20', '-O1', '-DNOLOG', '-I', str(root / 'tools/fixtures/libre2-stubs'), '-I', str(cpp), str(test), '-o', str(binary),
        ], check=True)
        subprocess.run([str(binary)], check=True)
