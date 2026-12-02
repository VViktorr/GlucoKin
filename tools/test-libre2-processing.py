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
fixtures = ['libre2-processing', 'libre2-frames', 'libre2-wear', 'libre2-history-write', 'libre2-scan-timestamp', 'libre2-nfr1-history']
selected = sys.argv[1:] or fixtures
if any(name not in fixtures for name in selected):
    raise SystemExit("Unknown Libre 2 fixture")
with tempfile.TemporaryDirectory(prefix='libre2-processing-') as directory:
    for name in selected:
        fixture = (root / f'tools/fixtures/{name}.cpp').read_text()
        fixture = fixture.replace('/* SENSOR_METHODS */', sensor).replace('/* FRAME_METHODS */', frames)
        fixture = fixture.replace('/* HISTORY_WRITER_METHODS */', history_writer)
        fixture = fixture.replace('/* GEN1_SCAN_TIMESTAMP_METHODS */', timestamp_methods)
        test = Path(directory) / f'{name}.cpp'
        binary = Path(directory) / name
        test.write_text(fixture)
        subprocess.run(shlex.split(os.environ.get('CXX', 'c++')) + [
            '-std=c++20', '-O1', '-DNOLOG', '-I', str(root / 'tools/fixtures/libre2-stubs'), '-I', str(cpp), str(test), '-o', str(binary),
        ], check=True)
        subprocess.run([str(binary)], check=True)
