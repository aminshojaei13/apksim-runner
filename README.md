# apksim Runner

A minimal Android Studio / IntelliJ Platform plugin (Kotlin + Gradle) that integrates the local [`apksim`](https://github.com/aglose/apksim) CLI simulator directly inside Android Studio.

## Features

- **Compact `apksim` Tool Window** (right sidebar):
  - **Device** dropdown populated from `apksim skin list --json` plus built-in device profiles (`phone`, `foldable`, `tablet`, `desktop`, `tv`).
  - **Variant** dropdown that automatically discovers all build variants (flavors × build types, e.g. `bazaarDebug`, `myketRelease`, `freeProdStaging`, or `debug`/`release`) from `build.gradle(.kts)` — remembered per project.
  - **Sync from Gradle** button next to the Variant dropdown to query `./gradlew :<module>:tasks --group=build` for dynamic variants (e.g. from convention plugins or `build-logic`).
  - **Refresh** button to reload the device list and build variants (and optionally inspect registered AVDs via `apksim avd list`).
  - **Build & Run on apksim** button that builds the selected variant (`:<module>:assemble<Variant>`), finds the exact matching APK for that flavor/build type, and launches a new independent `apksim` simulator window — you can run multiple devices/variants simultaneously without stopping already-running simulators.
  - **Stop** button: cancels an active Gradle build, stops the single running simulator directly, or opens a menu (`Stop (N) ▾`) when multiple simulators are open so you can stop one individually or **Stop All**.
  - Live scrollable output/log console showing progress, commands, tagged per-simulator output (`[#1 Galaxy S25] ...`), and errors cleanly.
- **Non-blocking execution**: all Gradle and `apksim` CLI calls run asynchronously off the EDT.
- **Cross-platform executable lookup**: checks your explicit override first, then `PATH`, then well-known install locations including macOS Homebrew (`/opt/homebrew/bin/apksim`, `/usr/local/bin/apksim`), Linux (`~/.local/bin/apksim`, `/usr/local/bin/apksim`, Linuxbrew, Snap), and Windows (`%LOCALAPPDATA%\apksim\...`, Scoop, `Program Files`).
- **Settings panel** (`Settings → Tools → apksim Runner`):
  - Override the `apksim` binary path with a **Test / Detect** button.
  - Optional Gradle task override (leave blank to use the selected build variant).
  - Choose `--window` mode (`auto` passes `--window front` on macOS so the simulator window opens immediately instead of staying in the menu bar).
  - Add optional extra `apksim` launch flags (e.g. `--appearance dark --fresh`).

## Prerequisites

- **Android Studio** 2024.2+ (Ladybug or newer) or compatible IntelliJ IDEA.
- **[apksim](https://github.com/aglose/apksim)** installed locally, e.g. on macOS:
  ```bash
  brew install aglose/apksim/apksim
  ```
- **JDK 21+** (only required to build this plugin from source).

## CLI Commands Used

| Action | Command |
| --- | --- |
| Check version | `apksim --version` |
| List device skins | `apksim skin list --json` |
| List registered AVDs (optional) | `apksim avd list` |
| Launch APK on a skin | `apksim --skin <NAME> [--window front] [extra args] <APP.apk>` |
| Launch APK on a built-in profile | `apksim --device <NAME> [--window front] [extra args] <APP.apk>` |

## Build the Plugin `.zip`

From the repository root:

```bash
./gradlew buildPlugin
```

On Windows:

```powershell
.\gradlew.bat buildPlugin
```

The installable archive is generated under:

```text
build/distributions/apksim-runner-1.2.0.zip
```

To build faster against an existing local Android Studio installation (without downloading the IntelliJ Platform SDK):

```bash
./gradlew -PlocalIdePath="/Applications/Android Studio.app" buildPlugin
```

Run unit tests with:

```bash
./gradlew test
```

## Install in Android Studio (for you and friends)

1. Download or copy `build/distributions/apksim-runner-<version>.zip`.
2. Open Android Studio.
3. Go to **Settings** (macOS: **Android Studio → Settings…**, Windows/Linux: **File → Settings…**) → **Plugins**.
4. Click the **gear icon (⚙️)** at the top of the Plugins panel → **Install Plugin from Disk…**
5. Select `apksim-runner-<version>.zip` and click **OK**.
6. Restart Android Studio if prompted.
7. Open the **apksim** Tool Window from the right sidebar. If `apksim` isn't auto-detected, click the gear icon inside the tool window (or go to **Settings → Tools → apksim Runner**) to set the path manually.
