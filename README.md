# KotlForge

KotlForge is a Kotlin-powered command-line tool that builds, deploys, and watches Android projects. Point it at any Android project that has a Gradle Wrapper and it will invoke the build, locate the APK, deploy it to a connected device, and watch for changes to rebuild automatically.

## Features

- Detects your JDK and Android SDK configuration (`doctor`)
- Builds any Android project using its own Gradle Wrapper (`build`)
- Deploys APKs to connected devices over USB or WiFi (`deploy`)
- Watches source files and rebuilds automatically on change (`watch`)
- Lightning hot-swap mode — push bytecode without reinstalling (`watch --lightning`)
- Reports build output as structured JSON (`--format json`)
- Works with any Android project — never modifies the target project

---

## Setup

### 1. Prerequisites

Install the following before cloning KotlForge:

**JDK 17** (required — JDK 25 breaks Gradle 8.x)

```bash
brew install --cask sapmachine-jdk17
```

**Android SDK command-line tools**

```bash
brew install android-commandlinetools
sdkmanager --licenses
sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0"
```

**Verify both are present**

```bash
java -version          # must show 17.x
adb --version          # must resolve
```

---

### 2. Set environment variables

Add the following to your `~/.zshrc` (or `~/.bashrc`):

```bash
# JDK 17 — required for Gradle 8.x compatibility
export JAVA_HOME="/Library/Java/JavaVirtualMachines/sapmachine-17.jdk/Contents/Home"
export PATH="$JAVA_HOME/bin:$PATH"

# Android SDK
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
export PATH=$PATH:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools
```

> If you installed SAP Machine via Homebrew cask, the exact path is:
> `/Users/<you>/Library/Java/JavaVirtualMachines/sapmachine-17.0.x/Contents/Home`
> Run `/usr/libexec/java_home -v 17` to find it.

Apply immediately:

```bash
source ~/.zshrc
```

---

### 3. Clone and build KotlForge

```bash
git clone https://github.com/2025sl93046/KotlForge.git
cd KotlForge
./gradlew :cli:installDist
```

The CLI binary is produced at:

```
cli/build/install/kotlforge/bin/kotlforge
```

---

### 4. Add KotlForge to your PATH (optional but recommended)

Add an alias to `~/.zshrc`:

```bash
alias kotlforge="/path/to/KotlForge/cli/build/install/kotlforge/bin/kotlforge"
```

Replace `/path/to/KotlForge` with the absolute path where you cloned the repo, then reload:

```bash
source ~/.zshrc
```

You can now use `kotlforge` from any directory.

---

### 5. Verify the setup

```bash
kotlforge doctor
```

Expected output:

```
KotlForge Doctor
  [  OK  ]  JDK 17 · Android SDK · Gradle 8.11 · AGP 8.x
  Status: OK
```

---

## Usage

### Build an Android project

```bash
kotlforge build --project /path/to/android-app
kotlforge build --project /path/to/android-app --variant release
kotlforge build --project /path/to/android-app --format json   # CI-friendly output
```

### Deploy to a device

```bash
# USB — auto-selects the connected device
kotlforge deploy --project /path/to/android-app

# WiFi — interactive setup (pair + connect in one command)
kotlforge deploy --project /path/to/android-app --setup

# WiFi — connect to a previously paired device
kotlforge deploy --project /path/to/android-app --connect 192.168.1.x:PORT

# List saved WiFi devices
kotlforge deploy --project /path/to/android-app --devices
```

### Watch and auto-deploy

```bash
# Standard — rebuild + reinstall on every change
kotlforge watch --project /path/to/android-app --auto-deploy

# Lightning — rebuild + hot-swap bytecode, no reinstall (Android 8+)
kotlforge watch --project /path/to/android-app --auto-deploy --lightning

# Suppress informational output
kotlforge watch --project /path/to/android-app --auto-deploy --lightning --quiet
```

---

## CLI reference

### `doctor`

Checks that your machine has the required tools configured.

| Flag | Default | Description |
|---|---|---|
| `--project`, `-p` | `.` | Path to the Android project |
| `--format`, `-f` | `text` | Output format (`text` or `json`) |

### `build`

Builds an Android project using its own Gradle Wrapper.

| Flag | Default | Description |
|---|---|---|
| `--project`, `-p` | `.` | Path to the Android project |
| `--variant`, `-v` | `debug` | Build variant (`debug` or `release`) |
| `--format`, `-f` | `text` | Output format (`text` or `json`) |

On success, writes `kotlforge-report.json` to the project root:

```json
{
  "schemaVersion": "1.0",
  "timestamp": "2026-11-29T19:31:48Z",
  "projectRoot": "/path/to/android-app",
  "variant": "debug",
  "success": true,
  "durationMillis": 7515,
  "artifacts": [
    { "type": "APK", "path": "...app-debug.apk", "sizeBytes": 21409085 }
  ],
  "diagnostics": []
}
```

### `deploy`

Builds and deploys an APK to a connected Android device over USB or WiFi.

| Flag | Description |
|---|---|
| `--project`, `-p` | Path to the Android project |
| `--variant`, `-v` | Build variant (default: `debug`) |
| `--device`, `-d` | Target device serial (auto-selected if only one connected) |
| `--pair` | WiFi pairing address (`ip:port`) |
| `--code` | Pairing code for WiFi pairing |
| `--connect` | WiFi connection address (`ip:port`) |
| `--setup` | Interactive WiFi setup: pair and connect step by step |
| `--devices` | List saved WiFi devices |

### `watch`

Watches source files and rebuilds (and optionally redeploys) automatically on every change.

| Flag | Description |
|---|---|
| `--project`, `-p` | Path to the Android project |
| `--variant`, `-v` | Build variant (default: `debug`) |
| `--deploy`, `-d` | Deploy to this device serial after each successful build |
| `--auto-deploy` | Deploy to auto-selected device after each successful build |
| `--lightning` | Hot-swap bytecode without reinstalling (Android 8+, method body changes only) |
| `--incremental` | Use `adb install --incremental` (Android 11+, falls back automatically) |
| `--quiet`, `-q` | Suppress informational warnings |

---

## Configuration

Optionally add a `kotlforge.json` file to your Android project root to customise behaviour:

```json
{
  "defaultVariant": "debug",
  "defaultTasks": [],
  "jdkPath": null,
  "watchPaths": ["app/src"],
  "watchIgnorePatterns": ["**/*.class", "**/build/**", "**/.gradle/**", "**/.git/**", "**/kotlforge-build.log"]
}
```

---

## Architecture

```
+------------------------------------------------------------------+
|                        User / Terminal                           |
+------------------------------------------------------------------+
                               |
                               v
+------------------------------------------------------------------+
|                         cli module                               |
|   DoctorCommand   BuildCommand   DeployCommand   WatchCommand    |
+----+----------+--------+---------------+---------------+---------+
     |          |        |               |               |
     v          v        v               v               v
+----------+ +--------+ +------------+ +--------+ +------------+
|diagnostics| |  core  | |build-engine| | deploy | |   watch    |
|Toolchain  | |models  | |GradleRunner| |AdbLocator|WatchEngine|
|Detector   | |        | |            | |Deployer| |FileWatcher |
+-----------+ +--------+ +------------+ +--------+ +------------+
                               |
                               v
+------------------------------------------------------------------+
|               Target Android Project (external)                  |
|   ./gradlew assembleDebug                                        |
|   app/build/outputs/apk/debug/app-debug.apk                     |
+------------------------------------------------------------------+
```

## Project structure

```
KotlForge/
├── core/               Shared models: BuildRequest, BuildResult, KotlForgeConfig
├── diagnostics/        JDK, Android SDK, and Gradle toolchain detection
├── build-engine/       Gradle Wrapper process runner and APK locator
├── deploy/             ADB device detection, WiFi pairing, APK installation
├── watch/              File system watcher, debounce, incremental rebuild loop
├── cli/                Clikt-based CLI: doctor, build, deploy, watch
├── swap-agent/         Android AAR — SwapServer + DexPatcher for lightning mode
├── detekt.yml          Static analysis configuration
├── .github/
│   ├── workflows/      CI, integration (AGP matrix), and release pipelines
│   └── ISSUE_TEMPLATE/ Bug report and feature request templates
└── docs/               Design docs, EPICS, CI guide, instructions
```

## Module overview

| Module | Responsibility |
|---|---|
| `core` | Shared data models: `BuildRequest`, `BuildResult`, `KotlForgeConfig` |
| `diagnostics` | Detects JDK and Android SDK, validates toolchain |
| `build-engine` | Runs the target project's Gradle Wrapper, locates APK/AAB output |
| `deploy` | ADB device detection, WiFi pairing/connect, APK installation |
| `watch` | File system monitoring, debounce, incremental rebuild loop, lightning hot-swap |
| `cli` | Clikt-based CLI: `doctor`, `build`, `deploy`, `watch` subcommands |
| `swap-agent` | Android AAR that receives and applies dex patches at runtime |

## Development

```bash
./gradlew clean check        # compile, run tests, run detekt
./gradlew build              # build all modules
./gradlew detekt             # static analysis only
./gradlew :cli:installDist   # build and install CLI locally
```

## Tech stack

| Layer | Choice |
|---|---|
| Language | Kotlin 2.1 (JVM) |
| Build system | Gradle 8.11 with Kotlin DSL |
| CLI framework | Clikt 4.x |
| Serialization | kotlinx.serialization |
| Logging | kotlin-logging + SLF4J + Logback |
| Testing | JUnit 5 + MockK |
| Static analysis | Detekt |
| CI/CD | GitHub Actions |

## CI/CD

| Pipeline | Trigger | What it does |
|---|---|---|
| `ci.yml` | Every PR and push to `main` | Unit tests, Detekt static analysis, build (parallel jobs) |
| `integration.yml` | PRs touching build-related modules | Builds sample APK, parses `kotlforge-report.json`, gates on success/errors, writes step summary |
| `release.yml` | Tags matching `v*` | Produces versioned distributions |

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) for branching conventions, PR requirements, and code style rules.

## License

MIT — see [LICENSE](LICENSE).
