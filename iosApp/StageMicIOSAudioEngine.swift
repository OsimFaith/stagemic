import AVFoundation
import Foundation

/// Phase 2 iOS Real-Time Audio Engine (macOS + Xcode 15+).
/// Mirrors the proven Android Oboe engine architecture:
/// - Shares `dsp_core/include/stagemic_dsp.h` C API directly (zero code duplication).
/// - Pins input to the iPhone's built-in microphone so TRRS/AUX & BT A2DP never steal the mic.
/// - Uses `.playAndRecord` + `.allowBluetoothA2DP` + `.mixWithOthers` so YouTube plays concurrently.
/// - Auto-mutes on speaker disconnect via `AVAudioSession.routeChangeNotification`.
final class StageMicIOSAudioEngine {
    private let engine = AVAudioEngine()
    private var sourceNode: AVAudioSourceNode?
    private var dsp: OpaquePointer?
    private let stateLock = NSLock()

    // Lightweight ring buffer for real-time callback safety
    private let ringCapacity = 16384
    private var ringBuffer: [Float]
    private var readIndex = 0
    private var writeIndex = 0

    private var isMuted = false
    private var isRunning = false
    private var sampleRate: Float = 48000.0
    var onRouteDisconnected: (() -> Void)?
    var onRouteChanged: ((String, String) -> Void)?

    init() {
        self.ringBuffer = [Float](repeating: 0.0, count: 16384)
        NotificationCenter.default.addObserver(
            self,
            selector: #selector(handleRouteChange(_:)),
            name: AVAudioSession.routeChangeNotification,
            object: nil
        )
    }

    deinit {
        NotificationCenter.default.removeObserver(self)
        stop()
    }

    func start(params: StageMicDspParams, safetyFadeMs: Int = 1500) throws {
        stop()

        let session = AVAudioSession.sharedInstance()
        try session.setCategory(
            .playAndRecord,
            mode: .default,
            options: [.allowBluetoothA2DP, .defaultToSpeaker, .mixWithOthers]
        )
        try session.setPreferredIOBufferDuration(0.005)
        try session.setActive(true)

        // Pin built-in iPhone microphone (prevents TRRS/AUX cables from stealing input)
        if let builtInMic = session.availableInputs?.first(where: { $0.portType == .builtInMic }) {
            try? session.setPreferredInput(builtInMic)
        }

        let inputFormat = engine.inputNode.outputFormat(forBus: 0)
        sampleRate = Float(inputFormat.sampleRate > 8000 ? inputFormat.sampleRate : 48000)

        var mutableParams = params
        let createdDsp = stagemic_dsp_create(sampleRate)
        stagemic_dsp_set_params(createdDsp, &mutableParams)
        self.dsp = createdDsp

        let fadeTotal = max(0, Int(sampleRate) * safetyFadeMs / 1000)
        var fadeElapsed = 0

        let outFormat = AVAudioFormat(standardFormatWithSampleRate: Double(sampleRate), channels: 2)!
        let node = AVAudioSourceNode(format: outFormat) { [weak self] _, _, frameCount, audioBufferList -> OSStatus in
            guard let self else { return noErr }
            let abl = UnsafeMutableAudioBufferListPointer(audioBufferList)
            let count = Int(frameCount)

            if self.isMuted || self.dsp == nil {
                for buf in abl {
                    if let data = buf.mData {
                        memset(data, 0, Int(buf.mDataByteSize))
                    }
                }
                return noErr
            }

            var inMono = [Float](repeating: 0.0, count: count)
            var outMono = [Float](repeating: 0.0, count: count)

            self.stateLock.lock()
            let avail = (self.writeIndex - self.readIndex + self.ringCapacity) % self.ringCapacity
            if avail > 2112 {
                // Trim stale drift back to ~960 frames (~20 ms)
                self.readIndex = (self.writeIndex - 960 + self.ringCapacity) % self.ringCapacity
            }
            for i in 0..<count {
                if self.readIndex != self.writeIndex {
                    inMono[i] = self.ringBuffer[self.readIndex]
                    self.readIndex = (self.readIndex + 1) % self.ringCapacity
                }
            }
            self.stateLock.unlock()

            if let dsp = self.dsp {
                stagemic_dsp_process(dsp, &inMono, &outMono, Int32(count))
            }

            for i in 0..<count {
                var s = outMono[i]
                if fadeTotal > 0 && fadeElapsed < fadeTotal {
                    let ramp = Float(fadeElapsed) / Float(fadeTotal)
                    s *= ramp * ramp
                    fadeElapsed += 1
                }
                for buf in abl {
                    if let ptr = buf.mData?.assumingMemoryBound(to: Float.self) {
                        ptr[i] = s
                    }
                }
            }
            return noErr
        }

        self.sourceNode = node
        engine.attach(node)
        engine.connect(node, to: engine.mainMixerNode, format: outFormat)

        engine.inputNode.installTap(onBus: 0, bufferSize: 512, format: inputFormat) { [weak self] buffer, _ in
            guard let self, let samples = buffer.floatChannelData?[0] else { return }
            let frames = Int(buffer.frameLength)
            self.stateLock.lock()
            for i in 0..<frames {
                let next = (self.writeIndex + 1) % self.ringCapacity
                if next == self.readIndex { break }
                self.ringBuffer[self.writeIndex] = samples[i]
                self.writeIndex = next
            }
            self.stateLock.unlock()
        }

        isMuted = false
        try engine.start()
        isRunning = true
        notifyCurrentRoute()
    }

    func updateParams(_ params: StageMicDspParams) {
        var copy = params
        if let dsp {
            stagemic_dsp_set_params(dsp, &copy)
        }
    }

    func setMuted(_ muted: Bool) {
        isMuted = muted
    }

    func triggerLagProbe() {
        if let dsp {
            stagemic_dsp_trigger_lag_probe(dsp)
        }
    }

    func pollTelemetry() -> StageMicTelemetry {
        var tel = StageMicTelemetry(peakDb: -90, rmsDb: -90, clipped: 0, lastLagMs: -1)
        if let dsp {
            stagemic_dsp_poll_telemetry(dsp, &tel)
        }
        return tel
    }

    func stop() {
        guard isRunning || dsp != nil else { return }
        engine.inputNode.removeTap(onBus: 0)
        engine.stop()
        if let node = sourceNode {
            engine.detach(node)
            sourceNode = nil
        }
        if let dsp {
            stagemic_dsp_destroy(dsp)
            self.dsp = nil
        }
        stateLock.lock()
        readIndex = 0
        writeIndex = 0
        stateLock.unlock()
        isRunning = false
    }

    @objc private func handleRouteChange(_ note: Notification) {
        guard let reasonValue = note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt,
              let reason = AVAudioSession.RouteChangeReason(rawValue: reasonValue) else { return }
        if reason == .oldDeviceUnavailable && isRunning {
            stop()
            onRouteDisconnected?()
        }
        notifyCurrentRoute()
    }

    private func notifyCurrentRoute() {
        guard let out = AVAudioSession.sharedInstance().currentRoute.outputs.first else {
            onRouteChanged?("speaker", "iPhone Speaker")
            return
        }
        let kind: String
        switch out.portType {
        case .headphones, .lineOut, .usbAudio:
            kind = "wired"
        case .bluetoothA2DP:
            kind = "bt_a2dp"
        case .bluetoothHFP:
            kind = "bt_sco"
        case .bluetoothLE:
            kind = "bt_le"
        default:
            kind = "speaker"
        }
        onRouteChanged?(kind, out.portName)
    }
}
