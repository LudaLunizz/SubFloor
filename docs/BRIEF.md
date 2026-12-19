# Sub-floor acoustic cavity detection: research brief and build plan

Working title: **SubFloor Acoustic Mapper (SFAM)**  
Audience: the next agent picking this up. Read sections 0-3 first, then 6-8.  
Status: research complete enough to start; nothing built yet.  
Date: 2026-12-18.

---

## 0. TL;DR for the next agent

Build an **installable PWA** that turns a phone into a floor-void screener:

1. The operator taps the floor on a grid with a small hammer / steel ball, holding the phone nearby.
2. The app records each tap, extracts spectral and decay features **on the phone**, compares them to a "solid reference" area tapped at the start, and paints a confidence heat map of suspected hollow spots.
3. Every measurement calculation runs on-device (Web Audio + AudioWorklet + a Web Worker FFT). There is **no server and no cloud inference**. The dev machine is only used to build the bundle, and optionally (not required) to train a tiny classifier.

MVP = tap excitation + robust features + rule-based scoring + map export.  
V2 = small on-device ML classifier, sweep/exponential-sine transfer-function mode, chain-drag screening.  
Do not skip the **lab rig with known foam inserts** (section 9) before claiming any accuracy.

The single most important lesson from the literature: **tap force and operator technique dominate the measurement** (operator variance was 24-34 % of feature variance in a 2026 smartphone sounding study). Normalise, repeat, aggregate, and abstain when uncertain.

---

## 1. Problem and scope

### 1.1 What the user means by "cavity below a floor"

Any air gap under a walking surface:

| Case | Typical assembly | What the gap is |
|---|---|---|
| A. Bond failure under finish | ceramic tile / stone / screed / self-levelling compound on mortar | debonded layer with air behind it |
| B. Slab-on-grade over soil | concrete slab cast on subgrade | soil settlement, erosion, washout, sinkhole precursor |
| C. Suspended slab over a space | slab / beam-and-block floor | genuine structural void or delamination |
| D. Raised access floor | panels on pedestals | hollow by design; per-panel baseline needed |

Case A and B are the main targets. Case D must not be classified as a defect: calibrate per panel type.
Timber joist bays also ring "hollow" but are not defects: treat joists as a periodic baseline, ask the operator to mark joist direction/spacing, and suppress the periodic response spatially.

### 1.2 What sound can and cannot tell you

Can do:

- Detect that a layer is separated from what is below it (air gap = huge acoustic-impedance contrast).
- Map the lateral extent of the separation on a grid.
- Rank relative severity (hollow vs solid, shallow vs deep delamination) from the resonance shift and ring-down.
- In the impact-echo thickness mode, estimate the depth of a reflector **inside the slab** from `d = c_p / (2 f)` when the wave speed is known.

Cannot do (be explicit in the UI and final notes):

- Measure the depth or volume of a soil cavity below the slab bottom. The acoustic wave reflects at the slab-air interface; nothing below that is resolvable with this method.
- Distinguish a dry void from a water-filled one reliably (wet voids only change damping; unproven).
- Replace GPR / ultrasonic pulse-echo / coring for structural decisions. This is a **screening** tool.

### 1.3 Constraints from the user

- Prefer **no heavy computation on the main computer**; do all app calculations on the phone.
- Deliver a **project folder** and a `.md` brief (this file) for another agent.
- The repository rule: everything built here must be an installer/package (section 10).

---

## 2. Prior art: what exists and what to copy

### 2.1 Impact-echo (IE) and ASTM C1383

Stress waves from a short impact reflect between surfaces and flaws; the FFT shows resonance peaks.
Core formula: `d = C / (2 f)` (depth of reflector or thickness, C = P-wave speed, f = dominant frequency).
Plate factor: `f_T = β · c_p / (2 T)` with `β ≈ 0.96` for plate-like members.

Key behaviour (FHWA impact-echo pages; impact-echo.com):

- A **deep** delamination produces a frequency **higher** than the intact thickness mode.
- A **shallow, wide** delamination produces a **lower** flexural frequency (thin-plate mode).
- Steel balls of increasing diameter lower the excitation frequency; ball size must match the expected resonance.
- Wave speed must be measured (ASTM C1383 Procedure A, two transducers at a known spacing) or inferred from a known thickness.

Copy: frequency-domain interpretation, grid surveys, contour maps, ball-size selection.
Avoid: treating `d = c/(2f)` as a cavity-depth measurement below the slab.

Sources: ASTM C1383-15(2022); FHWA InfoTechnology "Impact Echo" pages for pavements and tunnels; impact-echo.com/technology; Sansalone & Streett, *Impact-Echo* (1997).

### 2.2 Hammer sounding / chain drag and ASTM D4580

The oldest method: tap or drag a chain and listen for the hollow sound.
ASTM D4580/D4580M-12 is the standard practice for measuring delaminations in concrete bridge decks by sounding.
FHWA: shallow delamination flexural oscillation is about **1-3 kHz**, inside the audible band, and sounds hollow; intact plate thickness modes ring higher and cleaner.

Copy: the operator already knows this task; the app is an objective ear, not a new workflow.
Use chain drag as a rapid pre-screen if you build V2.

### 2.3 Tile / screed tap studies (closest to case A)

- Chiang & Guo (2017): cavity in wall tiles correlates with energy in **200-800 Hz**; recommend at least 5 taps per spot.
- AID-Stick (Meas. Sci. Technol. 2024): on-device tiny ML with spectrogram / MFCC / mel-filterbank energy. **97 % validation, 81.25 % real-world** - a good warning about the lab-field gap.
- Panyavaraporn & Horkaew (2024): DWT + MFCC with SVM/kNN/NB/logistic regression, 93.67 % on lab tiles.
- Dual-branch CNN (Buildings 2026): MFCC + CWT, 98.5 % lab, 91.5 % field, 82 % at 75 dB of speech noise.
- "Understanding of tile hollow sound" (JSV 2026): FEM-BEM simulation; consistent tapping force is critical; the main peak shifts to **lower** frequency as the hollow gets larger.
- Air-coupled IE on ceramic tiles (Technical Acoustics 2024, CN): debonding raises signal energy, slows decay, shifts the main band down and splits it into global/local vibration bands; frequency-domain area grows linearly with debond ratio.
- Spatula sliding test (J. Asian Concrete Federation): FFT bands 1-2 kHz and 4-5 kHz give up to 16 dB difference; only 5 dB from a drone.

Copy: MFCC + spectral features, force consistency, multi-tap aggregation, per-surface calibration, tiny on-device models. Expect field accuracy well below lab accuracy.

### 2.4 Smartphone impact sounding (the most directly reusable work)

Yamamoto & Furuki (Jxiv preprint 2026, DOI 10.51094/jxiv.5317), using the iOS app DAOOON:

- Per-strike 48 kHz / 32-bit WAV + CSV log of spectral centroid and location.
- Feature set worth copying: **`R_LF = E(80-800 Hz) / E(80-7000 Hz)`**, **`T20` decay time**, **spectral centroid `f_c`**, **peak frequency `f_peak`**.
- REML variance components: **operator contributes 24-34 %** of variance depending on feature.
- Multi-hit aggregation reduces jitter but does not remove operator disagreement.
- **Abstention ("hold")** with 30-hit aggregation gives a risk-coverage trade-off: cross-operator label disagreement fell from 20.9/70 to 4.1/70 blocks while coverage fell from 100 % to 67 %.

Copy: quality gate, multi-hit aggregation, abstention, these four features, and the honest reporting style.
Also: Alsulami (2026) used smartphone hammer sounding with 5 s samples, geotagged, and a deep model for defect presence + depth + a spatial map. Good product shape, weaker evidence.

### 2.5 Sub-slab voids in practice

- FPrimeC case study: hammer sounding first, GPR to confirm/extend, then **11 boreholes**; found voids **10-275 mm** deep. This is the realistic workflow.
- INCE paper (Colin Gordon, 2012): voids under slabs-on-ground make the floor behave like a suspended floor; mobility spectra show resonances and footfall vibration rises by ~an order of magnitude. Useful for an "is this structurally significant" metric.
- NZSEE 2026: practical guidelines for GPR surveying of the slab-fill interface after the Canterbury earthquakes.
- Continuous vibro-acoustic sub-slab detection (Construction and Building Materials 2026): rolling impactor + segmentation + multi-domain features + void classification. This is the chain-drag V2 direction.

Copy: always pair the acoustic map with a confirmation path (GPR / borehole), and report void extent, not just presence.

### 2.6 Air-coupled IE and microphone arrays

- Scherr (Structural Concrete 2021): solenoid impacts + air-coupled microphone arrays, 300 hits/m², automated threshold, bridge map.
- Sensors 2023 (23:6018): air-coupled IE for voids; **void width matters more than depth**; effective for depth < 0.4 m and width > 0.3 m.

Copy: air-coupled microphones are sufficient for shallow targets; expect to miss small or deep voids.

### 2.7 Comparison methods (cite in the report, not implement)

| Method | Strength | Weakness |
|---|---|---|
| GPR | fast, large area, sees slab-fill interface | needs expertise; rebar clutter; wet clay limits depth |
| Ultrasonic pulse echo | defects inside concrete | coupling, thickness limits |
| Shearography + sonic excitation | full-field, quantitative | laser, lab-like |
| Infrared thermography | fast, non-contact | needs thermal contrast, surface conditions |
| Coring / borehole | ground truth | destructive, point samples |

---

## 3. Physics, formulas, expected numbers

### 3.1 Reflection and resonance

An air gap has acoustic impedance far below concrete/soil, so stress waves reflect almost completely:

```
d = c_p / (2 f)          impact-echo depth/thickness relation
f_T = beta * c_p / (2 T)  thickness mode, beta ~ 0.96 for plates (T = thickness)
```

Typical P-wave speed in concrete: 3500-4500 m/s; in mortar/screed: 2500-3500 m/s.
Thickness-mode examples with `c_p = 4000 m/s`:

| Slab thickness T | f_T |
|---|---|
| 80 mm | 25.0 kHz |
| 100 mm | 20.0 kHz |
| 150 mm | 13.3 kHz |
| 200 mm | 10.0 kHz |
| 250 mm | 8.0 kHz |
| 300 mm | 6.7 kHz |

Phones and consumer mics often roll off above ~16-20 kHz, so thin slabs are at the edge; 150-300 mm slabs sit comfortably in range.

### 3.2 Flexural (thin-plate) mode over a void

For a clamped circular plate of radius `a`, thickness `h`, fundamental:

```
f01 = 0.4694 * (h / a^2) * sqrt( E / (rho * (1 - nu^2)) )
```

Order-of-magnitude examples (E = 30 GPa, rho = 2400 kg/m3, nu = 0.2 for concrete; E = 50 GPa for a tile):

| Case | h | a | f01 |
|---|---|---|---|
| Tile over void | 10 mm | 150 mm | ~970 Hz |
| Slab over void | 100 mm | 150 mm | ~7.5 kHz |
| Slab over void | 100 mm | 250 mm | ~2.7 kHz |
| Slab over void | 100 mm | 500 mm | ~680 Hz |
| Slab over void | 200 mm | 250 mm | ~5.4 kHz |

Two takeaways: **larger void -> lower frequency** (matches Sensors 2023), and thinner/deeper setups push energy into the phone's usable band. These are estimates: real boundary conditions are between clamped and free and material values are unknown.

### 3.3 Damping and ring-down

A void decouples the vibrating plate from the substrate, so damping usually drops and the ring-down gets longer:

```
Q = f / bandwidth        log decrement delta = ln(A1/A2) per period        T20 from Schroeder backward integration
```

Use band-limited T20 rather than a single decay constant: solid floors are broadband and damp quickly; voids ring in a narrow band.

### 3.4 Known unknowns that the app must handle

- Wave speed changes with age, moisture, aggregate, reinforcement; calibrate or estimate.
- Void boundary conditions, depth and filling are unknown; only relative features are trustworthy.
- Coupling of the phone mic to the floor is uncontrolled; keep geometry constant and normalise.
- Background noise (HVAC, footsteps, speech) overlaps the signal band; quality-gate every hit.

---

## 4. Recommended measurement methods

### Method A - tap / impact (primary, MVP)

Impulse from a small steel ball or hammer; phone mic 10-20 cm away, same distance and orientation for every hit.
Broadband excitation, simple, no extra hardware. Weakness: force varies, so aggregate many hits.

- Impactor: steel ball 8-10 mm diameter or small nylon-tipped hammer (the Chinese tile study suggests ~9 mm steel ball radius and ~1 m/s impact for air-coupled tile tests; tune on the rig).
- Hits per point: 5 minimum, 10 default, 30 for "high confidence" (following the Jxiv study).
- Use the **median** spectrum across hits and a repeatability gate.

### Method B - sweep / transfer function (secondary, V2)

Small puck speaker (or solenoid tapper) on the floor; play an exponential sine sweep (ESS); record; deconvolve to impulse response; take `H1 = S_xy / S_xx`; analyse mode shape/damping.

```
IR = IFFT( FFT(y) * conj(FFT(x)) / (|FFT(x)|^2 + eps) )      # regularised inverse
Farina inverse filter: |X_inv| = 1/|X|, phase = -phase(X)
```

Why: repeatable excitation, much better SNR, and T20 becomes reliable. Why not first: speaker-floor coupling is uncontrolled, phone speakers roll off below ~300-500 Hz, and it adds hardware and complexity. Keep it behind a feature flag.

### Method C - chain drag / rolling impact (screening, V2)

Drag a chain or roll a small wheel while recording; compute sliding-window band ratios; flag changes. Fast, operator-friendly, but no repeatability per point. See the 2026 continuous vibro-acoustic paper.

Recommendation: **A now, B next, C later.** Do not attempt B before A works on the rig.

---

## 5. Hardware and test rig

### 5.1 Bill of materials

| Item | Why | Notes |
|---|---|---|
| Android phone | mic access is flexible, 48 kHz | test 2-3 models; avoid iOS first if you need raw access |
| iPhone (later) | market size | getUserMedia works on iOS 14.3+, but may resample/process |
| Steel ball 8-10 mm + handle | repeatable tap | or small hammer, coin, rubber mallet |
| Small Bluetooth/USB speaker | sweep mode only | must reach ~200 Hz |
| Chalk / painter's tape / laser measure | grid | 25-50 cm spacing |
| Earplugs | tapping all day | |
| Optional USB mic / contact mic | better SNR | test whether it improves field accuracy enough to justify |

### 5.2 Phone audio constraints to verify on real devices

`getUserMedia({ audio: { echoCancellation: false, noiseSuppression: false, autoGainControl: false, channelCount: 1 } })`
then check `sampleRate`, actual track settings, low-frequency roll-off (play a 100 Hz tone and measure), and clipping. Many phone mics are usable from ~100 Hz to ~10-16 kHz; the low end is where most cavity information lives, so measure it, do not assume it.

### 5.3 Lab test rig (build this first)

Three panels with known targets:

1. **Tile panel**: 30 x 30 cm tiles on 10 mm cement board, thinset with deliberate gaps (foam cut-outs of 5, 10, 15 cm diameter), one fully bonded control.
2. **Slab panel**: 60 x 60 x 10 cm concrete paver (or cement board stack) over sand with EPS foam inserts: 10, 20, 30 cm squares at flush, 2 cm and 5 cm depth.
3. **Joist panel**: plywood over 40 cm joists - to teach the classifier what a normal hollow bay looks like.

Label every insert on a map (JSON), photograph it, and never move inserts during a session. This is the ground truth; the whole project depends on it.

---

## 6. Signal-processing pipeline (all on-device)

### 6.1 Capture

- `AudioContext({ sampleRate: 48000, latencyHint: 'interactive' })` (browser may resample; record the actual rate).
- `AudioWorkletNode` ring buffer, mono, 32-bit float. Do not use MediaRecorder for analysis.
- Keep a 0.5 s pre-roll; auto-trigger on energy; save 1 s per hit.
- Detect clipping (|x| > 0.98) and reject.

### 6.2 Pre-processing

1. Remove DC.
2. High-pass at 60-80 Hz (2nd-order Butterworth).
3. Optional mains notch at 50/60 Hz.
4. Trim to 0.5-1.0 s; apply Hann window for FFT.
5. Estimate noise floor from the pre-trigger segment.

### 6.3 Features (per hit)

Frequency domain (FFT 8192 or 16384 -> 5.9 / 2.9 Hz resolution at 48 kHz):

- `f_peak`: highest-prominence peak in 80-7000 Hz.
- `f_centroid` spectral centroid.
- `R_LF = E(80-800) / E(80-7000)`; also `R_mid = E(800-2500)`, `R_high = E(2500-7000)` normalised.
- Spectral spread, flatness, rolloff (85 %), peak prominence and bandwidth.
- Harmonic/partial peak list (top 5 peaks with amplitude and Q).

Time/decay domain:

- Broadband and per-band T20 (Schroeder), log decrement, envelope kurtosis, crest factor.
- Ring time to -20 dB, energy in the first 20 ms vs total.

Cepstral / perceptual (for ML):

- 64-band log-mel spectrogram, 13 MFCC + delta, 1-level DWT detail coefficients.
- Mel scale: `m = 2595 * log10(1 + f/700)`.

Force normalisation (critical):

- Normalise each hit by broadband energy, and/or divide by a reference average tap spectrum measured on the solid reference; the deconvolution in sweep mode removes this entirely.
- Quality gate: SNR >= 20 dB, no clipping, decay within expected range, and pairwise feature CV across hits < 20 %; otherwise ask for more taps.

### 6.4 Aggregation and decision

```
per cell:
  hits -> gate -> median feature vector -> robust z-score against solid reference (median/MAD)
  repeatability = MAD across hits
  score = w1*|z(R_LF)| + w2*|z(f_peak)| + w3*z(T20) + w4*peak_prominence ...
  if repeatability high -> "hold" (abstain)
  else label = solid | possible | likely, with confidence from score
```

Reference calibration is mandatory per session: tap 5-10 points on an area known (or assumed) solid, and optionally one known hollow spot to anchor the defect end. Show the reference histogram to the user.

### 6.5 Optional on-device classifier (V2)

- Input features above, standardised; model = logistic regression or tiny 1D CNN / gradient boosting (< 1 MB).
- Train on labelled rig data + field data with ground truth; augment with noise, gain, mic distance, and force scaling.
- Export to ONNX Runtime Web or implement logistic regression in TS; no cloud.
- Report per-class precision/recall and a calibration curve; the "hold" class is a real output.
- Accuracy expectations: lab > 90 % is plausible; field 70-85 % is realistic (see tile studies). Never display a single accuracy number without the field context.

### 6.6 Optional sweep mode

Render the ESS once at build time (or in an OfflineAudioContext), play through the speaker, record, deconvolve in the worker, then reuse the same feature code on the impulse response. Compare `H1` between cells instead of raw spectra; this cancels the source.

---

## 7. App architecture (installable PWA, no backend)

### 7.1 Stack

- TypeScript + Vite; framework: Svelte or React (pick one and stay consistent; Svelte is lighter).
- `vite-plugin-pwa` (manifest + service worker, offline).
- Web Audio API + AudioWorklet; FFT in a Web Worker (own radix-2 FFT or kissfft-wasm; start with a tested radix-2 in TS).
- IndexedDB via `idb` for projects, cells, hit WAV blobs.
- Charts: uPlot or a small canvas renderer. Map: SVG or canvas.
- Report: HTML print stylesheet or `pdf-lib`.
- Tests: Vitest for DSP (Node), Playwright for the UI.
- No server, no telemetry, no cloud. Recordings stay on device; explicit export only.

Note for this sandbox: `node`/`npm` are not installed here. You can write the whole source tree and tests here, but `npm install`/build must run on a machine with Node 20+. Do not put build output in `/tmp`.

### 7.2 Module tree

```
src/
  audio/ capture.ts, worklet/recorder.ts, wav.ts, quality.ts
  dsp/ fft.ts, windows.ts, features.ts, decay.ts, mfcc.ts, aggregate.ts
  model/ rules.ts, classifier.ts, calibration.ts
  storage/ db.ts, schema.ts, export.ts
  ui/ Setup.svelte, Measure.svelte, Map.svelte, Report.svelte, Calibrate.svelte
  workers/ analysis.worker.ts
  lib/ geometry.ts, units.ts, i18n.ts
test/ fixtures/*.wav (synthetic), features.test.ts, decay.test.ts
scripts/ package.sh
```

### 7.3 Data model (sketch)

```json
{
  "project": {
    "id": "uuid",
    "created": "2026-12-18T10:00:00Z",
    "floorType": "tile|slab-on-grade|suspended|raised|timber",
    "grid": {"spacing_mm": 250, "cols": 12, "rows": 8, "origin": [0, 0]},
    "device": {"model": "...", "sampleRate": 48000, "mic": "built-in"},
    "impact": {"type": "steel-ball-9mm", "hitsPerCell": 10},
    "referenceCells": [[0,0],[0,1],[1,0]],
    "cells": [
      {"r": 0, "c": 3, "hits": 10, "accepted": 9,
       "features": {"fPeak": 1180, "rLf": 0.41, "t20": 0.21, "centroid": 1900},
       "score": 0.78, "label": "likely", "confidence": 0.72, "held": false,
       "audio": "blob:..."}
    ],
    "notes": "kitchen, quiet, HVAC off"
  }
}
```

Export: JSON (full), CSV (per cell), WAV per hit, PNG map, PDF/HTML report.

### 7.4 Screens

1. **Setup**: floor type, grid size/spacing, device check (sample rate, mic test, 100 Hz roll-off test), impactor type.
2. **Calibrate**: tap solid reference (and optional known hollow); show feature distributions; lock or redo.
3. **Measure**: grid with the current cell highlighted; live waveform/spectrum; hit counter; quality badge; "redo cell"; "hold".
4. **Map**: heat map of score, hatching for hold, tap a cell to review its spectra and audio.
5. **Report**: map + table + method + limitations + export.

---

## 8. Build plan and acceptance criteria

| Milestone | Work | Done when |
|---|---|---|
| M0 | Repo scaffold, PWA shell, `package.json`, packaging script, licence, rig spec | `npm run build` produces an installable PWA zip; empty rig map committed |
| M1 | Audio capture worklet, WAV save, waveform + spectrum viewer | 48 kHz WAV round-trips; latency and clipping shown correctly |
| M2 | DSP library + synthetic unit tests | decaying sine recovers f within 1 % and T20 within 5 %; chirp IR peak within 1 sample; noise spectrum flat |
| M3 | Grid, multi-hit recording, quality gate, median aggregation, calibration | 10 hits per cell accepted; bad hits rejected with a reason |
| M4 | Scoring rules, heat map, JSON/CSV/PNG export | Map matches the rig insert map visually on the tile panel |
| M5 | Report screen + PDF/HTML | One-click report with method, limits, map, table |
| M6 | Classifier v0, then tiny ML v1 | Rig ROC AUC >= 0.85 for 20 cm inserts at <= 5 cm depth; calibration curve reported |
| M7 | Field test with GPR / coring ground truth | At least 20 cells confirmed; precision/recall + abstention coverage reported |
| M8 | Sweep mode and/or chain-drag mode (optional) | IR-based T20 repeatability better than tap mode on the rig |

Rule for every milestone: a step is done only when a **number** from the rig or a unit test proves it (not a screenshot).

---

## 9. Validation protocol

### 9.1 Rig matrix

- Insert size: 5, 10, 15, 20, 30 cm.
- Depth: flush (0), 2 cm, 5 cm.
- Materials: tile over cement board; paver over sand; joist bay control.
- 5 points per condition, 3 operators, 3 sessions (different days), phone in 2 orientations.
- Grid spacing: 25 cm default; test 10 cm on one panel to see how much resolution matters.

### 9.2 Metrics

- Per-cell ROC AUC and precision/recall at a fixed operating point.
- Localisation: does the predicted blob overlap the insert bounding box (IoU)?
- Repeatability: per-feature CV across sessions and operators.
- Abstention: risk-coverage curve (accuracy vs % "hold"), following the Jxiv approach.
- Depth/size estimation: report error only if you attempt it; otherwise say "extent only".

### 9.3 Field validation

- Choose a real floor with suspected voids (or an old tile floor being removed).
- Scan a grid; then confirm with GPR (best) or small drilled holes with permission.
- Safety: check for utilities before drilling; do not drill a post-tensioned slab or one with heating pipes; involve the owner and a structural engineer for anything load-bearing.

### 9.4 Success criteria (proposal)

- Lab: AUC >= 0.85 for >= 20 cm inserts at <= 5 cm depth; false-positive rate < 15 % on the joist control after calibration.
- Field: precision >= 0.7 on confirmed cells, with at least 60 % coverage (40 % may be "hold").
- If these fail, report the failure and the conditions; do not tune the test to pass.

---

## 10. Packaging and distribution (repo rule)

Everything built here must be installable:

- `package.json` with pinned deps and a lockfile; `npm ci` must reproduce the build.
- Scripts: `dev`, `build`, `test`, `package`.
- `scripts/package.sh`: build -> `dist/`, zip as `subfloor-acoustic-<version>.zip`, write `SHA256SUMS`.
- Phone install: PWA "Add to Home Screen" (manifest + service worker). Document it.
- Optional desktop wrapper: Tauri (Rust is already part of this repo's toolchain) producing `.deb` / AppImage. Only if the user wants a desktop app; the PWA is the primary deliverable.
- No secrets in the repo; no API keys (there is no backend).
- Licence file (MIT or Apache-2.0; ask the user).

---

## 11. Risks, pitfalls and the do-not list

Risks:

- Phone mic low-frequency roll-off kills the best cavity band. Mitigate: measure it, choose a phone that reaches 100 Hz, or add a USB mic.
- Operator variability (24-34 % of variance in prior work). Mitigate: consistent impactor, fixed mic distance/orientation, 10-30 hits, abstention.
- Lab-field gap (81 % vs 97 % in the AID-Stick study). Mitigate: field validation before claims.
- Void under slab vs delamination inside slab are different physics; do not mix their depth formulas.
- The heat map can look convincing while being wrong; always show confidence and the raw spectra.

Do not:

- Do not claim depth/volume of a soil cavity below a slab.
- Do not ship a classifier without a "hold"/abstain output.
- Do not use cloud inference or send audio anywhere.
- Do not treat joist bays or raised-floor panels as defects.
- Do not skip the reference calibration.
- Do not report accuracy from the lab as field accuracy.
- Do not drill or open a floor without permission and utility checks.

---

## 12. Open questions for the next agent

1. Which target platform first - Android PWA or Tauri desktop? (Recommend Android PWA.)
2. Is a USB/contact microphone needed to reach 100 Hz reliably on the user's phone?
3. Should the first release support only tiles/screed, or also slab-on-grade?
4. What ground-truth access will the user have for field validation (GPR hire, coring)?
5. Tiny ML vs rule-based for v1 - decide after the rig data exists.
6. Does the user want the sweep mode at all, given the extra hardware?
7. Naming and branding (the `forge`/`house-style` skills can do this later).

---

## 13. References

Standards and practice:

- ASTM C1383-15(2022), *Standard Test Method for Measuring the P-Wave Speed and the Thickness of Concrete Plates Using the Impact-Echo Method*.
- ASTM D4580/D4580M-12, *Standard Practice for Measuring Delaminations in Concrete Bridge Decks by Sounding*.
- FHWA InfoTechnology, "Pavements - Impact Echo (IE)", "Tunnel - Impact Echo (IE)", "Bridge - Automated Sounding": https://infotechnology.fhwa.dot.gov/impact-echo-asphalt , https://infotechnology.fhwa.dot.gov/impact-echo-ie-2 , https://infotechnology.fhwa.dot.gov/automated-sounding
- Impact-Echo Instruments, "Technology": https://impact-echo.com/technology
- Sansalone, M. and Streett, W., *Impact-Echo: Nondestructive Evaluation of Concrete and Masonry*, Bullbrier Press, 1997.
- Wisconsin DOT, *Structure Inspection Manual*, Part 5, Ch. 12, Impact Echo Testing, 2014.

Voids and slabs:

- FPrimeC, "Non-Destructive Evaluation of Voids under Concrete Slabs": https://fprimec.com/recent-projects/voids-under-concrete-slabs/
- Gordon, C., "Effects, detection and mitigation of voids beneath slabs-on-ground", INCE, 2012: https://colingordon.com/wp-content/uploads/2020/12/Effects-Detection-and-Mitigation-of-Voids-INCE-Version.pdf
- NZSEE 2026, "Practical guidelines for void surveying in New Zealand following the Canterbury earthquake sequence": https://repo.nzsee.org.nz/bitstream/handle/nzsee/2965/Mellis.pdf
- "Continuous vibro-acoustic detection of sub-slab voids in cement concrete pavements", Construction and Building Materials, 2026: https://www.sciencedirect.com/science/article/pii/S095006182602266X

Impact-echo and air-coupled work:

- Scherr, S. et al., "Delamination detection on a concrete bridge deck using impact echo scanning", Structural Concrete, 2021: https://onlinelibrary.wiley.com/doi/10.1002/suco.202000415
- "Detection and Identification for Void of Concrete Structure by Air-Coupled Impact-Echo Method", Sensors 23(13):6018, 2023: https://www.mdpi.com/1424-8220/23/13/6018
- "Development of Impact-Echo Multitransducer Device for Automated Concrete Homogeneity Assessment", Materials 14:2144, 2021: https://pmc.ncbi.nlm.nih.gov/articles/PMC8122909
- "Non-destructive condition assessment of concrete slabs with artificial defects using wireless Impact Echo", uOttawa thesis, 2020: https://ruor.uottawa.ca/server/api/core/bitstreams/afa022c7-535d-41a0-ab29-be6b4a3a3c6c/content

Tile / finish debonding:

- Chiang, L.-W. and Guo, S.-J., "The Research of Infrared Thermal Image Diagnostic Model for Building External Wall Tiles", Advances in Technology Innovation 2(2):56-60, 2017: https://ojs.imeti.org/index.php/AITI/article/download/277/339
- "Real-time hollow defect detection in tiles using on-device tiny machine learning" (AID-Stick), Measurement Science and Technology 35:056006, 2024: https://iopscience.iop.org/article/10.1088/1361-6501/ad2665
- Panyavaraporn, J. and Horkaew, P., "Non-Destructive Inspection of Tile Debonding by DWT and MFCC of Tile-Tapping Sound...", ECTI-CIT 18(1), 2024: https://ph01.tci-thaijo.org/index.php/ecticit/article/download/253800/171870
- "Tile Debonding Detection Based on Acoustic Signal Features and a Dual-Branch Convolutional Neural Network", Buildings 16(4):870, 2026: https://www.mdpi.com/2075-5309/16/4/870
- "Understanding of tile hollow sound", Journal of Sound and Vibration, 2026: https://www.sciencedirect.com/science/article/abs/pii/S0022460X25005358
- Peng, Q. et al., "Identification research on interlayer debonding of surface ceramic tiles based on air-coupled impact echo method", Technical Acoustics 43(3), 2024 (CN): http://www.sxjs.ac.cn/cn/article/pdf/preview/10.16300/j.cnki.1000-3630.2024.03.017.pdf
- "Drone-based acoustic detachment diagnosis..." J. Asian Concrete Federation (spatula sliding, FFT bands): https://jacf.sfulib3.publicknowledgeproject.org/index.php/jacf/article/download/158/227
- Hung, M. Y. Y., "Sonic-Shearography for Nondestructive Inspection of Bonding Integrity Between Tiles and Building Wall", ICCES 20(1):11-12, 2011: https://cdn.techscience.press/files/icces/2011/v20n1/icces.2011.020.011.pdf

Smartphone sounding:

- Yamamoto, Y. and Furuki, H., "Smartphone impact-sound inspection support for retaining walls: multi-hit aggregation and abstention under operator variability", Jxiv, 2026, DOI 10.51094/jxiv.5317: https://jxiv.jst.go.jp/index.php/jxiv/preprint/view/5317
- Alsulami, M., "AI-assisted depth estimation of bridge deck delamination using smartphone-based hammer sounding", 2026: https://www.taylorfrancis.com/chapters/oa-edit/10.1201/9781003778677-179/
- "Improvement of Sound Classification Method on Smartphone for Hammering Test Using 5G Network", IJNC, 2022: http://ijnc.org/index.php/ijnc/article/download/287/296

Method references (classic, not re-searched):

- Farina, A., "Simultaneous measurement of impulse response and distortion with a swept-sine technique", AES 108th Convention, 2000.
- Schroeder, M. R., "New method of measuring reverberation time", JASA 37:409-412, 1965.
- Ewins, D. J., *Modal Testing: Theory, Practice and Application*, 2nd ed., 2000.
- Bendat, J. S. and Piersol, A. G., *Random Data: Analysis and Measurement Procedures*, 4th ed., 2010.

---

## Handoff checklist

- [ ] Read sections 0-3 and 6-8.
- [ ] Confirm target platform and phone with the user.
- [ ] Build the lab rig and its labelled map before writing the classifier.
- [ ] Scaffold the PWA and get a 48 kHz WAV round-trip (M1).
- [ ] Write synthetic DSP tests before trusting any feature (M2).
- [ ] Keep every runtime computation on-device; the host only builds.
- [ ] Report numbers, confidence and "hold" - never a bare verdict.
