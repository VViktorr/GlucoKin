#!/usr/bin/env python3
"""Offline regression for APK ZIP gap accounting."""
import importlib.util
import io
from pathlib import Path
import unittest
import zipfile

spec = importlib.util.spec_from_file_location("apk_size", Path(__file__).with_name("report-apk-size.py"))
reporter = importlib.util.module_from_spec(spec)
spec.loader.exec_module(reporter)


class LayoutTests(unittest.TestCase):
    def make_archive(self, gap):
        data = io.BytesIO()
        with zipfile.ZipFile(data, "w", compression=zipfile.ZIP_DEFLATED) as out:
            out.writestr("classes.dex", b"dex" * 1000)
            out.fp.seek(out.start_dir)
            out.fp.write(bytes(gap))
            out.start_dir = out.fp.tell()
            out.writestr("res/raw/example.txt", b"resource")
        return data

    def test_clean_archive(self):
        with zipfile.ZipFile(self.make_archive(0)) as archive:
            self.assertEqual((0, []), reporter.apk_layout(archive, archive.infolist()))

    def test_incremental_zip_gap(self):
        with zipfile.ZipFile(self.make_archive(4096)) as archive:
            self.assertEqual((4096, [(4096, "res/raw/example.txt")]),
                             reporter.apk_layout(archive, archive.infolist()))


if __name__ == "__main__":
    unittest.main()
