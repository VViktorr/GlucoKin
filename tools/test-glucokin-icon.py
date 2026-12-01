#!/usr/bin/env python3
"""Check that the launcher and widget picker share the variant-specific icon."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1] / "Common/src"
A = "{http://schemas.android.com/apk/res/android}"
ICON = "@mipmap/glucokin_app_icon"
PICKER = "@mipmap/glucokin_picker_icon"


class IconTests(unittest.TestCase):
    def test_application_and_all_widget_receivers_use_new_resource(self):
        for flavor in ("main", "mobile", "wear"):
            app = ET.parse(ROOT / flavor / "AndroidManifest.xml").getroot().find("application")
            self.assertEqual(PICKER if flavor == "mobile" else ICON, app.get(A + "icon"), flavor)
            if flavor == "main":
                self.assertEqual(ICON, app.get(A + "roundIcon"))
            if flavor == "mobile":
                self.assertEqual(PICKER, app.get(A + "roundIcon"))
                widgets = [receiver for receiver in app.findall("receiver")
                           if any(meta.get(A + "name") == "android.appwidget.provider"
                                  for meta in receiver.findall("meta-data"))]
                self.assertEqual(4, len(widgets))
                for receiver in widgets:
                    self.assertEqual(PICKER, receiver.get(A + "icon"), receiver.get(A + "name"))

    def test_mobile_picker_has_separate_bitmap_and_debug_override(self):
        import struct
        bitmap = ROOT / "mobile/res/mipmap-xhdpi/glucokin_picker_icon.png"
        data = bitmap.read_bytes()
        self.assertEqual(b"\x89PNG\r\n\x1a\n", data[:8])
        self.assertEqual((96, 96), struct.unpack_from(">II", data, 16))
        common = ET.parse(ROOT / "main/AndroidManifest.xml").getroot().find("application")
        for tag, name in (("activity", ".MainActivity"), ("activity-alias", ".glucodata")):
            item = next(x for x in common.findall(tag) if x.get(A + "name") == name)
            self.assertEqual(ICON, item.get(A + "icon"))
        debug = ET.parse(ROOT / "mobileDebug/AndroidManifest.xml").getroot().find("application")
        self.assertEqual(ICON, debug.get(A + "icon"))
        self.assertEqual(ICON, debug.get(A + "roundIcon"))
        self.assertEqual(4, len(debug.findall("receiver")))
        for receiver in debug.findall("receiver"):
            self.assertEqual(ICON, receiver.get(A + "icon"))

    def test_release_mark_and_debug_letter_are_distinct(self):
        for flavor, foreground in (
            ("main", "@mipmap/juggluco_launcher_mark"),
            ("debug", "@drawable/juggluco_debug_launcher_foreground"),
        ):
            icon = ET.parse(ROOT / flavor / "res/mipmap-anydpi/glucokin_app_icon.xml").getroot()
            self.assertEqual("adaptive-icon", icon.tag)
            self.assertEqual(foreground, icon.find("foreground").get(A + "drawable"))
        layer = ET.parse(ROOT / "debug/res/drawable/juggluco_debug_launcher_foreground.xml").getroot()
        self.assertEqual(["@mipmap/juggluco_launcher_mark", "@drawable/juggluco_debug_letter"],
                         [item.get(A + "drawable") for item in layer.findall("item")])

    def test_no_legacy_bitmap_or_adaptive_icon_remains(self):
        for flavor in ("main", "debug", "releasedub", "releasedub2"):
            resources = ROOT / flavor / "res"
            for path in resources.glob("mipmap*/ic_launcher*"):
                self.fail(f"Obsolete launcher file: {path}")
        aliases = ET.parse(ROOT / "main/res/values/legacy_launcher_aliases.xml").getroot()
        self.assertEqual({
            "ic_launcher": "@mipmap/glucokin_app_icon",
            "ic_launcher_round": "@mipmap/glucokin_app_icon",
            "ic_launcher_foreground": "@mipmap/juggluco_launcher_mark",
        }, {item.get("name"): item.text for item in aliases.findall("item")})


if __name__ == "__main__":
    unittest.main()
