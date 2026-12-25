# SubFloor

Copyright (C) 2026 LudaLunizz. Licensed under the GNU General Public License v3.0 only (GPL-3.0-only, see LICENSE). It comes with no warranty: SubFloor is a screening aid and its results can be wrong.

Contact: hello@ludalunizz.com.

Android app that finds hollow spots in floors and walls by tap sounding: tiles and screed, stone and plaster. You tap a grid with a steel ball. The phone records each tap and compares it with a solid reference you tap first. It then marks each cell solid, possible, likely hollow, or hold (the taps disagree, so it won't guess).
It is a screening aid only. It cannot measure how deep or how big a void is. Research and the reasoning behind it: `docs/BRIEF.md` (see also "What the research says").

Everything runs on the phone: no network permission, no server. Exports leave the phone only when you save them.

<picture><source media="(prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/LudaLunizz/SubFloor/main/docs/demo-dark.gif"><source media="(prefers-color-scheme: light)" srcset="https://raw.githubusercontent.com/LudaLunizz/SubFloor/main/docs/demo-light.gif"><img src="https://raw.githubusercontent.com/LudaLunizz/SubFloor/main/docs/demo-dark.gif" width="360" alt="SubFloor on Android, synthetic test taps on a 3 by 3 wall: Setup with the Floor and Wall pictures, Calibrate with 18 reference taps, the map (C1 likely hollow, A2 possible, A3 hold, the rest solid) and the detail of C1 with its numbers next to the reference, spectrum, waveform and decay graphs"></picture>

*Synthetic test taps on the emulator, not a real wall.*

## Install
1. On your Android phone (8.0 or newer), download `SubFloor-0.4.0.apk` from the [latest release](https://github.com/LudaLunizz/SubFloor/releases/latest).
2. Open it. Android asks once to allow installs from your browser or Files app: allow it, then tap Install.
3. Optional check: the file's SHA-256 should match `SHA256SUMS` on the same release page.

SubFloor is not on the Play Store. Uninstalling it deletes its saved areas and evidence, so save your exports first.

## Build from source
```
./build.sh                                   # runs the DSP tests, then builds dist/SubFloor-<ver>.apk + SHA256SUMS
adb install -r dist/SubFloor-0.4.0.apk       # phone on USB, USB debugging on
```
Bare SDK tools, no Gradle. Release key: `~/.config/subfloor-release/`.

## Use
1. **Setup**: one **area** per floor or wall, i.e. one test attempt (name it; New area keeps the others). Pick **Floor** or **Wall** with the two pictures: the help and the report wording follow it, the sound analysis is the same. Add photos with the grid marks visible. Grid rows/columns/spacing. Check the mic source: `UNPROCESSED` = raw mic (best). `VOICE_RECOGNITION` = the phone filters it.
2. **Calibrate**: press **Start**, wait for "tap now", tap once: the phone listens for that one tap and stops. Press Start again for the next. The guide shows where on the tile: **9 taps per tile**, a 3×3 pattern (middle, four corners, middle of the four edges), in a snake order so the hand never jumps. At least 9 good taps (one tile) on tiles you trust; two or three tiles are a better reference → Lock. **Undo tap** takes back the newest good tap (press again for the one before; the WAV stays on the phone).
3. **Measure**: same Start / tap / Start. After the 9th good tap of a cell it moves on to the next cell by itself, and to the Map when every cell is done. Undo also steps back across cells. Tap a cell on the grid to jump to it; **Redo cell** throws away all its taps (it asks first).
4. **Map**: colours + score (0 = like the reference). Tap a cell: plain-language summary, its numbers next to the reference, spectrum, waveform and decay graphs, and ▶ buttons that play a typical reference tap and a typical tap of that cell.
5. **Evidence** (Map screen), for the open area. Both files are written straight into the area's folder, no dialogs:
   - **PDF report**: summary, how the test works and its limits, photos, map, a scatter of every tap, a block with graphs per marked point (two per page), and the SHA-256 of every WAV used.
   - **Save everything (ZIP)**: the same report as `report.html` (with audio players), `results.csv`, `project.json`, every WAV (also rejected and discarded ones), the photo originals (with their EXIF date) and `SHA256SUMS.txt`. Check on a PC: `sha256sum -c SHA256SUMS.txt`.

Everything of one area sits in one folder, `Android/data/tech.subfloor/files/<yyyy-mm-dd-hh-mm>-<area name>/` (the name is fixed when the first file is made; renaming the area later keeps the folder):
```
taps/ref/ , taps/A1/ , taps/B1/ …   one 32-bit float WAV per tap (synced to disk), file name = ms since 1970; rejected ones end in -rejected
photos/                              the photo originals
report-<time>.pdf , evidence-<time>.zip
```
Android deletes this folder when SubFloor is uninstalled (`adb install -r` keeps it). Copy the PDF and ZIP to a computer.

The app opens on the Map once an area has results, so it never starts out listening (footsteps would become taps). It only listens between pressing Start and the next tap (or Stop, or leaving the app).

## Walls
Tap sounding finds the same thing on a wall as on a floor: a layer that has come loose from what is behind it. On a wall that means hollow plaster or render, loose or detached stones and stone facing, and tiles that have come away. A cavity deep inside a thick stone wall is out of reach: no depth limit is proven, and old tests suggest a tap only reaches the first few cm.
- Tap the reference on the same wall, on stones like the ones you test (two or three of them). Stones differ more than tiles, so a mixed reference makes the app more careful: it marks less, not more.
- Keep the 9 taps on the stone, off the mortar joints. A1 is the top-left corner as you face the wall.
- Hollow by design, not a defect: plasterboard on adhesive dabs or battens, stud walls, flues, pipes and sockets.

## How it decides
Per tap (`src/tech/subfloor/Dsp.java`): 80 Hz high-pass, onset, SNR from the 50 ms before the tap, 16k FFT, then:
- low-band share `E(80–800)/E(80–7000)`
- peak frequency
- spectral centroid
- Schroeder decay time over 20 dB

A tap is rejected when it is clipped, peaks below −40 dBFS, has SNR < 20 dB, or has no clean decay. The first 0.5 s after the mic starts never counts (start-up pop).
Per cell (`Score.java`): the median of the taps is compared with the reference median, scaled by the reference spread (robust z). Hollow means lower, more low-band energy, and longer ring.
- score ≥ 2: possible
- score ≥ 4: likely
- fewer than 70 % of the taps agree, or fewer than 5 taps: hold

The weights and cut-offs are first guesses (`shortcut` comment in Score.java). Tune them on rig data.

## Tests
- `test/DspTest.java` (runs in build.sh): decaying sine → f within 1 %, T20 within 5 %; sub-ms decays 0.181 vs 0.593 ms keep their 3.3× ratio, also under 30/50 Hz hum at −40 dB (16 phase cases: 2.57–3.67×); 30 Hz hum does not stretch T20; white noise is flat; clipped and noisy taps are rejected; synthetic solid → solid, hollow → likely, half/half → hold.
- Report curves: the decay curve starts at 0 dB, only falls, and reaches −10 dB at 1.15 τ; the waveform is scaled to 1 and quiet before the tap; a blip in digital silence is rejected; cells with < 5 taps or no reference give hold but still show their medians.
- `test/MakeWavs.java` makes 32 synthetic taps to check the UI on the emulator:
  `adb shell am start -n tech.subfloor/.Main --es feed <folder> [--ez once true]`
  This plays the WAVs from `files/<folder>` into Calibrate/Measure once it is armed. Without `once` it keeps listening after a tap; with `once` it stops after every tap like a real one, so each tap needs its own press of Start (`adb shell input tap`). Let the app create the folder first, then `adb push`.
- `test/MakeScene.java <out>` makes the test scene (3×3, 9 taps per cell: two hollow cells, one half-way, one mixed, one clipped tap). Feed `ref/` on Calibrate (then Lock) and `cells/` on Measure. Its PDF and ZIP are in `../subfloor-samples/` (synthetic, not a real floor).
- `test/MakeScene.java <out> wall` makes a stone wall scene: a reference from two kinds of solid stone (18 taps), then two kinds of solid stone, render that has come away, a loose stone (one clipped tap first) and a mixed cell. Expected map: render likely, loose stone possible, mixed hold, every solid stone solid. DspTest checks the same on the PC: a two-stone reference keeps both stones solid and a hollow spot likely.

## What the research says (18 Dec 2026)
- Tap sound separates debonded from bonded tile in the lab, but only with dedicated microphones. Nobody has tested a phone on installed tile, so the first real numbers will come from the rig.
- There is no proven depth or tile-thickness limit. The 20–40 mm figures come from one 1990 patent and were never repeated.
- The patent's decay times are sub-millisecond (sound tile 0.181 ms, defective 0.593 ms, 3.3×). T20 is timed before the 80 Hz high-pass because that filter's own ~2 ms tail hid this. The test now resolves 0.42 vs 1.35 ms. Hum would stretch such short decays, so the decay curve subtracts the pre-roll noise power and stops at the first 1 ms block that sinks into the noise. Very short taps in strong hum (≥ −30 dB, or 100 Hz) fail the SNR gate instead of giving a wrong number.
- The best tile result (arXiv 2605.01068) needed a tap-energy correction: 0.72–0.77 without it, 0.99 with it. SubFloor's four features are ratios and shapes, so they don't depend on how hard you tap. Robust z scoring and "hold" cover the rest.
- Decoupling membranes under tile can sound hollow; the source for this was refuted as worded, so it is a confounder to test, not a fact.
- Walls: the four features come from a 2026 smartphone tap study on retaining walls (Yamamoto & Furuki, Jxiv preprint, DOI 10.51094/jxiv.5317). A 2017 study on wall tiles tied hollow spots to sound energy at 200–800 Hz (Chiang & Guo), inside the band of the low-band share. Neither tested SubFloor: the first wall numbers will come from a rig or a real wall, as for floors.

## Rig test (do it blind)
1. Tile on mortar or cement board, with known voids (foam/tape) of a few sizes, plus fully bonded areas and, if you have one, a patch over a membrane.
2. Someone else draws the void map and keeps it hidden. Scan, save the ZIP (results.csv inside), then compare per cell: hits, misses, false alarms on solid tiles, holds.
3. Check doubtful cells with a second method (lift the tile, or knock with a hammer) before you trust any label.

## Status (0.4.0, 23 Dec 2026)
[Older releases](https://github.com/LudaLunizz/SubFloor/releases)
- 0.4.0 = walls: every area is a **Floor** or a **Wall**, picked with two pictures on Setup; the help text covers both and the report follows the area (title, method, limits). The sound analysis and the scores are the same. Areas from 0.3.x stay floors, and their reports read word for word as before. Wall scene for the emulator test (`MakeScene <out> wall`).
- Tested on the emulator (Android 16): the 0.3.4 → 0.4.0 upgrade keeps a measured floor area (Floor picked; its PDF text is the same as 0.3.4 apart from the version and time). A wall area from the wall scene, one Start per tap: the map came out as planned, PDF 7 dark A4 pages with the wall wording, ZIP 103 files all SHA-256 OK (100 WAVs with the rejected one, `"surface": "wall"` in project.json). Switching a tapped area asks first: Cancel keeps it, OK switches. DSP tests pass, with 3 new wall checks. NOT tested: a real wall, a real phone.
- Not done: the rig test (brief §5.3) and a real wall. Write their numbers here: hits per cell, AUC, false alarms on solid tiles or stones.
- Left out (brief V2): ML classifier, sweep mode, chain drag, slab/joist/raised-floor modes. Camera inside the app (photos come from the gallery).

## PLA tapper (tapper/)
`python3 tapper/make_tapper.py` writes `tapper/SubFloor-Tapper.stl`: a Ø20 × 150 mm rod with a R10 dome at both ends (the second is a spare tip), ~54 g. Print it lying on its 1.5 mm flat, no supports, 100 % infill (hollow infill adds its own ring to every tap), PLA/PLA+, 0.15–0.2 mm layers. Tap with a dome, let it bounce off. Use the same tapper for the reference and every tile; a steel ball still gives a sharper tap.

## Contributors
- LudaLunizz: maintainer.
- Claude (Claude Code, Anthropic): co-developer. Every change is reviewed, tested and merged by the maintainer.
