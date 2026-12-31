#pragma once
#include <oboe/Oboe.h>
#include <atomic>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <vector>
#include "SpscRingBuffer.h"
#include "stagemic_dsp.h"

namespace stagemic {

class OboeAudioEngine {
public:
    OboeAudioEngine();
    ~OboeAudioEngine();

    bool start(int32_t safetyFadeMs, bool useVoiceCommPreset, int32_t inputDeviceId = 0);
    void stop();
    void setMuted(bool muted);
    void setParams(const StageMicDspParams& params);
    void triggerLagProbe();
    void pollTelemetry(StageMicTelemetry& out);
    bool isRunning() const noexcept { return running_.load(std::memory_order_acquire); }
    bool consumeRestartNeeded() noexcept { return restartRequested_.exchange(false, std::memory_order_acq_rel); }
    int32_t getInputSessionId() const noexcept { return inputSessionId_.load(std::memory_order_relaxed); }
    std::string getStreamInfo() const;

private:
    class InputCallback : public oboe::AudioStreamDataCallback {
    public:
        explicit InputCallback(OboeAudioEngine& owner) : owner_(owner) {}
        oboe::DataCallbackResult onAudioReady(
                oboe::AudioStream* stream,
                void* audioData,
                int32_t numFrames) override;
    private:
        OboeAudioEngine& owner_;
    };

    class OutputCallback : public oboe::AudioStreamDataCallback {
    public:
        explicit OutputCallback(OboeAudioEngine& owner) : owner_(owner) {}
        oboe::DataCallbackResult onAudioReady(
                oboe::AudioStream* stream,
                void* audioData,
                int32_t numFrames) override;
    private:
        OboeAudioEngine& owner_;
    };

    class ErrorCallback : public oboe::AudioStreamErrorCallback {
    public:
        explicit ErrorCallback(OboeAudioEngine& owner) : owner_(owner) {}
        void onErrorAfterClose(oboe::AudioStream* stream, oboe::Result error) override;
    private:
        OboeAudioEngine& owner_;
    };

    void closeStreamsLocked();
    void resetDiagnostics() noexcept;

    std::mutex lifecycleMutex_;
    mutable std::mutex infoMutex_;
    std::string streamSummary_{"stopped"};

    std::shared_ptr<oboe::AudioStream> inputStream_;
    std::shared_ptr<oboe::AudioStream> outputStream_;
    std::unique_ptr<InputCallback> inputCallback_;
    std::unique_ptr<OutputCallback> outputCallback_;
    std::unique_ptr<ErrorCallback> errorCallback_;

    SpscRingBuffer ringBuffer_{16384};
    StageMicDsp* dsp_ = nullptr;
    StageMicDspParams cachedParams_{ 3.0f, -34.0f, 150.0f, 0.12f, 0.26f, 0.0f, 0.0f, 1 };

    // Pre-allocated per-callback scratch buffers (zero heap alloc on real-time threads)
    static constexpr int32_t kMaxScratchFrames = 4096;
    std::atomic<size_t> preRollFrames_{320};
    std::atomic<size_t> targetRbFrames_{512};
    std::atomic<size_t> maxTargetRbFrames_{1408};
    std::vector<float> inputScratch_;
    std::vector<float> scratchIn_;
    std::vector<float> scratchOut_;

    // Cached stream geometry for lock-free callbacks
    std::atomic<int32_t> inputChannelCount_{1};
    std::atomic<bool> inputIsFloat_{true};
    std::atomic<bool> outputIsFloat_{true};

    // Lifecycle & control flags
    std::atomic<bool> running_{false};
    std::atomic<bool> muted_{false};
    std::atomic<bool> preRollDone_{false};
    std::atomic<int32_t> inputSessionId_{0};
    std::atomic<int32_t> fadeTotalSamples_{0};
    std::atomic<int32_t> fadeElapsedSamples_{0};
    std::atomic<bool> restartRequested_{false};

    // Lock-free diagnostic counters (no logging on audio threads)
    std::atomic<int64_t> inCbCount_{0};
    std::atomic<int64_t> outCbCount_{0};
    std::atomic<int64_t> inFramesTotal_{0};
    std::atomic<int64_t> inZeroCbCount_{0};
    std::atomic<float> inLastPeak_{0.0f};
    std::atomic<float> inPeakSinceStart_{0.0f};
    std::atomic<int64_t> underrunFrames_{0};
    std::atomic<int64_t> overrunDrops_{0};
    std::atomic<int32_t> lastError_{0};
    std::atomic<int32_t> errorStreamDir_{0}; // 0=none, 1=IN, 2=OUT
};

} // namespace stagemic
