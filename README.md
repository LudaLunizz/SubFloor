# SubFloor

Copyright (C) 2026 LudaLunizz. Licensed under the GNU General Public License v3.0 only (GPL-3.0-only, see LICENSE). It comes with no warranty: SubFloor is a screening aid and its results can be wrong.

Android app that finds hollow tiles and screed by tap sounding. You tap a grid with a steel ball. The phone records each tap and compares it with a solid reference you tap first. It then marks each cell solid, possible, likely hollow, or hold (the taps disagree, so it won't guess).
It is a screening aid only. It cannot measure how deep or how big a void is. Research and the reasoning behind it: `docs/BRIEF.md` (see also "What the research says").

Everything runs on the phone: no network permission, no server. Exports leave the phone only when you save them.

## Build and install
```
./build.sh                                   # runs the DSP tests, then builds dist/SubFloor-<ver>.apk + SHA256SUMS
adb install -r dist/SubFloor-0.3.3.apk       # phone on USB, USB debugging on
```
Bare SDK tools, no Gradle. Release key: `~/.config/subfloor-release/`.

## Use
1. **Setup**: one **area** per room or spot, i.e. one test attempt (name it; New area keeps the others). Add photos of the floor with the grid marks visible. Grid rows/columns/spacing. Check the mic source: `UNPROCESSED` = raw mic (best). `VOICE_RECOGNITION` = the phone filters it.
2. **Calibrate**: press **Start**, wait for "tap now", tap once: the phone listens for that one tap and stops. Press Start again for the next. The guide shows where on the tile: **9 taps per tile**, a 3×3 pattern (middle, four corners, middle of the four edges), in a snake order so the hand never jumps. At least 9 good taps (one tile) on tiles you trust; two or three tiles are a better reference → Lock. **Undo tap** takes back the newest good tap (press again for the one before; the WAV stays on the phone).
3. **Measure**: same Start / tap / Start. After the 9th good tap of a cell it moves on to the next cell by itself, and to the Map when every cell is done. Undo also steps back across cells. Tap a cell on the grid to jump to it; **Redo cell** throws away all its taps.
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
The app opens on the Map once an area has results, so it never starts out listening (footsteps would become taps). It only listens between pressing Start and the next tap (or Stop, or leaving the app).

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
- `test/MakeScene.java <out>` makes the 0.2.0 test scene (3×3, 5 taps per cell: two hollow cells, one half-way, one mixed, one clipped tap). Feed `ref/` on Calibrate (then Lock) and `cells/` on Measure. Its PDF and ZIP are in `../subfloor-samples/` (synthetic, not a real floor).

## What the research says (18 Dec 2026)
- Tap sound separates debonded from bonded tile in the lab, but only with dedicated microphones. Nobody has tested a phone on installed tile, so the first real numbers will come from the rig.
- There is no proven depth or tile-thickness limit. The 20–40 mm figures come from one 1990 patent and were never repeated.
- The patent's decay times are sub-millisecond (sound tile 0.181 ms, defective 0.593 ms, 3.3×). T20 is timed before the 80 Hz high-pass because that filter's own ~2 ms tail hid this. The test now resolves 0.42 vs 1.35 ms. Hum would stretch such short decays, so the decay curve subtracts the pre-roll noise power and stops at the first 1 ms block that sinks into the noise. Very short taps in strong hum (≥ −30 dB, or 100 Hz) fail the SNR gate instead of giving a wrong number.
- The best tile result (arXiv 2605.01068) needed a tap-energy correction: 0.72–0.77 without it, 0.99 with it. SubFloor's four features are ratios and shapes, so they don't depend on how hard you tap. Robust z scoring and "hold" cover the rest.
- Decoupling membranes under tile can sound hollow; the source for this was refuted as worded, so it is a confounder to test, not a fact.

## Rig test (do it blind)
1. Tile on mortar or cement board, with known voids (foam/tape) of a few sizes, plus fully bonded areas and, if you have one, a patch over a membrane.
2. Someone else draws the void map and keeps it hidden. Scan, save the ZIP (results.csv inside), then compare per cell: hits, misses, false alarms on solid tiles, holds.
3. Check doubtful cells with a second method (lift the tile, or knock with a hammer) before you trust any label.

## Status (0.3.3, 19 Dec 2026)
- 0.3.3 = licensed under GPL-3.0; the PDF report line now says "SubFloor © 2026 LudaLunizz. Licensed under GPL-3.0."
- 0.3.2 = the PDF report says "SubFloor © 2026 LudaLunizz. All rights reserved." under its title.
- 0.3.0 = field version, from the first field use: **per-tap Start** (the mic is open only for one tap, so the room has to be quiet for seconds, not minutes), **Undo tap**, **9 taps per tile** (3×3 guide, replaces the "taps per cell" setting of 10), and **one folder per area** with taps, photos, PDF and ZIP together. The PDF is now written by the app itself (`src/android/print/PdfOut.java`, in that package because the print callbacks have package-private constructors) instead of the print dialog; the ZIP no longer goes through a file picker. The report and ZIP are per area (0.2.0 combined all areas). 0.2.0 data migrates by itself (files moved to `<id>/taps`, `<id>/photos`).
- 0.3.1 = review fixes: only one PDF/ZIP save at a time (two in one minute shared a file name), a failed PDF no longer leaves a broken file under the real name, a tap that arrives after Stop / another cell is kept on disk but not counted, "microphone not available" instead of a stuck "wait…", the photo folder survives Android killing the app behind the picker, a new install gets a dated folder.
- Tested on the emulator (Android 16): migration of the 0.2.0 Kitchen (graphs still read the moved WAVs, photo thumbnail), PDF written in-app (8 dark A4 pages), ZIP (`sha256sum -c` passes), Start → exactly one tap → disarm, Undo across cells, auto-advance after the 9th tap. NOT tested: the real mic path (the emulator has no audio): "wait…" → "tap now" and the stop after a real tap.
## Status of 0.2.0 (19 Dec 2026)
- 0.2.0 = evidence version: areas, photos, per-cell graphs + playback, PDF report, ZIP with fingerprints. Fixed on the way: confirm()/alert() never showed (no WebChromeClient), so "Start over" and "New project" did nothing; a project could only be cleared, not kept; cells with < 5 taps showed score 0; the Map crashed with no reference; column names collided past column Z; the export said 0.1.0; WAVs were not synced to disk (the emulator had 0-byte files after a hard stop); the app reopened listening on Measure and saved a start-up blip as a "good tap".
- Tested on the emulator (Android 16): migration from 0.1.2 data, a 3×3 Kitchen with 12 reference + 46 fed taps (C1/B2 hollow → likely, C2 half-way → likely, B3 mixed → hold, clipped tap rejected and counted), photo picker, play buttons (no audio device on the emulator), PDF through the real print dialog (10 dark A4 pages), ZIP (115 files, `sha256sum -c` passes), reopening records nothing.
- Not done: the rig test (brief §5.3). Write its numbers here: hits per cell, AUC, false alarms on solid tiles.
- Left out (brief V2): ML classifier, sweep mode, chain drag, slab/joist/raised-floor modes. Camera inside the app (photos come from the gallery).

## PLA tapper (tapper/)
`python3 tapper/make_tapper.py` writes `tapper/SubFloor-Tapper.stl`: a Ø20 × 150 mm rod with a R10 dome at both ends (the second is a spare tip), ~54 g. Print it lying on its 1.5 mm flat, no supports, 100 % infill (hollow infill adds its own ring to every tap), PLA/PLA+, 0.15–0.2 mm layers. Tap with a dome, let it bounce off. Use the same tapper for the reference and every tile; a steel ball still gives a sharper tap.

## Contributors
- LudaLunizz: maintainer.
- Claude (Claude Code, Anthropic): co-developer. Every change is reviewed, tested and merged by the maintainer.
