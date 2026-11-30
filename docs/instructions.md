# How to Build an Android APK Using KotlForge

## Prerequisites

| Tool | Version | Install |
|---|---|---|
| JDK | 17 or 21 | `brew install --cask sapmachine-jdk17` |
| Android SDK | any recent | `brew install android-commandlinetools` |
| Android project | any | must have a `gradlew` file at its root |

> JDK 25 is not supported — it breaks Gradle 8.x. Use JDK 17 or 21.

---

## Step 1 — Set up Android SDK

```bash
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
sdkmanager --licenses
sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0"
```

---

## Step 2 — Clone and build KotlForge

```bash
git clone https://github.com/2025sl93046/KotlForge
cd KotlForge
JAVA_HOME=$(/usr/libexec/java_home -v 17) ./gradlew :cli:installDist
```

This produces the CLI binary at `cli/build/install/kotlforge/bin/kotlforge`.

---

## Step 3 — Build your Android project

```bash
JAVA_HOME=$(/usr/libexec/java_home -v 17) \
ANDROID_HOME=/opt/homebrew/share/android-commandlinetools \
./cli/build/install/kotlforge/bin/kotlforge build --project /path/to/your/android-project
```

Replace `/path/to/your/android-project` with the root of your Android project (the directory that contains `gradlew`).

### Options

| Flag | Default | Description |
|---|---|---|
| `--project` / `-p` | `.` | Path to the Android project root |
| `--variant` / `-v` | `debug` | Build variant (`debug` or `release`) |

### Example — build release variant

```bash
JAVA_HOME=$(/usr/libexec/java_home -v 17) \
ANDROID_HOME=/opt/homebrew/share/android-commandlinetools \
./cli/build/install/kotlforge/bin/kotlforge build --project /path/to/your/android-project --variant release
```

---

## Step 4 — Find your APK

On success KotlForge prints the APK path:

```
Build successful
APK: /path/to/your/android-project/app/build/outputs/apk/debug/app-debug.apk
```

---

## Optional — project-level config

Drop a `kotlforge.json` file in your Android project root to set defaults:

```json
{
  "defaultVariant": "release",
  "defaultTasks": ["assembleRelease", "lint"]
}
```

KotlForge will pick these up automatically. Command-line flags always override the config file.

> KotlForge never modifies your Android project — no `local.properties`, no extra files.

---

## Lightning Hot-Swap Mode

Lightning mode hot-swaps bytecode into a running app **without reinstalling**. It still requires a cold start to see changes, but skips the slow reinstall + Play Protect prompt step entirely.

### What lightning mode saves
| Step | Standard | Lightning |
|---|---|---|
| Build | yes | yes |
| Reinstall APK | yes (10–30s + phone prompt) | **no** |
| Cold start | yes | yes |

### What changes are supported
- **Method body changes** — composable logic, function bodies, lambdas
- **Not supported without reinstall** — new classes, new fields, asset files (`plants.json`), top-level `val` constants

### How it works

1. KotlForge injects a `SwapAgent` AAR into the app's `build.gradle.kts` before the first build
2. The agent starts a `ServerSocket` on port 7777 via a `ContentProvider` that auto-runs before `Application.onCreate()`
3. After each build, KotlForge runs `adb forward tcp:7777 tcp:7777` and pushes updated dex files over the socket
4. The agent prepends new dex into `BaseDexClassLoader.dexElements` via reflection
5. KotlForge restarts just the Activity (`am start --activity-clear-top`) — the process stays alive with the patched classloader

### Run the watch loop

```bash
JAVA_HOME=$(/usr/libexec/java_home -v 17) \
/path/to/KotlForge/cli/build/install/kotlforge/bin/kotlforge watch \
  --project /path/to/sunflower \
  --auto-deploy \
  --lightning
```

Edit any `.kt` file under `app/src/` and save. KotlForge will build, push dex, and restart the activity — no reinstall.

---

## Manual hot-swap via raw ADB (how we verified it works)

This is the low-level flow KotlForge automates. Useful for debugging or reproducing without the watch loop.

### Prerequisites

- App already installed with SwapAgent included (built once with `--lightning` flag, or with `mavenLocal()` and the swap-agent dependency added manually)
- App running on device

### Step 1 — Open the ADB port tunnel

```bash
adb forward tcp:7777 tcp:7777
```

This maps `localhost:7777` on your Mac to port 7777 inside the device, where SwapAgent is listening.

### Step 2 — Build the APK to get fresh dex

```bash
cd /path/to/sunflower
JAVA_HOME=$(/usr/libexec/java_home -v 17) ./gradlew assembleDebug
```

### Step 3 — Push dex over the socket

Save this as `push_dex.py` and run it:

```python
import socket, struct, os, glob

dex_dir = "app/build/intermediates/dex/debug/mergeProjectDexDebug"
dex_files = glob.glob(f"{dex_dir}/**/*.dex", recursive=True)

entries = []
for path in dex_files:
    name = os.path.basename(os.path.dirname(path)) + "_classes"
    data = open(path, "rb").read()
    entries.append((name.encode("utf-8"), data))

print(f"Pushing {len(entries)} dex file(s)...")

with socket.create_connection(("localhost", 7777), timeout=15) as s:
    s.sendall(struct.pack(">I", len(entries)))
    for name_bytes, dex_bytes in entries:
        s.sendall(struct.pack(">H", len(name_bytes)))
        s.sendall(name_bytes)
        s.sendall(struct.pack(">I", len(dex_bytes)))
        s.sendall(dex_bytes)
    response = s.recv(1)
    print("Response:", "SUCCESS" if response == b'\x00' else "STRUCTURAL CHANGE — full reinstall needed")
```

```bash
python3 push_dex.py
```

Expected output: `Response: SUCCESS`

### Step 4 — Restart the Activity (not the process)

Find the launcher activity name:

```bash
adb shell pm dump <package-name> | grep "android.intent.action.MAIN" -A2
```

Then restart it without killing the process:

```bash
adb shell am start -n <package>/<activity> --activity-clear-top
```

For Sunflower specifically:

```bash
adb shell am start -n com.google.samples.apps.sunflower/.GardenActivity --activity-clear-top
```

The app reloads with the new bytecode. No reinstall, no process kill, app state is preserved.

### Verify in logcat

```bash
adb logcat -s "KotlForge/DexPatcher"
```

Expected:
```
D KotlForge/DexPatcher: Patched 1 dex element(s) into classloader
```

---

## Quick test with Google Sunflower

```bash
git clone https://github.com/android/sunflower /tmp/sunflower

JAVA_HOME=$(/usr/libexec/java_home -v 17) \
ANDROID_HOME=/opt/homebrew/share/android-commandlinetools \
./cli/build/install/kotlforge/bin/kotlforge build --project /tmp/sunflower
```

Expected output:

```
Building debug variant at: /tmp/sunflower
Build successful
APK: /tmp/sunflower/app/build/outputs/apk/debug/app-debug.apk
```

---

## Troubleshooting

| Error | Cause | Fix |
|---|---|---|
| `SDK location not found` | `ANDROID_HOME` not set | Set `ANDROID_HOME` before running |
| `25.0.5.0.3` in error | JDK 25 detected | Set `JAVA_HOME` to JDK 17 or 21 |
| `Gradle wrapper not found` | Not an Android project root | Point `--project` at the directory containing `gradlew` |
| `Build failed (exit 1)` | Gradle build error | Check the output printed above the error line |
