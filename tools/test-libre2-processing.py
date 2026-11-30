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
history_writer = '\n'.join([
    extract('static void writeGen1HistorySlot(', history_source),
    extract('bool addStreamHistory(', history_source),
])
fixtures = ['libre2-processing', 'libre2-frames', 'libre2-wear', 'libre2-history-write']
selected = sys.argv[1:] or fixtures
if any(name not in fixtures for name in selected):
    raise SystemExit("Unknown Libre 2 fixture")
with tempfile.TemporaryDirectory(prefix='libre2-processing-') as directory:
    for name in selected:
        fixture = (root / f'tools/fixtures/{name}.cpp').read_text()
        fixture = fixture.replace('/* SENSOR_METHODS */', sensor).replace('/* FRAME_METHODS */', frames)
        fixture = fixture.replace('/* HISTORY_WRITER_METHODS */', history_writer)
        test = Path(directory) / f'{name}.cpp'
        binary = Path(directory) / name
        test.write_text(fixture)
        subprocess.run(shlex.split(os.environ.get('CXX', 'c++')) + [
            '-std=c++20', '-O1', '-DNOLOG', '-I', str(root / 'tools/fixtures/libre2-stubs'), '-I', str(cpp), str(test), '-o', str(binary),
        ], check=True)
        subprocess.run([str(binary)], check=True)
