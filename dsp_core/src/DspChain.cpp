#include "DspChain.h"
#include <algorithm>
#include <cmath>

namespace stagemic {

namespace {
constexpr float kPi = 3.14159265358979323846f;
constexpr float kMinDb = -90.0f;
constexpr float kLimiterKnee = 0.50f;
constexpr float kLimiterCeiling = 0.92f;
constexpr float kAntiHissLpfHz = 7500.0f;
constexpr float kBassShelfHz = 250.0f;
constexpr float kTrebleShelfHz = 4000.0f;
constexpr float kClosedGateFloor = 0.015f; // -36 dB: tames idle speaker hum between phrases

inline float clampf(float v, float lo, float hi) noexcept {
    return std::max(lo, std::min(hi, v));
}

inline float dbToLinear(float db) noexcept {
    return std::pow(10.0f, db / 20.0f);
}

inline float linearToDb(float lin) noexcept {
    if (lin <= 0.0000316f) return kMinDb;
    return clampf(20.0f * std::log10(lin), kMinDb, 0.0f);
}
} // namespace

DspChain::DspChain(float sampleRate)
    : sampleRate_(sampleRate > 8000.0f ? sampleRate : 48000.0f) {
    // Prime-like delay lengths in ms for smooth, metallic-free karaoke echo/reverb
    const float delayMs[3] = { 29.7f, 41.3f, 57.1f };
    for (int i = 0; i < 3; ++i) {
        const size_t n = std::max<size_t>(64, static_cast<size_t>(sampleRate_ * delayMs[i] / 1000.0f));
        combs_[i].buf.assign(n, 0.0f);
    }

    gateAttackCoeff_ = std::exp(-1.0f / (sampleRate_ * 0.004f));  // 4 ms attack
    gateReleaseCoeff_ = std::exp(-1.0f / (sampleRate_ * 0.090f)); // 90 ms release
    const float lpfRc = 1.0f / (2.0f * kPi * kAntiHissLpfHz);
    const float dt = 1.0f / sampleRate_;
    lpfAlpha_ = clampf(dt / (lpfRc + dt), 0.0f, 1.0f);
    updateHpfCoeff(lastHpfHz_);
    updateLowShelf(lastBassDb_);
    updateHighShelf(lastTrebleDb_);
}

void DspChain::updateHpfCoeff(float hpfHz) noexcept {
    const float fc = clampf(hpfHz, 40.0f, 300.0f);
    const float rc = 1.0f / (2.0f * kPi * fc);
    const float dt = 1.0f / sampleRate_;
    hpfAlpha_ = rc / (rc + dt);
    lastHpfHz_ = fc;
}

void DspChain::updateLowShelf(float gainDb) noexcept {
    const float g = clampf(gainDb, -8.0f, 8.0f);
    lastBassDb_ = g;
    if (std::fabs(g) < 0.05f) {
        bassShelf_.b0 = 1.0f; bassShelf_.b1 = 0.0f; bassShelf_.b2 = 0.0f;
        bassShelf_.a1 = 0.0f; bassShelf_.a2 = 0.0f;
        return;
    }
    const float A = std::pow(10.0f, g / 40.0f);
    const float w0 = 2.0f * kPi * kBassShelfHz / sampleRate_;
    const float cosw = std::cos(w0);
    const float sinw = std::sin(w0);
    const float alpha = sinw * 0.70710678f; // slope S = 1
    const float beta = 2.0f * std::sqrt(A) * alpha;
    const float a0 = (A + 1.0f) + (A - 1.0f) * cosw + beta;
    const float invA0 = 1.0f / a0;
    bassShelf_.b0 = A * ((A + 1.0f) - (A - 1.0f) * cosw + beta) * invA0;
    bassShelf_.b1 = 2.0f * A * ((A - 1.0f) - (A + 1.0f) * cosw) * invA0;
    bassShelf_.b2 = A * ((A + 1.0f) - (A - 1.0f) * cosw - beta) * invA0;
    bassShelf_.a1 = -2.0f * ((A - 1.0f) + (A + 1.0f) * cosw) * invA0;
    bassShelf_.a2 = ((A + 1.0f) + (A - 1.0f) * cosw - beta) * invA0;
}

void DspChain::updateHighShelf(float gainDb) noexcept {
    const float g = clampf(gainDb, -8.0f, 8.0f);
    lastTrebleDb_ = g;
    if (std::fabs(g) < 0.05f) {
        trebleShelf_.b0 = 1.0f; trebleShelf_.b1 = 0.0f; trebleShelf_.b2 = 0.0f;
        trebleShelf_.a1 = 0.0f; trebleShelf_.a2 = 0.0f;
        return;
    }
    const float A = std::pow(10.0f, g / 40.0f);
    const float w0 = 2.0f * kPi * kTrebleShelfHz / sampleRate_;
    const float cosw = std::cos(w0);
    const float sinw = std::sin(w0);
    const float alpha = sinw * 0.70710678f; // slope S = 1
    const float beta = 2.0f * std::sqrt(A) * alpha;
    const float a0 = (A + 1.0f) - (A - 1.0f) * cosw + beta;
    const float invA0 = 1.0f / a0;
    trebleShelf_.b0 = A * ((A + 1.0f) + (A - 1.0f) * cosw + beta) * invA0;
    trebleShelf_.b1 = -2.0f * A * ((A - 1.0f) + (A + 1.0f) * cosw) * invA0;
    trebleShelf_.b2 = A * ((A + 1.0f) + (A - 1.0f) * cosw - beta) * invA0;
    trebleShelf_.a1 = 2.0f * ((A - 1.0f) - (A + 1.0f) * cosw) * invA0;
    trebleShelf_.a2 = ((A + 1.0f) - (A - 1.0f) * cosw - beta) * invA0;
}

void DspChain::reset() {
    hpfPrevX_ = 0.0f;
    hpfPrevY_ = 0.0f;
    lpfState_ = 0.0f;
    bassShelf_.clear();
    trebleShelf_.clear();
    gateEnv_ = 0.0f;
    gateGain_ = 1.0f;
    for (auto& comb : combs_) comb.clear();
    peakHold_.store(0.0f, std::memory_order_relaxed);
    rmsAccum_.store(0.0f, std::memory_order_relaxed);
    rmsCount_.store(0, std::memory_order_relaxed);
    clipFrames_.store(0, std::memory_order_relaxed);
    probeActive_ = false;
    probeRequested_.store(false, std::memory_order_relaxed);
    probeEmitRemaining_ = 0;
    probeElapsedSamples_ = 0;
    probeIgnoreSamples_ = 0;
    probePeakBefore_ = 0.0f;
}

void DspChain::setParams(const StageMicDspParams& params) {
    targetGainDb_.store(clampf(params.gainDb, 0.0f, 18.0f), std::memory_order_relaxed);
    targetGateDb_.store(clampf(params.gateDb, -60.0f, -18.0f), std::memory_order_relaxed);
    targetHpfHz_.store(clampf(params.hpfHz, 60.0f, 200.0f), std::memory_order_relaxed);
    targetReverbWet_.store(clampf(params.reverbWet, 0.0f, 0.65f), std::memory_order_relaxed);
    targetReverbDecay_.store(clampf(params.reverbDecay, 0.1f, 0.75f), std::memory_order_relaxed);
    targetBassDb_.store(clampf(params.bassDb, -8.0f, 8.0f), std::memory_order_relaxed);
    targetTrebleDb_.store(clampf(params.trebleDb, -8.0f, 8.0f), std::memory_order_relaxed);
    targetLimiterOn_.store(params.limiterOn ? 1 : 0, std::memory_order_relaxed);
}

void DspChain::triggerLagProbe() {
    lastLagMs_.store(-1.0f, std::memory_order_relaxed);
    probeRequested_.store(true, std::memory_order_release);
}

void DspChain::process(const float* inMono, float* outMono, int32_t frames) {
    const float hpfHz = targetHpfHz_.load(std::memory_order_relaxed);
    if (std::fabs(hpfHz - lastHpfHz_) > 0.5f) {
        updateHpfCoeff(hpfHz);
    }
    const float bassDb = targetBassDb_.load(std::memory_order_relaxed);
    if (std::fabs(bassDb - lastBassDb_) > 0.05f) {
        updateLowShelf(bassDb);
    }
    const float trebleDb = targetTrebleDb_.load(std::memory_order_relaxed);
    if (std::fabs(trebleDb - lastTrebleDb_) > 0.05f) {
        updateHighShelf(trebleDb);
    }

    const float targetGain = dbToLinear(targetGainDb_.load(std::memory_order_relaxed));
    const float gateThresh = dbToLinear(targetGateDb_.load(std::memory_order_relaxed));
    const float reverbWet = targetReverbWet_.load(std::memory_order_relaxed);
    const float reverbFeedback = clampf(targetReverbDecay_.load(std::memory_order_relaxed), 0.1f, 0.78f);
    const bool limiterOn = targetLimiterOn_.load(std::memory_order_relaxed) != 0;

    if (probeRequested_.exchange(false, std::memory_order_acquire)) {
        probeActive_ = true;
        probeEmitRemaining_ = static_cast<int32_t>(sampleRate_ * 0.004f); // 4 ms click
        probeElapsedSamples_ = 0;
        probeIgnoreSamples_ = static_cast<int32_t>(sampleRate_ * 0.008f); // skip first 8 ms crosstalk
        probePeakBefore_ = 0.0f;
    }

    float localPeak = 0.0f;
    float localSumSq = 0.0f;
    int32_t localClips = 0;

    for (int32_t i = 0; i < frames; ++i) {
        float raw = inMono[i];
        if (!std::isfinite(raw)) raw = 0.0f;

        // Round-trip latency probe detection on raw mic input
        if (probeActive_) {
            ++probeElapsedSamples_;
            const float absRaw = std::fabs(raw);
            if (probeElapsedSamples_ <= probeIgnoreSamples_) {
                if (absRaw > probePeakBefore_) probePeakBefore_ = absRaw;
            } else {
                const float detectThreshold = std::max(0.18f, probePeakBefore_ * 2.5f);
                if (absRaw >= detectThreshold) {
                    const float ms = (static_cast<float>(probeElapsedSamples_) / sampleRate_) * 1000.0f;
                    lastLagMs_.store(ms, std::memory_order_relaxed);
                    probeActive_ = false;
                } else if (probeElapsedSamples_ > static_cast<int32_t>(sampleRate_ * 0.75f)) {
                    // Timed out (750 ms) — speaker too quiet or too far away
                    lastLagMs_.store(-2.0f, std::memory_order_relaxed);
                    probeActive_ = false;
                }
            }
        }

        // 1. High-Pass Filter (cuts handling rumble & breath pops)
        const float hpfOut = hpfAlpha_ * (hpfPrevY_ + raw - hpfPrevX_);
        hpfPrevX_ = raw;
        hpfPrevY_ = hpfOut;

        // 2. Smooth Noise Gate
        const float absSample = std::fabs(hpfOut);
        if (absSample > gateEnv_) {
            gateEnv_ = gateAttackCoeff_ * gateEnv_ + (1.0f - gateAttackCoeff_) * absSample;
        } else {
            gateEnv_ = gateReleaseCoeff_ * gateEnv_ + (1.0f - gateReleaseCoeff_) * absSample;
        }
        const float desiredGate = (gateEnv_ >= gateThresh) ? 1.0f : kClosedGateFloor;
        const float gCoeff = (desiredGate > gateGain_) ? gateAttackCoeff_ : gateReleaseCoeff_;
        gateGain_ = gCoeff * gateGain_ + (1.0f - gCoeff) * desiredGate;

        // 3. Smoothed Mic Gain + Bass/Treble Shelving EQ
        currentGain_ += (targetGain - currentGain_) * 0.01f;
        float eqOut = hpfOut * gateGain_ * currentGain_;
        if (std::fabs(lastBassDb_) >= 0.05f) {
            eqOut = bassShelf_.process(eqOut);
        }
        if (std::fabs(lastTrebleDb_) >= 0.05f) {
            eqOut = trebleShelf_.process(eqOut);
        }
        const float dry = eqOut;

        // 4. Parallel Comb Karaoke Echo/Reverb
        float wet = 0.0f;
        if (reverbWet > 0.001f) {
            const float c0 = combs_[0].process(dry, reverbFeedback, 0.35f);
            const float c1 = combs_[1].process(dry, reverbFeedback * 0.96f, 0.40f);
            const float c2 = combs_[2].process(dry, reverbFeedback * 0.92f, 0.45f);
            wet = (c0 + c1 + c2) * 0.3333f;
        }
        float mixed = dry * (1.0f - reverbWet * 0.35f) + wet * reverbWet;

        // Gentle 1-pole anti-hiss low-pass filter (~7.5 kHz) to tame bright BT feedback ringing
        lpfState_ += lpfAlpha_ * (mixed - lpfState_);
        mixed = lpfState_;

        // Emit short probe chirp if requested (after DSP so it hits the speaker cleanly)
        if (probeEmitRemaining_ > 0) {
            const float phase = static_cast<float>(probeEmitRemaining_) * 0.45f;
            mixed = 0.78f * std::sin(phase);
            --probeEmitRemaining_;
        }

        // 5. Continuous C1-smooth soft limiter (zero step clicks, strictly bounded < 0.92)
        if (limiterOn) {
            const float absMix = std::fabs(mixed);
            if (absMix > kLimiterKnee) {
                const float sign = (mixed >= 0.0f) ? 1.0f : -1.0f;
                const float span = kLimiterCeiling - kLimiterKnee;
                const float excess = (absMix - kLimiterKnee) / span;
                mixed = sign * (kLimiterKnee + span * std::tanh(excess));
                if (absMix > 0.98f) ++localClips;
            }
        }

        if (!std::isfinite(mixed)) mixed = 0.0f;
        outMono[i] = mixed;

        const float absOut = std::fabs(mixed);
        if (absOut > localPeak) localPeak = absOut;
        localSumSq += mixed * mixed;
    }

    // Update atomic telemetry
    float prevPeak = peakHold_.load(std::memory_order_relaxed);
    if (localPeak > prevPeak) {
        peakHold_.store(localPeak, std::memory_order_relaxed);
    }
    rmsAccum_.store(rmsAccum_.load(std::memory_order_relaxed) + localSumSq, std::memory_order_relaxed);
    rmsCount_.store(rmsCount_.load(std::memory_order_relaxed) + frames, std::memory_order_relaxed);
    if (localClips > 0) {
        clipFrames_.store(clipFrames_.load(std::memory_order_relaxed) + localClips, std::memory_order_relaxed);
    }
}

void DspChain::pollTelemetry(StageMicTelemetry& out) {
    const float peak = peakHold_.exchange(0.0f, std::memory_order_relaxed);
    const float sumSq = rmsAccum_.exchange(0.0f, std::memory_order_relaxed);
    const int32_t count = rmsCount_.exchange(0, std::memory_order_relaxed);
    const int32_t clips = clipFrames_.exchange(0, std::memory_order_relaxed);

    const float rms = (count > 0) ? std::sqrt(sumSq / static_cast<float>(count)) : 0.0f;
    out.peakDb = linearToDb(peak);
    out.rmsDb = linearToDb(rms);
    out.clipped = (clips > 8) ? 1 : 0;
    out.lastLagMs = lastLagMs_.load(std::memory_order_relaxed);
}

} // namespace stagemic

// --- Pure C API exports ---
struct StageMicDsp {
    stagemic::DspChain chain;
    explicit StageMicDsp(float sr) : chain(sr) {}
};

extern "C" {

StageMicDsp* stagemic_dsp_create(float sampleRate) {
    return new StageMicDsp(sampleRate);
}

void stagemic_dsp_destroy(StageMicDsp* dsp) {
    delete dsp;
}

void stagemic_dsp_reset(StageMicDsp* dsp) {
    if (dsp) dsp->chain.reset();
}

void stagemic_dsp_set_params(StageMicDsp* dsp, const StageMicDspParams* params) {
    if (dsp && params) dsp->chain.setParams(*params);
}

void stagemic_dsp_process(StageMicDsp* dsp, const float* inMono, float* outMono, int32_t frames) {
    if (dsp && inMono && outMono && frames > 0) {
        dsp->chain.process(inMono, outMono, frames);
    }
}

void stagemic_dsp_trigger_lag_probe(StageMicDsp* dsp) {
    if (dsp) dsp->chain.triggerLagProbe();
}

void stagemic_dsp_poll_telemetry(StageMicDsp* dsp, StageMicTelemetry* out) {
    if (dsp && out) dsp->chain.pollTelemetry(*out);
}

} // extern "C"
