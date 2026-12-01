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

## Three-way follow-up (fresh 1.5.3 install still shows old icon)

The first 1.5.4 build compiled successfully but still executed optimizeMobileReleaseResources; its path check failed. The new workflow creates three independent signed artifacts, all based on the same release source, version and native libraries:

- named-resources: keep R8 and resource shrinking enabled; disable the separate AAPT resource optimization task with android.enableResourceOptimizations=false. Fail closed if original paths are absent.
- adaptive-picker: change only the six mobile manifest picker references to the existing release adaptive icon (no d badge). Retain package and optimization settings.
- package-id: retain the 1.5.3 bitmap and normal optimization, use tk.glucodata.ng.pickerdiag with corresponding native suffix. Install alongside the normal app; do not activate or connect a sensor in this diagnostic instance.

No release or updater manifest is published. Test only one same-ID artifact at a time; both have identical version codes, so use adb install -r if needed. Do not uninstall the existing app or clear data. Compare group header in widget picker and App info with the default OnePlus icon pack. Package-ID variant has separate data; do not use it as a medical monitor. The changes do not modify sensor algorithms.
