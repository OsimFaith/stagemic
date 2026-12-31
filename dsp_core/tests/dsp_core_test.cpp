#include "stagemic_dsp.h"
#include "SpscRingBuffer.h"
#include <cassert>
#include <cmath>
#include <cstdio>
#include <vector>

static void testRingBuffer() {
    stagemic::SpscRingBuffer rb(8);
    assert(rb.available() == 0);
    for (int i = 0; i < 7; ++i) {
        assert(rb.push(static_cast<float>(i)));
    }
    assert(!rb.push(99.0f)); // full (power-of-two capacity keeps 1 sentinel slot)
    for (int i = 0; i < 7; ++i) {
        float v = -1.0f;
        assert(rb.pop(v));
        assert(std::fabs(v - static_cast<float>(i)) < 1e-6f);
    }
    float empty = 0.0f;
    assert(!rb.pop(empty));
    std::printf("[PASS] SpscRingBuffer\n");
}

static void testNoiseGateAndLimiter() {
    const float sr = 48000.0f;
    StageMicDsp* dsp = stagemic_dsp_create(sr);
    StageMicDspParams params{ 6.0f, -30.0f, 100.0f, 0.25f, 0.4f, 0.0f, 0.0f, 1 };
    stagemic_dsp_set_params(dsp, &params);

    const int n = 4800; // 100 ms
    std::vector<float> quiet(n, 0.001f); // -60 dB (below gate)
    std::vector<float> loud(n, 0.0f);
    std::vector<float> out(n, 0.0f);

    // Let gate settle on quiet signal
    stagemic_dsp_process(dsp, quiet.data(), out.data(), n);
    stagemic_dsp_process(dsp, quiet.data(), out.data(), n);
    float maxQuiet = 0.0f;
    for (float s : out) maxQuiet = std::max(maxQuiet, std::fabs(s));
    assert(maxQuiet < 0.02f);

    // Loud 440 Hz sine exceeding ceiling — soft limiter must cap safely <= 0.96
    for (int i = 0; i < n; ++i) {
        loud[i] = 0.95f * std::sin(2.0f * 3.14159265f * 440.0f * i / sr);
    }
    stagemic_dsp_process(dsp, loud.data(), out.data(), n);
    float maxLoud = 0.0f;
    for (float s : out) {
        assert(std::isfinite(s));
        maxLoud = std::max(maxLoud, std::fabs(s));
    }
    assert(maxLoud <= 0.96f);
    assert(maxLoud > 0.5f);

    StageMicTelemetry tel{};
    stagemic_dsp_poll_telemetry(dsp, &tel);
    assert(tel.peakDb <= 0.0f && tel.peakDb > -10.0f);
    assert(tel.clipped == 1);

    stagemic_dsp_destroy(dsp);
    std::printf("[PASS] NoiseGate + Limiter + Telemetry (maxQuiet=%.5f, maxLoud=%.3f)\n", maxQuiet, maxLoud);
}

static void testReverbTailStability() {
    const float sr = 48000.0f;
    StageMicDsp* dsp = stagemic_dsp_create(sr);
    StageMicDspParams params{ 0.0f, -60.0f, 80.0f, 0.55f, 0.65f, 3.0f, -2.0f, 1 };
    stagemic_dsp_set_params(dsp, &params);

    std::vector<float> impulse(256, 0.0f);
    impulse[0] = 0.8f;
    std::vector<float> out(256, 0.0f);
    stagemic_dsp_process(dsp, impulse.data(), out.data(), 256);

    std::vector<float> silence(4800, 0.0f);
    std::vector<float> tail(4800, 0.0f);
    // Skip past shortest delay (29.7 ms ~ 1425 samples) and verify reverb ring-out
    stagemic_dsp_process(dsp, silence.data(), tail.data(), 4800);
    float tailEnergy = 0.0f;
    for (float s : tail) {
        assert(std::isfinite(s));
        tailEnergy += std::fabs(s);
    }
    assert(tailEnergy > 0.01f); // reverb tail must be present

    stagemic_dsp_destroy(dsp);
    std::printf("[PASS] ReverbTailStability (tailEnergy=%.3f)\n", tailEnergy);
}

int main() {
    testRingBuffer();
    testNoiseGateAndLimiter();
    testReverbTailStability();
    std::printf("ALL DSP TESTS PASSED\n");
    return 0;
}
