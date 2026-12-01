#!/usr/bin/env python3
"""Verify the actual merged mobile APK's manifest and binary resource table.

Resource shrink/obfuscation may rename files and keys; inspect resource IDs
and their concrete payloads rather than guessing from res/ filenames.
"""
import argparse
import struct
import zipfile


def u16(data, at):
    return struct.unpack_from("<H", data, at)[0]


def u32(data, at):
    return struct.unpack_from("<I", data, at)[0]


def chunks(data, start, end):
    at = start
    while at < end:
        kind, header, size = struct.unpack_from("<HHI", data, at)
        if not (8 <= header <= size <= end - at):
            raise ValueError("Invalid resource chunk")
        yield at, kind, header, size
        at += size


def pool(data, at, header):
    count, _, flags, start = struct.unpack_from("<IIII", data, at + 8)
    def get(index):
        if not 0 <= index < count:
            raise ValueError("Invalid string pool index")
        offset = at + start + u32(data, at + header + index * 4)
        if flags & 0x100:
            def length8(pos):
                first = data[pos]
                return (((first & 127) << 8) | data[pos + 1], pos + 2) if first & 128 else (first, pos + 1)
            _, offset = length8(offset)
            length, offset = length8(offset)
            return data[offset:offset + length].decode("utf-8")
        length = u16(data, offset)
        offset += 2
        if length & 0x8000:
            length = ((length & 0x7fff) << 16) | u16(data, offset)
            offset += 2
        return data[offset:offset + length * 2].decode("utf-16le")
    return get


def elements(data):
    strings = None
    for at, kind, header, _ in chunks(data, u16(data, 2), len(data)):
        if kind == 1:
            strings = pool(data, at, header)
        if kind != 0x102:
            continue
        if strings is None:
            raise ValueError("Missing XML strings")
        name = strings(u32(data, at + 20))
        begin = at + 16 + u16(data, at + 24)
        stride, count = u16(data, at + 26), u16(data, at + 28)
        attrs = {}
        for index in range(count):
            offset = begin + index * stride
            key = strings(u32(data, offset + 4))
            value_type, value = data[offset + 15], u32(data, offset + 16)
            attrs[key] = strings(value) if value_type == 3 else value
        yield name, attrs


def resource_files(data, rid):
    """Resolve all concrete file configurations of a non-alias resource ID."""
    package_id, type_id, index = rid >> 24, (rid >> 16) & 255, rid & 65535
    strings = None
    paths = set()
    for at, kind, header, size in chunks(data, u16(data, 2), len(data)):
        if kind == 1:
            strings = pool(data, at, header)
            continue
        if kind != 0x200 or u32(data, at + 8) != package_id:
            continue
        type_offset = u32(data, at + 284) if header >= 288 else 0
        for pos, k, h, _ in chunks(data, at + header, at + size):
            if k != 0x201 or data[pos + 8] + type_offset != type_id:
                continue
            flags = data[pos + 9]
            count, start = u32(data, pos + 12), u32(data, pos + 16)
            if flags & 1:  # sparse entry offsets
                offset = next((u16(data, q + 2) * 4
                               for q in range(pos + h, pos + h + 4 * count, 4)
                               if u16(data, q) == index), None)
            elif index >= count:
                offset = None
            elif flags & 2:  # 16-bit offsets
                raw = u16(data, pos + h + 2 * index)
                offset = None if raw == 0xffff else raw * 4
            else:
                raw = u32(data, pos + h + 4 * index)
                offset = None if raw == 0xffffffff else raw
            if offset is None:
                continue
            entry = pos + start + offset
            entry_size, entry_flags = u16(data, entry), u16(data, entry + 2)
            if entry_flags & 1:
                raise ValueError("Complex icon entry")
            if entry_flags & 8:  # compact entry, type in high flag byte
                value_type, value = entry_flags >> 8, u32(data, entry + 4)
            else:
                value_type, value = data[entry + entry_size + 3], u32(data, entry + entry_size + 4)
            if value_type != 3 or strings is None:
                raise ValueError("Icon does not resolve directly to a resource file")
            paths.add(strings(value))
    if not paths:
        raise ValueError(f"No concrete files for icon {rid:#x}")
    return paths


def require(condition, message):
    if not condition:
        raise ValueError(message)


def verify(path, debug=False, adaptive_picker=False):
    with zipfile.ZipFile(path) as apk:
        nodes = list(elements(apk.read("AndroidManifest.xml")))
        app = next(attrs for tag, attrs in nodes if tag == "application")
        picker = app["icon"]
        require(app.get("roundIcon") == picker, "Application icon and roundIcon differ")
        receivers = ("GlucoseWidget", "widget.ExpressiveWidgetReceiver",
                     "widgets.RangeGlucoseWidget", "widgets.ClockWeatherWidget")
        for name in receivers:
            found = [attrs for tag, attrs in nodes if tag == "receiver"
                     and attrs.get("name", "").endswith("." + name)]
            require(len(found) == 1 and found[0].get("icon") == picker,
                    f"Wrong picker icon for {name}")
        main = next(attrs for tag, attrs in nodes if tag == "activity"
                    and attrs.get("name", "").endswith(".MainActivity"))
        alias = next(attrs for tag, attrs in nodes if tag == "activity-alias"
                     and attrs.get("name", "").endswith(".glucodata"))
        adaptive = main.get("icon")
        require(isinstance(adaptive, int) and alias.get("icon") == adaptive,
                "Launcher activity or alias has no explicit adaptive icon")
        table = apk.read("resources.arsc")
        for file in resource_files(table, adaptive):
            require(next(elements(apk.read(file)))[0] == "adaptive-icon",
                    "Launcher resource is not adaptive")
        if debug or adaptive_picker:
            require(picker == adaptive, "Expected picker to use the adaptive launcher icon")
        else:
            require(picker != adaptive, "Release picker must be separate from adaptive launcher")
            for file in resource_files(table, picker):
                data = apk.read(file)
                require(data[:8] == b"\x89PNG\r\n\x1a\n" and
                        struct.unpack_from(">II", data, 16) == (96, 96),
                        "Release picker resource is not the dedicated 96px bitmap")
        print(f"Verified {'Debug' if debug else 'Release'} picker {picker:#x}; "
              f"launcher {adaptive:#x}; all four receivers; concrete APK resources.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk")
    parser.add_argument("--debug", action="store_true")
    parser.add_argument("--adaptive-picker", action="store_true")
    args = parser.parse_args()
    verify(args.apk, args.debug, args.adaptive_picker)
