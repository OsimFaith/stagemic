# StageMic iOS App (Phase 2 — macOS + Xcode 15+)

Everything shared is **100% ready for iOS**:
- Shared UI: `composeApp/src/commonMain` (`StageMicScreen`, `RadialVuMeter`, dark stage theme)
- Shared logic: `RouteClassifier` (smart auto-preset), `MicModels`, unit tests
- Shared C++17 DSP core: `dsp_core/` (`HPF`, `Noise Gate`, `Bass/Treble EQ`, `Reverb`, `C¹ Limiter`, `Lag Probe`)
- Ready-to-wire iOS files:
  - `iosApp/StageMicApp.swift` (SwiftUI host embedding `MainViewControllerKt.MainViewController()`)
  - `iosApp/StageMicIOSAudioEngine.swift` (`AVAudioSession` + `AVAudioSourceNode` + built-in mic pinning + auto-mute on disconnect)
  - `iosApp/StageMic-Bridging-Header.h` (exposes `stagemic_dsp.h` to Swift)
  - `iosApp/Info.plist.template` (`NSMicrophoneUsageDescription` + `UIBackgroundModes = audio`)

## Build Steps on macOS
1. Copy/clone this repo onto a Mac with **Xcode 15+**.
2. Build the KMP framework:
   ```bash
   ./gradlew :composeApp:linkDebugFrameworkIosArm64
   ```
   *(Use `linkDebugFrameworkIosSimulatorArm64` for the iOS Simulator.)*
3. In Xcode, create a new **iOS App (SwiftUI)** target named `StageMic`:
   - Embed & link `composeApp/build/bin/iosArm64/debugFramework/ComposeApp.framework`.
   - Add `dsp_core/src/DspChain.cpp` to **Compile Sources**, and set **Objective-C Bridging Header** to `iosApp/StageMic-Bridging-Header.h`.
   - Add `iosApp/StageMicApp.swift` and `iosApp/StageMicIOSAudioEngine.swift`.
   - Copy keys from `iosApp/Info.plist.template` and enable **Signing & Capabilities → Background Modes → Audio, AirPlay, and Picture in Picture**.
4. Connect `StageMicIOSAudioEngine` callbacks into `IosAudioController` (for live mute/start/stop/params/telemetry) and run on a physical iPhone!

> **iOS Hardware Note:** iOS keeps the iPhone's **built-in microphone** active while outputting stereo audio over Bluetooth A2DP (`allowBluetoothA2DP`), and `StageMicIOSAudioEngine` also pins `.builtInMic` explicitly so TRRS/AUX adapters never steal the microphone.
