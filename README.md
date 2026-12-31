# StageMic — Live Karaoke Microphone App (Android & iOS)

Turn your phone into a low-latency live karaoke microphone connected to a **wired AUX/USB-C** or **Bluetooth speaker**, with seamless **YouTube coexistence** so music and your voice mix together cleanly.

## Highlights
- **Cross-platform architecture:** Kotlin Multiplatform (KMP) + Compose Multiplatform UI (`composeApp/src/commonMain`) + portable **C++17 DSP core** (`dsp_core/`).
- **Real-time low-latency audio:** Google **Oboe / AAudio** on Android (`PerformanceMode::None` + `Shared` + `InputPreset::Generic` / `OpenSLES` fallback to bypass silent OEM `MMAP_NOIRQ` capture, explicit `TYPE_BUILTIN_MIC` pinning so TRRS/AUX cables never steal the mic, dynamic burst-scaled ring buffer).
- **Simple "open & sing" UX:** One big radial VU mic button, 3 presets (`Normal`, `Karaoke`, `Big Hall`), 2 main sliders (`Mic Volume`, `Echo`), smart auto-preset by route (`Normal` on Classic BT A2DP, `Karaoke` on AUX), `Open YouTube`, and a collapsible `Fine Tune` sheet.
- **Studio-grade DSP (`dsp_core/`):** High-pass rumble filter, smooth noise gate, **Bass warmth** & **Treble clarity** shelving EQ, 3-comb vocal reverb/echo, `7.5 kHz` anti-hiss filter, `C¹`-smooth soft limiter, **1-tap Anti-Howl cut**, **My Sound** saved preset, and a round-trip lag probe.
- **Privacy-first:** 100% on-device audio processing — nothing is recorded, saved, or uploaded (see [PRIVACY.md](PRIVACY.md)).

## Project Layout
```text
├── dsp_core/          # Portable C++17 DSP core + standalone ARM64 tests
├── composeApp/        # Shared KMP UI, models, presets, route classifier + Android Oboe/JNI
├── androidApp/        # Android entrypoint, manifest, signing config, adaptive icon
├── iosApp/            # Phase-2 iOS SwiftUI host, AVAudioEngine bridge, bridging header
├── LIVING_ROOM_SETUP.md
└── PRIVACY.md
```

## Build & Test (Android)
```powershell
# Run shared KMP unit tests
gradle :composeApp:testDebugUnitTest

# Build debug APK
gradle :androidApp:assembleDebug

# Build signed release APK & Play Store AAB (requires keystore.properties — see .gitignore)
gradle :androidApp:assembleRelease :androidApp:bundleRelease
```

## iOS (macOS + Xcode 15+)
See [iosApp/README.md](iosApp/README.md).

## Living-Room TV Karaoke Setup
See [LIVING_ROOM_SETUP.md](LIVING_ROOM_SETUP.md).
