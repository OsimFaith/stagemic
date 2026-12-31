#pragma once
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct StageMicDsp StageMicDsp;

typedef struct {
    float gainDb;        // 0.0f .. 18.0f
    float gateDb;        // -60.0f .. -18.0f
    float hpfHz;         // 60.0f .. 200.0f
    float reverbWet;     // 0.0f .. 0.65f
    float reverbDecay;   // 0.1f .. 0.75f
    float bassDb;        // -8.0f .. +8.0f (low-shelf @ 250 Hz)
    float trebleDb;      // -8.0f .. +8.0f (high-shelf @ 4000 Hz)
    int32_t limiterOn;   // 0 or 1
} StageMicDspParams;

typedef struct {
    float peakDb;        // -90.0f .. 0.0f
    float rmsDb;         // -90.0f .. 0.0f
    int32_t clipped;     // 1 if limiter engaged strongly recently
    float lastLagMs;     // -1.0f if no test completed yet
} StageMicTelemetry;

StageMicDsp* stagemic_dsp_create(float sampleRate);
void stagemic_dsp_destroy(StageMicDsp* dsp);
void stagemic_dsp_reset(StageMicDsp* dsp);
void stagemic_dsp_set_params(StageMicDsp* dsp, const StageMicDspParams* params);
void stagemic_dsp_process(StageMicDsp* dsp, const float* inMono, float* outMono, int32_t frames);
void stagemic_dsp_trigger_lag_probe(StageMicDsp* dsp);
void stagemic_dsp_poll_telemetry(StageMicDsp* dsp, StageMicTelemetry* out);

#ifdef __cplusplus
}
#endif
