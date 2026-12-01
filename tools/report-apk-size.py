#!/usr/bin/env python3
"""Measure the actual signed APK, and reject accidentally uncompressed DEX."""
import argparse
import collections
import os
from pathlib import Path
import re
import zipfile


def report(apk, target_mb=None):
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
        lines = [f"### APK: {apk.name}", "",
                 f"APK size: {size / 1e6:.2f} MB ({size} bytes)", "",
                 "| Group | In APK (MB) | Uncompressed (MB) |", "|---|---:|---:|"]
        for group, (compressed, raw) in sorted(groups.items(), key=lambda item: -item[1][0]):
            lines.append(f"| {group} | {compressed / 1e6:.2f} | {raw / 1e6:.2f} |")
        lines += ["", "| Largest entries | In APK (MB) | Uncompressed (MB) |", "|---|---:|---:|"]
        for entry in sorted(entries, key=lambda e: -e.compress_size)[:20]:
            lines.append(f"| {entry.filename} | {entry.compress_size / 1e6:.2f} | {entry.file_size / 1e6:.2f} |")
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


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--target-mb", type=float)
    args = parser.parse_args()
    report(args.apk, args.target_mb)
