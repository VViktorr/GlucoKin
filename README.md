<img src="Common/src/main/ic_launcher-playstore.png" alt="GlucoKin app icon" width="140" height="140" align="left">

### GlucoKin
GlucoKin is an experimental continuous glucose monitoring app for Android and Wear OS, based on [JugglucoNG](https://github.com/ctqvva/JugglucoNG). It brings readings, trends, alarms, reports, and a treatment journal together in a Material 3 Expressive interface.

<br clear="left">

[Project website](https://vviktorr.github.io/GlucoKin/) · [Download the latest release](https://github.com/VViktorr/GlucoKin/releases/latest) · [Browse releases and changes](https://github.com/VViktorr/GlucoKin/releases) · [Build from source](docs/building.md)

> [!WARNING]
> **Experimental software. GlucoKin is not a medical device.**
>
> Readings may be incorrect, delayed, or missing. Use the manufacturer’s official system or another appropriate method to verify clinically significant readings before making treatment decisions.

## Install

| Device | Minimum version | Release asset |
| --- | --- | --- |
| Android phone | Android 14 | `-phone.apk` |
| Wear OS watch | Wear OS 5 | `-wear.apk` |

Both APKs support ARM64 and ARM32. Releases include `SHA256SUMS.txt` and build metadata. Back up your settings and data before switching builds. Android updates an existing installation when the app ID and signing key match.

## Features

| Feature | What you can do |
| --- | --- |
| Dashboard and charts | View glucose, trend, delta, and active insulin. Customize panel proportions and graph scale. Arrange up to 12 pinned tiles in three rows, including a glucose unit converter. |
| Widgets and Wear OS | Use classic, chart, range, and clock/weather widgets, plus AOD, a floating overlay, and Android Live Updates on supported devices. On Wear OS, choose an icon, value, trend arrow, or both. |
| Alarms | Set alerts for low and high glucose, rapid changes, forecast, signal loss, and sensor expiry, with spoken alerts and vibration options. |
| Journal and prediction | Log meals and treatments, track insulin and carbs on board, import AAPS treatments, and use configurable on-device prediction. The journal refreshes Health Connect activity when opened. |
| Statistics and PDF reports | View time in range, GMI, and AGP percentiles. Export AGP and [LibreView-style PDF reports](docs/libreview-report-layout.md) with calendar summaries and meal profiles. |
| History and integrations | Back up settings, import Juggluco TSV history, and export data and calibrations. Follow or upload to Nightscout, sync with another phone using [Clone](docs/clone.md), or share readings via broadcasts and the [outbound API](docs/outbound-api.md). |

## Sensors and data sources

- **Abbott** — FreeStyle Libre, Libre 2, Libre 2+, Libre 3, and Libre 3+
- **Dexcom** — G7 and ONE+
- **Sibionics** — GS1 (EU, Chinese, and Hematonix) and Sibionics 2
- **Other supported sensors** — CareSens Air, Accu-Chek SmartGuide, AiDex X, LinX, iCan i3/i6, Anytime, Yuwell, MQ, Glutec, Ottai, and SyAi

GlucoKin supports Nightscout and HTTP API follower sources, multiple direct sensors with optional handover at official expiry, and journal entries from compatible Bluetooth glucose meters. Compatibility may change with firmware, protocol, or online service updates.

### Libre 2 Gen1 in Kotlin

The Kotlin driver handles NFC activation and FRAM reads, BLE communication, frame decoding, and glucose, trend, and history processing. JNI provides access to shared storage and synchronization. Supported Gen2 sensors use a separate Kotlin connection path.

The dashboard sensor bar counts down 60 minutes from the recorded start. Its red fill shrinks from right to left, and the countdown continues if a reading arrives early. The BLE connection log includes service discovery, login timing, and app-requested disconnects. LibreView settings allow region and unit selection, reauthentication, and registration retries. [Libre 2 driver guide](docs/libre2-managed-driver.md)

## Screenshots

<details>
<summary>Android and Wear OS gallery</summary>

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

</details>

## Build and development

- [Build GlucoKin on Windows, Linux, or macOS](docs/building.md)
- [PowerShell build script](BUILD.ps1) · [Build script reference](scripts/README.md)
- [GitHub Actions: Fast Release](.github/workflows/fast-release.yml) · [Gen1 debug and verification](.github/workflows/libre2-gen1-debug.yml)

## License and credits

GlucoKin is licensed under [GPL-3.0](https://github.com/VViktorr/GlucoKin/blob/main/LICENSE.txt). It builds on [JugglucoNG](https://github.com/ctqvva/JugglucoNG) by ctqvva and Juggluco by Jaap Korthals Altes. See the license for redistribution terms and the warranty disclaimer.

<details>
<summary>Bundled font licenses</summary>

| Fonts | License and notices |
| --- | --- |
| IBM Plex Sans, Comfortaa, DM Sans, Inter, Noto Sans, Oswald, Plus Jakarta Sans, Poppins, Roboto Condensed, Roboto Flex, Rubik | SIL Open Font License 1.1. [Individual licenses and copyright notices](Common/src/main/assets/font_licenses/) |
| Ubuntu | [Ubuntu Font Licence 1.0](Common/src/main/assets/font_licenses/ubuntu.txt) |
| HarmonyOS Sans | [Huawei HarmonyOS Sans Fonts License Agreement](Common/src/main/assets/font_licenses/harmonyos.txt) and [copyright notice](Common/src/main/assets/font_licenses/NOTICE.txt) |
| PDF report fonts | SIL Open Font License 1.1. [Inter](Common/src/mobile/assets/report_fonts/Inter-OFL.txt) and [Liberation Sans](Common/src/mobile/assets/report_fonts/Liberation-OFL.txt) |
| Open Sans used in mobile resources | [SIL Open Font License 1.1](Common/src/mobile/assets/font_licenses/opensans.txt) |
| Carlito subset in the native renderer | [SIL Open Font License 1.1](Common/src/main/assets/font_licenses/carlito.txt) |

The selectable fonts’ licenses are available under **About → Font licences** on the phone and in the watch settings. For font sources and checksums, see the [font catalog documentation](docs/fonts/README.md).

</details>
