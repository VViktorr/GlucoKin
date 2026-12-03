#!/usr/bin/env python3
"""Measure the actual signed APK, and reject accidentally uncompressed DEX."""
import argparse
import collections
import os
from pathlib import Path
import re
import struct
import zipfile


def apk_layout(archive, entries):
    """Count unused bytes between live local entries, excluding the signing block."""
    previous_end = 0
    gaps = []
    for entry in sorted(entries, key=lambda item: item.header_offset):
        archive.fp.seek(entry.header_offset)
        header = archive.fp.read(30)
        if len(header) != 30 or header[:4] != b"PK\x03\x04":
            raise ValueError("Invalid local ZIP header")
        name_length, extra_length = struct.unpack_from("<HH", header, 26)
        gap = entry.header_offset - previous_end
        if gap < 0:
            raise ValueError("Overlapping local ZIP records")
        if gap:
            gaps.append((gap, entry.filename))
        previous_end = entry.header_offset + 30 + name_length + extra_length + entry.compress_size
    if previous_end > archive.start_dir:
        raise ValueError("Local ZIP data overlaps central directory")
    return sum(gap for gap, _ in gaps), sorted(gaps, reverse=True)


def report(apk, target_mb=None, max_gap_mb=None):
    groups = collections.defaultdict(lambda: [0, 0])
    with zipfile.ZipFile(apk) as archive:
        entries = archive.infolist()
        dex = [entry for entry in entries if re.fullmatch(r"classes[0-9]*\.dex", entry.filename)]
        for entry in entries:
            name = entry.filename
            group = ("lib/" + name.split("/")[1] if name.startswith("lib/") and name.count("/") >= 2
                     else "DEX" if entry in dex
                     else name.split("/")[0] if "/" in name else "other")
            groups[group][0] += entry.compress_size
            groups[group][1] += entry.file_size
        size = apk.stat().st_size
        payload = sum(entry.compress_size for entry in entries)
        gap_bytes, gaps = apk_layout(archive, entries)
        lines = [f"### APK: {apk.name}", "",
                 f"APK size: {size / 1e6:.2f} MB ({size} bytes)",
                 f"Compressed entry payload: {payload / 1e6:.2f} MB",
                 f"Total ZIP/signature overhead: {(size - payload) / 1e6:.2f} MB",
                 f"Internal ZIP gaps: {gap_bytes / 1e6:.2f} MB ({gap_bytes} bytes)", "",
                 "| Group | In APK (MB) | Uncompressed (MB) |", "|---|---:|---:|"]
        for group, (compressed, raw) in sorted(groups.items(), key=lambda item: -item[1][0]):
            lines.append(f"| {group} | {compressed / 1e6:.2f} | {raw / 1e6:.2f} |")
        lines += ["", "| Largest entries | In APK (MB) | Uncompressed (MB) |", "|---|---:|---:|"]
        for entry in sorted(entries, key=lambda e: -e.compress_size)[:20]:
            lines.append(f"| {entry.filename} | {entry.compress_size / 1e6:.2f} | {entry.file_size / 1e6:.2f} |")
        lines += ["", "| Largest resource types | In APK (MB) |", "|---|---:|"]
        resources = collections.Counter()
        for entry in entries:
            if entry.filename.startswith("res/"):
                resources[entry.filename.split("/")[1].split("-")[0]] += entry.compress_size
        for kind, count in resources.most_common():
            lines.append(f"| {kind} | {count / 1e6:.2f} |")
        if gaps:
            lines += ["", "| Largest internal ZIP gaps before entry | Bytes |", "|---|---:|"]
            for gap, name in gaps[:5]:
                lines.append(f"| {name} | {gap} |")
        stored = [entry.filename for entry in dex if entry.compress_type != zipfile.ZIP_DEFLATED]
        lines += ["", f"DEX entries: {len(dex)}; not DEFLATE-compressed: {len(stored)}."]
        if target_mb is not None:
            lines += [f"Target: {target_mb:g} MB; measured: {size / 1e6:.2f} MB."]
            if size > target_mb * 1e6:
                print(f"::warning::APK above target ({size / 1e6:.2f} MB / {target_mb:g} MB)")
        output = "\n".join(lines)
        print(output)
        if summary := os.environ.get("GITHUB_STEP_SUMMARY"):
            with open(summary, "a", encoding="utf-8") as stream:
                stream.write(output + "\n\n")
        if not dex or stored:
            raise SystemExit("Missing DEX or DEX compression regression: " + ", ".join(stored))
        if max_gap_mb is not None and gap_bytes > max_gap_mb * 1e6:
            raise SystemExit(f"APK contains {gap_bytes / 1e6:.2f} MB of internal gaps; clean packaging required")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--target-mb", type=float)
    parser.add_argument("--max-gap-mb", type=float)
    args = parser.parse_args()
    report(args.apk, args.target_mb, args.max_gap_mb)
