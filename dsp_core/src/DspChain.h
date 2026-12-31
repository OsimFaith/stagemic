#pragma once
#include <algorithm>
#include <atomic>
#include <cstdint>
#include <vector>
#include "stagemic_dsp.h"

namespace stagemic {

class DspChain {
public:
    explicit DspChain(float sampleRate);

    void reset();
    void setParams(const StageMicDspParams& params);
    void process(const float* inMono, float* outMono, int32_t frames);
    void triggerLagProbe();
    void pollTelemetry(StageMicTelemetry& out);

private:
    struct CombFilter {
        std::vector<float> buf;
        size_t idx = 0;
        float lpState = 0.0f;
        float process(float x, float feedback, float damp) noexcept {
            const float delayed = buf[idx];
            lpState = delayed * (1.0f - damp) + lpState * damp;
            buf[idx] = x + lpState * feedback;
            if (++idx >= buf.size()) idx = 0;
            return delayed;
        }
        void clear() noexcept {
            std::fill(buf.begin(), buf.end(), 0.0f);
            idx = 0;
            lpState = 0.0f;
        }
    };

    struct Biquad {
        float b0 = 1.0f, b1 = 0.0f, b2 = 0.0f;
        float a1 = 0.0f, a2 = 0.0f;
        float z1 = 0.0f, z2 = 0.0f;
        float process(float x) noexcept {
            const float y = b0 * x + z1;
            z1 = b1 * x - a1 * y + z2;
            z2 = b2 * x - a2 * y;
            return y;
        }
        void clear() noexcept {
            z1 = 0.0f;
            z2 = 0.0f;
        }
    };

    void updateHpfCoeff(float hpfHz) noexcept;
    void updateLowShelf(float gainDb) noexcept;
    void updateHighShelf(float gainDb) noexcept;

    float sampleRate_;

    // Target parameters updated atomically from UI thread
    std::atomic<float> targetGainDb_{3.0f};
    std::atomic<float> targetGateDb_{-34.0f};
    std::atomic<float> targetHpfHz_{150.0f};
    std::atomic<float> targetReverbWet_{0.12f};
    std::atomic<float> targetReverbDecay_{0.26f};
    std::atomic<float> targetBassDb_{0.0f};
    std::atomic<float> targetTrebleDb_{0.0f};
    std::atomic<int32_t> targetLimiterOn_{1};

    // Audio-thread smoothed state
    float currentGain_ = 1.4125f;
    float lastHpfHz_ = 150.0f;
    float lastBassDb_ = 0.0f;
    float lastTrebleDb_ = 0.0f;
    float hpfAlpha_ = 0.9807f;
    float hpfPrevX_ = 0.0f;
    float hpfPrevY_ = 0.0f;
    float lpfAlpha_ = 0.50f;
    float lpfState_ = 0.0f;
    Biquad bassShelf_;
    Biquad trebleShelf_;

    float gateEnv_ = 0.0f;
    float gateGain_ = 1.0f;
    float gateAttackCoeff_ = 0.0f;
    float gateReleaseCoeff_ = 0.0f;

    // 3-comb parallel karaoke vocal reverb (lightweight, warm, stable)
    CombFilter combs_[3];

    // Telemetry written on audio thread, read on UI thread
    std::atomic<float> peakHold_{0.0f};
    std::atomic<float> rmsAccum_{0.0f};
    std::atomic<int32_t> rmsCount_{0};
    std::atomic<int32_t> clipFrames_{0};

    // Round-trip lag probe state
    std::atomic<bool> probeRequested_{false};
    bool probeActive_ = false;
    int32_t probeEmitRemaining_ = 0;
    int32_t probeElapsedSamples_ = 0;
    int32_t probeIgnoreSamples_ = 0;
    float probePeakBefore_ = 0.0f;
    std::atomic<float> lastLagMs_{-1.0f};
};

} // namespace stagemic
