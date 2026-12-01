# OnePlus picker diagnostic — 1.5.3 versus Debug

The 1.5.3 actual release archive contains the correct 96 px GlucoKin picker bitmap
and the identical 432 px adaptive foreground used by the normal and compact Debug.
The previous screenshot shows the old graph icon next to the GlucoKin group title,
not a widget preview. The binary manifest/resource verification passed for all four
receivers. The old graph artwork was not found in the visually inspected square
images in the release archive. The Release uses tk.glucodata.ng, Debug uses
tk.glucodata.ng.debug. An external launcher cache or icon pack keyed by package ID
is therefore plausible. The other observed difference is shortened res/ paths in
Release versus readable names in both Debug variants.

This artifact-only diagnostic changes one packaging setting: disable Release
resource shrinking through -PjugglucoPickerDiagnostic=true; preserve code R8,
release signing, same package ID, icon resources and ABI set. Version 1.5.4
allows an update over 1.5.3. Require the actual APK to retain the named icon paths
and pass the existing binary manifest/resource check. Do not publish a release or
change the updater, application ID, component names, or medical algorithms. If
the named-path check fails, the experiment has not isolated the variable.
The owner should first compare the icon on Android's App info screen with the
picker, and try the system default icon style. Do not clear GlucoKin data.
