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

    ./gradlew :Common:clean -PjugglucoAbi=arm64-v8a -PjugglucoCompactDebug=true
    ./gradlew :Common:assembleMobileDebug -PjugglucoAbi=arm64-v8a -PjugglucoCompactDebug=true --no-build-cache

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

## Measured compression and incremental packaging diagnosis

Actions run 46639176283 (52033c1) passed all jobs, including 157 Kotlin tests.
Ordinary compressed debug: 70,846,010 bytes; compact R8 debug: 70,786,360 bytes.
The latter has only 51,990,517 bytes of live ZIP entry payload and three DEX
files (19.60 MB compressed, down from 35.82 MB). Direct inspection of the
downloaded signed APK found two particularly large internal gaps, 8,447,179
and 8,968,190 bytes, over 99.98% zero bytes and containing obsolete local
ZIP headers. This is consistent with reuse of the ordinary debug archive
during incremental packaging, not with extra live app features.

CI now cleans module outputs before building compact debug, disables build
cache for that build, reports internal ZIP gaps separately from the APK
signing block, and rejects more than 2 MB of such gaps. No post-signing
rewrites. The expected compact size is roughly 52 MB if the clean build has
little padding; the next signed APK is required to confirm this. Raw audio
(7.55 MB) and fonts (5.41 MB) are the largest remaining resource types.
Do not delete alarm sounds or fonts merely to meet an arbitrary size target.


## Verified clean builds and prerelease 1.5.1

Run 46641777348: ordinary Debug 70,846,010 bytes; Compact Debug 52,316,906
bytes; internal gaps exactly zero. Run 46642649580 published gen1-v1.5.1:
Phone 47,607,141 bytes and Wear 35,850,199 bytes, both ARM32 + ARM64.
Phone release compressed payload includes 9.04 MB ARM64, 8.49 MB ARM32,
6.96 MB DEX and 14.21 MB resources. ARM64-only release is estimated at about
39 MB (not built or verified yet). Keep dual-ABI distribution for compatibility;
an optional per-ABI release asset can achieve the size goal without removing
features. No automatic-update manifest on the experimental release.

## Resource audit: signed gen1-v1.5.1 phone APK

Inspected the actual release archive from run 46642649580, not just repository
file sizes. The old blue graph icon (128,107 bytes) and new GlucoKin mark
(30,186 bytes) both occur as exact Git blob matches in the APK. Verified their
appearance directly. Removed 32 obsolete density bitmaps and redundant adaptive
XML files (1021730 source bytes), including two empty WebP files.
Legacy resource names now alias the new adaptive icon; debug retains its d overlay.
The unreferenced Play Store artwork outside res is not counted as APK payload.
DUB legacy bitmap assets are removed as well; legacy drawable names remain
valid with the shared mark and background.

Actual compressed resource entries by extension: M4A 6,163,702 bytes,
TTF 5,409,700, MP3 1,256,503, PNG 625,051, XML 449,958, WebP 172,864,
OGG 129,169. Exact duplicate resource payloads larger than 1 KB account for
only 3,119 excess compressed bytes across five groups. Wholesale deduplication
is not a meaningful saving. The 8.49 MB ARM32 payload remains the largest
optional reduction for an ARM64 phone. An ARM64-only release build was started
from the 1.5.1 snapshot in run 46646812970 (before icon cleanup).

Next investigate font coverage/embedding, resources.arsc string pool size,
and audio encoding without weakening alert audibility. Do not remove alarm
presets, font choices, translations, or required JNI libraries by assumption.
Resource tests and APK compilation must confirm the cleanup; check widget
picker on-device because launcher caching can survive an app update.
