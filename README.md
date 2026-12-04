<img src="Common/src/main/ic_launcher-playstore.png" alt="GlucoKin app icon" width="144" height="144" align="left">

### GlucoKin

GlucoKin is an experimental continuous glucose monitoring app for Android and Wear OS, based on [JugglucoNG](https://github.com/ctqvva/JugglucoNG). It brings glucose readings, trends, alarms, reports, and a treatment journal together in a Material 3 Expressive interface.

<br clear="left"/>

> [!WARNING]
> **Experimental software. GlucoKin is not a medical device.**
>
> Readings may be incorrect, delayed, or missing. Use the manufacturer’s official system or another appropriate method to verify clinically significant readings before making treatment decisions.

## Download and updates

Download APKs from [GitHub Releases](https://github.com/VViktorr/JugglucoNG-personal/releases). The phone app requires Android 14 or later. The watch app requires Wear OS 5 or later.

| APK filename suffix | Install on |
| --- | --- |
| `-phone.apk` | Android phone |
| `-wear.apk` | Wear OS watch |

Both packages include ARM64 and ARM32 support. Releases include checksums in `SHA256SUMS.txt` and build metadata. Back up your settings and data before switching from another build. An in-place Android update requires a matching app ID and signing key.

## Libre 2 Gen1 in Kotlin

**GlucoKin uses a Kotlin driver for FreeStyle Libre 2 Gen1.** Kotlin handles NFC activation and FRAM reads, Bluetooth LE communication, frame decoding, and processing of glucose, trend, and history. The driver uses JNI to access shared native storage and synchronization. Supported Gen2 sensors use a separate Kotlin connection path.

- **Warm-up.** The home-screen sensor bar counts down the first 60 minutes from the recorded sensor start. Its red fill shrinks from right to left. The countdown continues if a reading arrives before warm-up ends.
- **Bluetooth diagnostics.** Diagnostic logs record GATT session identifiers, service-discovery results, handshake timing, and app-requested disconnects. These diagnostic fields exclude Bluetooth addresses and sensor payloads.
- **LibreView.** Choose the region and units, reauthenticate, and retry sensor registration.

See the [Libre 2 driver guide](docs/libre2-managed-driver.md) for recovery behavior and verification commands.

## Features

- **Dashboard and charts.** Customize panel order, width, and typography. Adjust the graph scale and see glucose, trend, delta, and active insulin. Statistics include time in range, GMI, and AGP percentiles.
- **Widgets and notifications.** Choose from classic, chart, range, and clock/weather widgets. Use the always-on display, floating glucose overlay, or Android Live Updates on supported devices. On Wear OS, choose a standard notification icon, glucose value, trend arrow, or both.
- **Alarms.** Configure low and high glucose, rapid changes, forecast, signal loss, and sensor expiry alerts. Available options include spoken alerts and vibration first.
- **Journal and prediction.** Log meals and treatments, track insulin and carbs on board, import AAPS treatment information, and use configurable on-device glucose prediction. The journal refreshes Health Connect activity when opened.
- **PDF reports.** Export [LibreView-style reports](docs/libreview-report-layout.md) with AGP views, calendar summaries, and meal profiles.
- **History and integrations.** Back up settings, import Juggluco TSV history, and export data and calibrations. Follow or upload to Nightscout, synchronize with another phone using [Clone](docs/clone.md), or share readings through broadcasts and the [outbound API](docs/outbound-api.md).

## Sensors and data sources

- Abbott FreeStyle Libre, Libre 2, Libre 2+, Libre 3, and Libre 3+
- Dexcom G7 and ONE+
- CareSens Air and Accu-Chek SmartGuide
- Sibionics GS1 (EU, Chinese, and Hematonix) and Sibionics 2
- AiDex X, LinX, iCan i3/i6, Anytime, Yuwell, MQ, Glutec, Ottai, and SyAi

Nightscout and HTTP API follower sources are supported. Multiple direct sensors can run together, with optional handover when the current sensor reaches its official expiry. Compatible Bluetooth glucose meters can log readings directly to the journal. Sensor compatibility may change with firmware, protocol, or online service updates.

## Screenshots

### Android phone

| Dashboard – side by side | Dashboard – stacked | Statistics |
| :---: | :---: | :---: |
| <a href="docs/assets/kotlin/phone-dashboard-side-by-side.webp"><img src="docs/assets/kotlin/phone-dashboard-side-by-side.webp" width="240" alt="Dashboard – side by side"></a> | <a href="docs/assets/kotlin/phone-dashboard-stacked.webp"><img src="docs/assets/kotlin/phone-dashboard-stacked.webp" width="240" alt="Dashboard – stacked"></a> | <a href="docs/assets/kotlin/phone-statistics.webp"><img src="docs/assets/kotlin/phone-statistics.webp" width="240" alt="Statistics"></a> |

| Settings | Card proportions | Chart settings |
| :---: | :---: | :---: |
| <a href="docs/assets/kotlin/phone-settings.webp"><img src="docs/assets/kotlin/phone-settings.webp" width="240" alt="Settings"></a> | <a href="docs/assets/kotlin/phone-card-proportions.webp"><img src="docs/assets/kotlin/phone-card-proportions.webp" width="240" alt="Card proportions"></a> | <a href="docs/assets/kotlin/phone-chart-settings.webp"><img src="docs/assets/kotlin/phone-chart-settings.webp" width="240" alt="Chart settings"></a> |

### Wear OS

| Wear OS dashboard | Watch face complication | Notification icon settings |
| :---: | :---: | :---: |
| <a href="docs/assets/kotlin/wear-dashboard.webp"><img src="docs/assets/kotlin/wear-dashboard.webp" width="200" alt="Wear OS dashboard"></a> | <a href="docs/assets/kotlin/wear-watchface.webp"><img src="docs/assets/kotlin/wear-watchface.webp" width="200" alt="Watch face complication"></a> | <a href="docs/assets/kotlin/wear-notification-settings.webp"><img src="docs/assets/kotlin/wear-notification-settings.webp" width="200" alt="Notification icon settings"></a> |

Click any screenshot to view it at full size.

## Building

Use JDK 21, Android SDK Platform 37.2, Build-Tools 37.0.0, NDK r30 (`30.0.16248370`), and CMake 4.1.2. The repository includes the Gradle 9.9.3 wrapper.

| SDK setting | Phone | Wear OS |
| --- | --- | --- |
| Compile SDK | 37.2 | 37.2 |
| Target SDK | 36 | 35 |
| Minimum OS | Android 14 (API 34) | Wear OS 5 (API 34) |

Initialize the libjuice submodule from the repository root before building.

```sh
git submodule update --init --recursive
```

### Windows (PowerShell)

In Android Studio, open **Tools → SDK Manager** to find the **Android SDK Location**. Under **SDK Tools**, install **Android SDK Command-line Tools (latest)**. Set `ANDROID_HOME` to that SDK location. The example uses the default Windows path and [Android CLI](https://developer.android.com/tools/agents/android-cli/commands/sdk_install).

```powershell
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$androidCli = Join-Path $env:ANDROID_HOME 'cmdline-tools\latest\bin\android.exe'
if (-not (Test-Path -LiteralPath $androidCli -PathType Leaf)) {
    throw "Check ANDROID_HOME and install Android SDK Command-line Tools (latest)."
}

& $androidCli "--sdk=$env:ANDROID_HOME" sdk install 'platforms/android-37.2' 'platforms/android-36' 'build-tools/37.0.0' 'ndk/30.0.16248370' 'cmake/4.1.2'
if ($LASTEXITCODE -ne 0) { throw "SDK package installation failed." }

.\gradlew.bat :Common:assembleMobileDebug :Common:assembleWearDebug
```

The Android Studio SDK Manager can also install the packages. Under **SDK Platforms**, select Android SDK Platform 37.2 and 36. Under **SDK Tools**, enable **Show Package Details** and select Build-Tools 37.0.0, NDK (Side by side) 30.0.16248370, and CMake 4.1.2.

For a local phone and Wear OS build with a timestamped APK archive, run [`BUILD.ps1`](BUILD.ps1) from the repository root. It requires Python 3.9 or newer to verify the JNI libraries and restore missing files from the baseline pinned in `scripts/dist/build-inputs.json`.

```powershell
.\BUILD.ps1                          # Release APKs
.\BUILD.ps1 -Configuration Debug     # Debug APKs
.\BUILD.ps1 -Clean                   # Clean first, then build Release
```

Archives are stored in `Builds/Build-<timestamp>/` with `SHA256.txt` and `BUILD-INFO.txt`. Release signing follows your Gradle configuration.

Run these commands in the same PowerShell session. To persist the SDK location for this checkout, set `sdk.dir` in the root `local.properties` file, for example `sdk.dir=C:/Users/YourName/AppData/Local/Android/Sdk`. If the file already has an SDK path, make sure it points to the same installation.

### Linux and macOS (Bash)

Set `ANDROID_HOME` to your SDK directory and install Android SDK Command-line Tools (latest).

```sh
bash scripts/dist/install-sdk.sh
./gradlew :Common:assembleMobileDebug :Common:assembleWearDebug
```

See the [build scripts](scripts/README.md) and the [release workflow](.github/workflows/personal-apk-release.yml) for build and release tooling.

### Test the Libre 2 Gen1 driver

Run the host Kotlin tests on JDK 21 with the pinned JARs listed in the [Gen1 debug workflow](.github/workflows/libre2-gen1-debug.yml). The native fixture command additionally requires Python 3 and a C++ compiler.

```sh
bash tools/test-libre2-gen1-host.sh /path/to/test-jars
python3 tools/test-libre2-processing.py
```

The same workflow builds and verifies the ARM64 phone Debug APK. Use a phone and sensor to verify NFC scanning, BLE streaming, and recovery after an app restart.

## License and credits

GlucoKin is licensed under [GPL-3.0](LICENSE.txt). It builds on [JugglucoNG](https://github.com/ctqvva/JugglucoNG) and Juggluco by Jaap Korthals Altes. See the license for redistribution terms and the warranty disclaimer.

### Bundled font licenses

| Fonts | License and notices |
| --- | --- |
| IBM Plex Sans, Comfortaa, DM Sans, Inter, Noto Sans, Oswald, Plus Jakarta Sans, Poppins, Roboto Condensed, Roboto Flex, Rubik | SIL Open Font License 1.1. [Individual licenses and copyright notices](Common/src/main/assets/font_licenses/) |
| Ubuntu | [Ubuntu Font Licence 1.0](Common/src/main/assets/font_licenses/ubuntu.txt) |
| HarmonyOS Sans | [Huawei HarmonyOS Sans Fonts License Agreement](Common/src/main/assets/font_licenses/harmonyos.txt) and [copyright notice](Common/src/main/assets/font_licenses/NOTICE.txt) |
| PDF report fonts | SIL Open Font License 1.1. [Inter](Common/src/mobile/assets/report_fonts/Inter-OFL.txt) and [Liberation Sans](Common/src/mobile/assets/report_fonts/Liberation-OFL.txt) |
| Open Sans used in mobile resources | [SIL Open Font License 1.1](Common/src/mobile/assets/font_licenses/opensans.txt) |
| Carlito subset in the native renderer | [SIL Open Font License 1.1](Common/src/main/assets/font_licenses/carlito.txt) |

The selectable fonts’ licenses are available under **About → Font licences** on the phone and in the watch settings. For font sources and checksums, see the [font catalog documentation](docs/fonts/README.md).
