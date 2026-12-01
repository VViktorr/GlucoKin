# APK size – Gen1 debug builds

Baseline measured on bb4c3e7, Actions run 46637106469: 126,003,714 bytes
(126.00 MB decimal). DEX accounted for 90.97 MB, entirely stored (uncompressed);
resources 15.22 MB, native ARM64 libraries 9.37 MB, resources.arsc 8.97 MB.
Native libraries were already compressed. There is no evidence that removing
the shared native drivers would solve this size issue.

All APK variants now request legacy DEX compression from the AGP variant API
before signing. The APK remains an APK, not a ZIP renamed after signing.
The regular debug build keeps debug logs, non-minified bytecode and IDE tools.

The optional compact debug build enables R8 and resource shrinking, excludes
Compose inspection/test-host dependencies, and reuses the release JNI keep
rules but not the log stripping rules. Build locally:

    ./gradlew :Common:assembleMobileDebug -PjugglucoAbi=arm64-v8a -PjugglucoCompactDebug=true

This retains the existing debug application ID and signing configuration; it
replaces an existing debug installation rather than installing beside it.
It does not replace the ordinary debug artifact in CI. The optimized artifact
needs real-device testing (particularly JNI, Bluetooth, widgets and NFC)
before it is used for daily sensor monitoring.

CI verifies the signature and package ID, checks that the ARM64 libg.so exists,
reports actual compressed/uncompressed sizes and rejects uncompressed DEX.
The compact target is approximately 40 MB; exceeding 40 MB is reported as a
warning rather than claiming success or removing functionality to reach it.
No vendor libraries, supported sensor paths, languages, or glucose algorithms
were removed. Final size is not known until the build succeeds.
