# Building GlucoKin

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

For a local phone and Wear OS build with a timestamped APK archive, run [`BUILD.ps1`](../BUILD.ps1) from the repository root. It requires Python 3.9 or newer to verify the JNI libraries and restore missing files from the baseline pinned in `scripts/dist/build-inputs.json`.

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

See the [build scripts](../scripts/README.md) and the [release workflow](../.github/workflows/fast-release.yml) for build and release tooling.

### Test the Libre 2 Gen1 driver

Run the host Kotlin tests on JDK 21 with the pinned JARs listed in the [Gen1 debug workflow](../.github/workflows/libre2-gen1-debug.yml). The native fixture command additionally requires Python 3 and a C++ compiler.

```sh
bash tools/test-libre2-gen1-host.sh /path/to/test-jars
python3 tools/test-libre2-processing.py
```

The same workflow builds and verifies the ARM64 phone Debug APK. Use a phone and sensor to verify NFC scanning, BLE streaming, and recovery after an app restart.
