# DroidPLC Studio — Sprint 1

Offline-first industrial PLC programming IDE + real-time simulator for Android, based on
IEC 61131-3: deterministic 50 Hz scan engine, touch-first Ladder Diagram editor,
multi-brand address profiles and a virtual I/O simulator rack.

## Build & install

```sh
./gradlew assembleDebug            # → app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Requirements: Android SDK 36, JDK 17. `local.properties` holds `sdk.dir`.

**Special note (aarch64 build hosts):** `gradle.properties` pins
`android.aapt2FromMavenOverride=/opt/android-sdk/tools/aapt2` (native ARM64 aapt2).
Drop that line on x86_64 hosts — AGP fetches its own aapt2.

## Architecture

| Package | Content |
|---|---|
| `engine/PlcRuntimeEngine.kt` | Deterministic PLC VM — scan cycle every 20 ms: read inputs → evaluate rungs (power-flow booleans per cell/branch) → timers/counters/coils → publish snapshot |
| `engine/PlcMemoryState.kt` | Memory image: 16 I, 16 Q, 32 M, AI0/AI1 (0–1000), 8 timers (TON/TOF), 8 counters (CTU); 50 Hz snapshot with scan time µs + cycle counter |
| `engine/BrandProfile.kt` | Address notation: Siemens `I0.0`, Allen-Bradley `I:0/0`, Mitsubishi octal `X17`, IEC `%IX0.0` — switchable live from the top bar |
| `model/LadderModels.kt` | `LadderRung` (up to 4 series slots + parallel OR branch + output), NO/NC contacts, `AI > K` / `AI < K` compares, COIL/SET/RESET coils, TON/TOF timers, CTU counters, RES |
| `demo/DemoPrograms.kt` | 3 pre-loaded demo circuits (Demo 1 loads on startup) |
| `ui/*` | MVVM + Compose: `PlcViewModel` (StateFlow), `LadderCanvas` (custom Canvas with live neon power-flow highlighting `#00E676`), `PaletteSheet` (tap-to-edit instruction palette), `VirtualIoPanel` (pushbuttons, sliders, LED lamps) |

Runtime power state per rung is kept out of the edit model and lives in `LiveRun`
(per-cell power-in/power-out/passing + branch + output flags), emitted inside
`PlcRuntimeSnapshot` every scan.

## Using the app

1. **Top bar:** `RUN` starts the 50 Hz scan loop (badge turns green: `RUNNING 50Hz`,
   shows scan time in µs and cycle count). `STOP` halts, `SINGLE SCAN` steps one cycle,
   `RESET` clears outputs/flags/timers/counters.
2. **Edit logic:** tap any cell (`+ ADD` dashed boxes) or the output side — the bottom
   palette sheet opens: pick the instruction type, pick the operand (brand-formatted
   chips), set presets/labels, `APPLY`. Long-press a cell to clear it. `+ OR` on a rung
   header adds/removes the parallel seal-in branch (1-tap, seeded with the coil bit).
3. **Simulate:** bottom rack — tap `I0..I7` to toggle (latch switch), long-press to swap
   to `PB` momentary (held only while pressed). `AI0/AI1` sliders feed analog compares.
   Output lamps `Q0..Q7` glow live (green/red/amber by position).

## Demo walkthrough

- **Demo 1 — Motor Start/Stop Seal-In:** RUN → tap `I0` (start): motor `Q0` latches and
  stays on after release (seal branch). Tap `I1` (stop) → motor drops, red lamp on.
- **Demo 2 — Conveyor Delayed Siren:** RUN → `I0` on: siren `Q0` sounds while the `T0`
  box fills (3000 ms), then conveyor `Q1` starts. `I0` off → both reset.
- **Demo 3 — Box Counter + Tank Alarm:** RUN → pulse `I0` five times: `C0` counts to 5,
  box-full lamp `Q0` lights. `I1` resets `C0`. Drag `AI0` above 750 → alarm valve `Q2`.
- Try all three from the `DEMOS ▾` menu; switch brand notation live in the top bar.

## Tests

```sh
./gradlew :app:testDebugUnitTest
```

`PlcEngineTest` verifies: brand formatting (octal Mitsubishi X/Y, AB `I:0/0`, IEC `%IX`),
demo 1 seal-in + stop trimming (incl. the classic seal/inhibit race), TON 3000 ms delay
accuracy, CTU rising-edge counting at preset 5, RES, analog compare threshold, S/R coil
latching and per-cell power-flow flags.
