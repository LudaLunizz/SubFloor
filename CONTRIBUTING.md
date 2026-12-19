# Contributing

SubFloor is licensed under GPL-3.0-only (see [LICENSE](LICENSE)); by sending a contribution you agree to license it the same way. The repository is private for now, so contributions are by invitation only. This file is the setup and the exact
commands; the [README](README.md) says what SubFloor does.

## Setup

| Path | What it is |
|---|---|
| `src/tech/subfloor/` | Java: `Dsp` (tap features), `Score` (comparison with the reference), `Recorder` (mic), `Main` (WebView + bridge) |
| `src/android/print/PdfOut.java` | writes the PDF report without the print dialog |
| `assets/` | the app UI (`index.html`, `app.js`) and the report |
| `test/` | `DspTest` (run by `build.sh`), `MakeWavs` / `MakeScene` (synthetic taps) |
| `tapper/` | the 3D-printable tapper (`make_tapper.py` → STL) |
| `docs/BRIEF.md` | research and design notes |

To build you need the Android SDK (build-tools 36.1.0, platform android-36) under `~/Android/sdk` and a JDK under `~/Android/jdk`. No Gradle. `build.sh` makes a release key under `~/.config/subfloor-release/` on its first run.

## Before you open a pull request

There is no CI yet. Run this; it runs the DSP tests first and stops if they fail:

```sh
./build.sh
```

## Conventions

- **GitHub Actions are pinned to a full commit SHA** with the version in a
  comment; Dependabot proposes updates.

## Issues and pull requests

Open an issue first for anything beyond a typo, saying what you want and why.
Work on a branch named `<issue number>-short-name`, and start the pull request
description with `Closes #<number>`. Wait for CI to be green; the maintainer
merges with a rebase (linear history).
