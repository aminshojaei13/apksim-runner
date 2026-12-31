# apksim Runner

Run Android apps directly on the local [`apksim`](https://github.com/aglose/apksim) simulator from inside Android Studio — with automatic build variant selection (flavors × build types) and support for running **multiple simulators at the same time**.

**[Download latest plugin `.zip`](https://github.com/aminshojaei13/apksim-runner/releases/latest)**

---

## Setup & Usage by OS

> **Requires:** Android Studio 2024.2+ (Ladybug or newer) and `apksim` installed on your machine.

### macOS

1. **Install `apksim`** (Apple Silicon Mac):
   ```bash
   brew install aglose/apksim/apksim
   ```
2. **Download** `apksim-runner-*.zip` from the [latest release](https://github.com/aminshojaei13/apksim-runner/releases/latest).
3. **Install in Android Studio:**
   `Android Studio → Settings… → Plugins → ⚙️ → Install Plugin from Disk…` → select the `.zip` → **OK** → restart if prompted.
4. **Open the `apksim` tool window** from the right sidebar.
   *(macOS auto-detects `/opt/homebrew/bin/apksim` and `/usr/local/bin/apksim` and opens the window directly with `--window front`.)*
5. **Select a Device and Variant**, then click **Build & Run on apksim**.

---

### Windows

1. **Install `apksim`** (see [apksim Windows docs](https://github.com/aglose/apksim/blob/main/docs/windows.md) — `apksim.exe`, `apksim.cmd`, `apksim.bat`, or `apksim.ps1`) and add it to `PATH`, or place it in `%LOCALAPPDATA%\apksim\`.
2. **Download** `apksim-runner-*.zip` from the [latest release](https://github.com/aminshojaei13/apksim-runner/releases/latest).
3. **Install in Android Studio:**
   `File → Settings… → Plugins → ⚙️ → Install Plugin from Disk…` → select the `.zip` → **OK** → restart if prompted.
4. **Open the `apksim` tool window** from the right sidebar.
   - If `apksim` isn't auto-detected, click the **⚙️** icon in the tool window (or `File → Settings → Tools → apksim Runner`), choose the executable path, and click **Test / Detect**.
   - If you use the optional DEX interpreter on Windows, add `--engine art` in **Extra launch arguments**.
5. **Select a Device and Variant**, then click **Build & Run on apksim**.

---

### Linux

1. **Install `apksim`** (see [apksim docs](https://github.com/aglose/apksim)) and make sure it is executable on `PATH` (or in `~/.local/bin/apksim`, `/usr/local/bin/apksim`, `/usr/bin/apksim`, Linuxbrew, or Snap).
2. **Download** `apksim-runner-*.zip` from the [latest release](https://github.com/aminshojaei13/apksim-runner/releases/latest).
3. **Install in Android Studio:**
   `File → Settings… → Plugins → ⚙️ → Install Plugin from Disk…` → select the `.zip` → **OK** → restart if prompted.
4. **Open the `apksim` tool window** from the right sidebar.
   - If `apksim` isn't auto-detected, click **⚙️** in the tool window to set the binary path manually.
5. **Select a Device and Variant**, then click **Build & Run on apksim**.

---

## Quick Tips

- **Flavors & Build Variants:** Variants are detected automatically from `build.gradle` / `build.gradle.kts` and remembered per project. If your project defines dynamic variants via convention plugins or `build-logic`, click the **Sync from Gradle** icon next to the Variant dropdown.
- **Multiple Simulators:** Click **Build & Run on apksim** again on another device or variant to open additional simulators without stopping already-running ones. Each session has tagged logs (`[#1 Galaxy S25] ...`) and can be stopped individually or all at once via the **Stop** button.
- **Settings (`Settings → Tools → apksim Runner`):** Override the `apksim` path, set an optional Gradle task override (leave blank to use the selected variant), change `--window` mode, or add extra flags (e.g. `--appearance dark --fresh`).

## Troubleshooting

- **`apksim not found`:** Set the exact path under **Settings → Tools → apksim Runner** and click **Test / Detect**.
- **Flutter / React Native repos:** Projects with the Gradle wrapper inside `android/` are supported automatically.
- **Build fails with no Java runtime:** If `JAVA_HOME` isn't set in your OS environment, the plugin falls back to Android Studio's bundled JDK automatically.

## Build from Source

Requires **JDK 21+**.

```bash
# macOS / Linux
./gradlew buildPlugin

# Windows
.\gradlew.bat buildPlugin

# Faster local build using an installed Android Studio (skips SDK download)
./gradlew -PlocalIdePath="/Applications/Android Studio.app" buildPlugin

# Run tests
./gradlew test
```

The installable archive is created under `build/distributions/apksim-runner-1.2.0.zip`.

---

Built for [`apksim`](https://github.com/aglose/apksim) · Source: [aminshojaei13/apksim-runner](https://github.com/aminshojaei13/apksim-runner)
