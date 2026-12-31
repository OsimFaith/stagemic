#include "OboeAudioEngine.h"
#include <android/log.h>
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>

#define LOG_TAG "StageMicOboe"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace stagemic {

namespace {
const char* apiToText(oboe::AudioApi api) {
    switch (api) {
        case oboe::AudioApi::AAudio: return "AAudio";
        case oboe::AudioApi::OpenSLES: return "OpenSLES";
        default: return "Unspecified";
    }
}

const char* formatToText(oboe::AudioFormat fmt) {
    switch (fmt) {
        case oboe::AudioFormat::Float: return "Float";
        case oboe::AudioFormat::I16: return "I16";
        case oboe::AudioFormat::I24: return "I24";
        case oboe::AudioFormat::I32: return "I32";
        default: return "Invalid";
    }
}

const char* sharingToText(oboe::SharingMode mode) {
    return (mode == oboe::SharingMode::Exclusive) ? "Exclusive" : "Shared";
}

const char* perfToText(oboe::PerformanceMode mode) {
    switch (mode) {
        case oboe::PerformanceMode::LowLatency: return "LowLatency";
        case oboe::PerformanceMode::PowerSaving: return "PowerSaving";
        default: return "None";
    }
}

const char* presetToText(oboe::InputPreset preset) {
    switch (preset) {
        case oboe::InputPreset::VoiceCommunication: return "VoiceComm";
        case oboe::InputPreset::VoiceRecognition: return "VoiceRecog";
        case oboe::InputPreset::Generic: return "Generic";
        case oboe::InputPreset::Camcorder: return "Camcorder";
        case oboe::InputPreset::Unprocessed: return "Unprocessed";
        default: return "Other";
    }
}

inline void updateAtomicMax(std::atomic<float>& target, float value) noexcept {
    float prev = target.load(std::memory_order_relaxed);
    while (value > prev &&
           !target.compare_exchange_weak(prev, value, std::memory_order_relaxed, std::memory_order_relaxed)) {
    }
}

std::string describeStream(const char* label, const std::shared_ptr<oboe::AudioStream>& s) {
    if (!s) return std::string(label) + "=null";
    char buf[256];
    std::snprintf(
            buf,
            sizeof(buf),
            "%s{api=%s fmt=%s ch=%d sr=%d share=%s perf=%s burst=%d buf=%d cap=%d dev=%d sess=%d%s}",
            label,
            apiToText(s->getAudioApi()),
            formatToText(s->getFormat()),
            s->getChannelCount(),
            s->getSampleRate(),
            sharingToText(s->getSharingMode()),
            perfToText(s->getPerformanceMode()),
            s->getFramesPerBurst(),
            s->getBufferSizeInFrames(),
            s->getBufferCapacityInFrames(),
            s->getDeviceId(),
            static_cast<int32_t>(s->getSessionId()),
            (s->getDirection() == oboe::Direction::Input)
                    ? (std::string(" preset=") + presetToText(s->getInputPreset())).c_str()
                    : "");
    return std::string(buf);
}
} // namespace

OboeAudioEngine::OboeAudioEngine()
    : inputCallback_(std::make_unique<InputCallback>(*this)),
      outputCallback_(std::make_unique<OutputCallback>(*this)),
      errorCallback_(std::make_unique<ErrorCallback>(*this)),
      inputScratch_(kMaxScratchFrames, 0.0f),
      scratchIn_(kMaxScratchFrames, 0.0f),
      scratchOut_(kMaxScratchFrames, 0.0f) {
    dsp_ = stagemic_dsp_create(48000.0f);
    stagemic_dsp_set_params(dsp_, &cachedParams_);
}

OboeAudioEngine::~OboeAudioEngine() {
    stop();
    std::lock_guard<std::mutex> lock(lifecycleMutex_);
    if (dsp_) {
        stagemic_dsp_destroy(dsp_);
        dsp_ = nullptr;
    }
}

void OboeAudioEngine::resetDiagnostics() noexcept {
    inCbCount_.store(0, std::memory_order_relaxed);
    outCbCount_.store(0, std::memory_order_relaxed);
    inFramesTotal_.store(0, std::memory_order_relaxed);
    inZeroCbCount_.store(0, std::memory_order_relaxed);
    inLastPeak_.store(0.0f, std::memory_order_relaxed);
    inPeakSinceStart_.store(0.0f, std::memory_order_relaxed);
    underrunFrames_.store(0, std::memory_order_relaxed);
    overrunDrops_.store(0, std::memory_order_relaxed);
    lastError_.store(0, std::memory_order_relaxed);
    errorStreamDir_.store(0, std::memory_order_relaxed);
    restartRequested_.store(false, std::memory_order_release);
    preRollDone_.store(false, std::memory_order_relaxed);
}

bool OboeAudioEngine::start(int32_t safetyFadeMs, bool useVoiceCommPreset, int32_t inputDeviceId) {
    std::lock_guard<std::mutex> lock(lifecycleMutex_);
    closeStreamsLocked();
    ringBuffer_.clear();
    resetDiagnostics();

    // 1. Open output stream first (USAGE_MEDIA — mixes cleanly with YouTube, zero focus theft).
    //    Enable Oboe conversion helpers so BT A2DP / OpenSL ES fallbacks work cleanly.
    struct OutAttempt {
        oboe::AudioApi api;
        oboe::PerformanceMode perf;
        oboe::AudioFormat fmt;
    };
    const OutAttempt outAttempts[] = {
        { oboe::AudioApi::AAudio,   oboe::PerformanceMode::LowLatency, oboe::AudioFormat::Float },
        { oboe::AudioApi::AAudio,   oboe::PerformanceMode::None,       oboe::AudioFormat::Float },
        { oboe::AudioApi::AAudio,   oboe::PerformanceMode::None,       oboe::AudioFormat::I16   },
        { oboe::AudioApi::OpenSLES, oboe::PerformanceMode::None,       oboe::AudioFormat::I16   },
    };

    oboe::Result res = oboe::Result::ErrorInternal;
    for (const auto& attempt : outAttempts) {
        oboe::AudioStreamBuilder outBuilder;
        outBuilder.setDirection(oboe::Direction::Output)
                ->setAudioApi(attempt.api)
                ->setPerformanceMode(attempt.perf)
                ->setSharingMode(oboe::SharingMode::Shared)
                ->setFormat(attempt.fmt)
                ->setChannelCount(oboe::ChannelCount::Stereo)
                ->setUsage(oboe::Usage::Media)
                ->setContentType(oboe::ContentType::Music)
                ->setFormatConversionAllowed(true)
                ->setChannelConversionAllowed(true)
                ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium)
                ->setDataCallback(outputCallback_.get())
                ->setErrorCallback(errorCallback_.get());

        res = outBuilder.openStream(outputStream_);
        if (res == oboe::Result::OK && outputStream_) {
            const oboe::AudioFormat actualFmt = outputStream_->getFormat();
            if (actualFmt == oboe::AudioFormat::Float || actualFmt == oboe::AudioFormat::I16) {
                break;
            }
            LOGE("Unsupported output format %s, retrying...", formatToText(actualFmt));
            outputStream_->close();
            outputStream_.reset();
            res = oboe::Result::ErrorInvalidFormat;
        } else {
            LOGE("Output open attempt (%s, %s, %s) failed: %s",
                 apiToText(attempt.api),
                 perfToText(attempt.perf),
                 formatToText(attempt.fmt),
                 oboe::convertToText(res));
        }
    }

    if (res != oboe::Result::OK || !outputStream_) {
        LOGE("Failed to open output stream: %s", oboe::convertToText(res));
        {
            std::lock_guard<std::mutex> infoLock(infoMutex_);
            streamSummary_ = std::string("out_open_failed:") + oboe::convertToText(res);
        }
        closeStreamsLocked();
        return false;
    }

    const int32_t sampleRate = outputStream_->getSampleRate();
    const int32_t framesPerBurst = std::max<int32_t>(64, outputStream_->getFramesPerBurst());
    const int32_t desiredBufFrames =
            (outputStream_->getPerformanceMode() == oboe::PerformanceMode::LowLatency)
                    ? framesPerBurst * 2
                    : framesPerBurst * 4;
    const auto bufRes = outputStream_->setBufferSizeInFrames(desiredBufFrames);
    if (!bufRes) {
        LOGE("outputStream->setBufferSizeInFrames(%d) failed: %s",
             desiredBufFrames,
             oboe::convertToText(bufRes.error()));
    } else if (bufRes.value() != desiredBufFrames) {
        LOGW("outputStream buffer clamped: requested=%d actual=%d", desiredBufFrames, bufRes.value());
    }

    outputIsFloat_.store(outputStream_->getFormat() == oboe::AudioFormat::Float, std::memory_order_relaxed);

    // Recreate DSP core at exact output sample rate (streams are stopped here)
    if (dsp_) stagemic_dsp_destroy(dsp_);
    dsp_ = stagemic_dsp_create(static_cast<float>(sampleRate));
    stagemic_dsp_set_params(dsp_, &cachedParams_);

    // 2. Open microphone input stream matching output sample rate.
    //    Avoid PerformanceMode::LowLatency on input to prevent AAudio MMAP_NOIRQ silent capture
    //    on Huawei EMUI (mmap_policy=2) and Xiaomi HALs; keep OpenSLES fallback as guaranteed non-MMAP path.
    const oboe::InputPreset primaryPreset = useVoiceCommPreset
            ? oboe::InputPreset::VoiceCommunication
            : oboe::InputPreset::Generic;
    const oboe::SessionId primarySession = useVoiceCommPreset
            ? oboe::SessionId::Allocate
            : oboe::SessionId::None;

    struct InAttempt {
        oboe::AudioApi api;
        oboe::PerformanceMode perf;
        oboe::AudioFormat fmt;
        oboe::InputPreset preset;
        oboe::SessionId session;
    };
    const InAttempt inAttempts[] = {
        { oboe::AudioApi::AAudio,   oboe::PerformanceMode::None, oboe::AudioFormat::Float, primaryPreset,                 primarySession },
        { oboe::AudioApi::AAudio,   oboe::PerformanceMode::None, oboe::AudioFormat::I16,   oboe::InputPreset::Generic,    oboe::SessionId::None },
        { oboe::AudioApi::OpenSLES, oboe::PerformanceMode::None, oboe::AudioFormat::I16,   oboe::InputPreset::Generic,    oboe::SessionId::None },
        { oboe::AudioApi::AAudio,   oboe::PerformanceMode::None, oboe::AudioFormat::I16,   oboe::InputPreset::Unprocessed, oboe::SessionId::None },
    };

    auto tryOpenInput = [&](int32_t devId) -> oboe::Result {
        oboe::Result openRes = oboe::Result::ErrorInternal;
        for (const auto& attempt : inAttempts) {
            oboe::AudioStreamBuilder inBuilder;
            inBuilder.setDirection(oboe::Direction::Input)
                    ->setAudioApi(attempt.api)
                    ->setPerformanceMode(attempt.perf)
                    ->setSharingMode(oboe::SharingMode::Shared)
                    ->setFormat(attempt.fmt)
                    ->setChannelCount(oboe::ChannelCount::Mono)
                    ->setSampleRate(sampleRate)
                    ->setInputPreset(attempt.preset)
                    ->setSessionId(attempt.session)
                    ->setFormatConversionAllowed(true)
                    ->setChannelConversionAllowed(true)
                    ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium)
                    ->setDataCallback(inputCallback_.get())
                    ->setErrorCallback(errorCallback_.get());
            if (devId > 0) {
                inBuilder.setDeviceId(devId);
            }

            openRes = inBuilder.openStream(inputStream_);
            if (openRes == oboe::Result::OK && inputStream_) {
                const oboe::AudioFormat actualFmt = inputStream_->getFormat();
                if (actualFmt == oboe::AudioFormat::Float || actualFmt == oboe::AudioFormat::I16) {
                    return oboe::Result::OK;
                }
                LOGE("Unsupported input format %s, retrying...", formatToText(actualFmt));
                inputStream_->close();
                inputStream_.reset();
                openRes = oboe::Result::ErrorInvalidFormat;
            } else {
                LOGE("Input open attempt (%s, %s, %s, %s, sess=%d, dev=%d) failed: %s",
                     apiToText(attempt.api),
                     perfToText(attempt.perf),
                     formatToText(attempt.fmt),
                     presetToText(attempt.preset),
                     static_cast<int32_t>(attempt.session),
                     devId,
                     oboe::convertToText(openRes));
            }
        }
        return openRes;
    };

    res = (inputDeviceId > 0) ? tryOpenInput(inputDeviceId) : tryOpenInput(oboe::kUnspecified);
    if ((res != oboe::Result::OK || !inputStream_) && inputDeviceId > 0) {
        LOGW("Pinned input device %d failed (%s); retrying with kUnspecified",
             inputDeviceId,
             oboe::convertToText(res));
        res = tryOpenInput(oboe::kUnspecified);
    }

    if (res != oboe::Result::OK || !inputStream_) {
        LOGE("Failed to open input stream: %s", oboe::convertToText(res));
        {
            std::lock_guard<std::mutex> infoLock(infoMutex_);
            streamSummary_ = std::string("in_open_failed:") + oboe::convertToText(res);
        }
        closeStreamsLocked();
        return false;
    }

    const int32_t inSampleRate = inputStream_->getSampleRate();
    const int32_t inChannels = std::max<int32_t>(1, inputStream_->getChannelCount());
    const bool inIsFloat = (inputStream_->getFormat() == oboe::AudioFormat::Float);
    if (inSampleRate != sampleRate) {
        LOGE("Sample rate mismatch! IN=%d Hz vs OUT=%d Hz", inSampleRate, sampleRate);
    }

    // Request a tighter input buffer (e.g. 2 bursts instead of 3) to trim software latency
    // while keeping non-MMAP Shared mode untouched.
    const int32_t inBurst = std::max<int32_t>(64, inputStream_->getFramesPerBurst());
    const int32_t desiredInBuf = std::max<int32_t>(128, inBurst * 2);
    const auto inBufRes = inputStream_->setBufferSizeInFrames(desiredInBuf);
    if (!inBufRes) {
        LOGW("inputStream->setBufferSizeInFrames(%d) failed: %s",
             desiredInBuf,
             oboe::convertToText(inBufRes.error()));
    } else {
        LOGW("inputStream buffer tuned: burst=%d requested=%d actual=%d",
             inBurst,
             desiredInBuf,
             inBufRes.value());
    }

    // Scale ring-buffer pre-roll and drift thresholds from actual hardware bursts
    // so large input bursts (e.g. 960 frames on Redmi Note 11) never thrash trim -> underrun.
    const size_t safeMaxRb = ringBuffer_.capacity() / 2;
    const size_t preRoll = std::min(safeMaxRb, std::max<size_t>(320, static_cast<size_t>(inBurst)));
    const size_t rbTarget = std::min(safeMaxRb, std::max<size_t>(512, static_cast<size_t>(inBurst)));
    const size_t rbMax = std::min(
            ringBuffer_.capacity() - 1024,
            std::max<size_t>(1408, static_cast<size_t>(inBurst) * 2 + static_cast<size_t>(framesPerBurst)));
    const size_t finalRbMax = std::max(rbTarget + 1, rbMax);
    preRollFrames_.store(preRoll, std::memory_order_relaxed);
    targetRbFrames_.store(rbTarget, std::memory_order_relaxed);
    maxTargetRbFrames_.store(finalRbMax, std::memory_order_relaxed);

    inputChannelCount_.store(inChannels, std::memory_order_relaxed);
    inputIsFloat_.store(inIsFloat, std::memory_order_relaxed);
    inputSessionId_.store(std::max<int32_t>(0, static_cast<int32_t>(inputStream_->getSessionId())), std::memory_order_relaxed);

    const int32_t clampedFadeMs = std::max(0, std::min(5000, safetyFadeMs));
    fadeTotalSamples_.store(static_cast<int32_t>((static_cast<int64_t>(sampleRate) * clampedFadeMs) / 1000), std::memory_order_relaxed);
    fadeElapsedSamples_.store(0, std::memory_order_relaxed);
    muted_.store(false, std::memory_order_relaxed);

    res = inputStream_->requestStart();
    if (res != oboe::Result::OK) {
        LOGE("Failed to start input stream: %s", oboe::convertToText(res));
        {
            std::lock_guard<std::mutex> infoLock(infoMutex_);
            streamSummary_ = std::string("in_start_failed:") + oboe::convertToText(res);
        }
        closeStreamsLocked();
        return false;
    }

    res = outputStream_->requestStart();
    if (res != oboe::Result::OK) {
        LOGE("Failed to start output stream: %s", oboe::convertToText(res));
        {
            std::lock_guard<std::mutex> infoLock(infoMutex_);
            streamSummary_ = std::string("out_start_failed:") + oboe::convertToText(res);
        }
        closeStreamsLocked();
        return false;
    }

    running_.store(true, std::memory_order_release);

    char tuningBuf[128];
    std::snprintf(
            tuningBuf,
            sizeof(tuningBuf),
            " reqInDev=%d actualInDev=%d preRoll=%zu rbTarget=%zu rbMax=%zu",
            inputDeviceId,
            inputStream_->getDeviceId(),
            preRoll,
            rbTarget,
            finalRbMax);
    const std::string summary =
            describeStream("IN", inputStream_) + " " + describeStream("OUT", outputStream_) + tuningBuf;
    {
        std::lock_guard<std::mutex> infoLock(infoMutex_);
        streamSummary_ = summary;
    }
    LOGW("StageMic Oboe engine started: %s", summary.c_str());
    return true;
}

void OboeAudioEngine::stop() {
    std::lock_guard<std::mutex> lock(lifecycleMutex_);
    closeStreamsLocked();
}

void OboeAudioEngine::closeStreamsLocked() {
    running_.store(false, std::memory_order_release);
    if (inputStream_) {
        inputStream_->stop();
        inputStream_->close();
        inputStream_.reset();
    }
    if (outputStream_) {
        outputStream_->stop();
        outputStream_->close();
        outputStream_.reset();
    }
    inputSessionId_.store(0, std::memory_order_relaxed);
    preRollDone_.store(false, std::memory_order_relaxed);
    ringBuffer_.clear();
    if (dsp_) stagemic_dsp_reset(dsp_);
}

void OboeAudioEngine::setMuted(bool muted) {
    muted_.store(muted, std::memory_order_relaxed);
}

void OboeAudioEngine::setParams(const StageMicDspParams& params) {
    std::lock_guard<std::mutex> lock(lifecycleMutex_);
    cachedParams_ = params;
    if (dsp_) stagemic_dsp_set_params(dsp_, &params);
}

void OboeAudioEngine::triggerLagProbe() {
    std::lock_guard<std::mutex> lock(lifecycleMutex_);
    if (dsp_) stagemic_dsp_trigger_lag_probe(dsp_);
}

void OboeAudioEngine::pollTelemetry(StageMicTelemetry& out) {
    std::lock_guard<std::mutex> lock(lifecycleMutex_);
    if (dsp_) {
        stagemic_dsp_poll_telemetry(dsp_, &out);
    } else {
        out = { -90.0f, -90.0f, 0, -1.0f };
    }
}

std::string OboeAudioEngine::getStreamInfo() const {
    std::string summary;
    {
        std::lock_guard<std::mutex> infoLock(infoMutex_);
        summary = streamSummary_;
    }

    const int32_t errCode = lastError_.load(std::memory_order_relaxed);
    const int32_t errDir = errorStreamDir_.load(std::memory_order_relaxed);
    const char* errDirStr = (errDir == 1) ? "IN" : (errDir == 2 ? "OUT" : "NONE");

    char tail[320];
    std::snprintf(
            tail,
            sizeof(tail),
            " | run=%d mute=%d restart=%d inCb=%lld inZero=%lld inFrames=%lld inLast=%.4f inPeak=%.4f outCb=%lld rb=%zu xrunIn=%lld xrunOut=%lld err=%s:%s",
            running_.load(std::memory_order_acquire) ? 1 : 0,
            muted_.load(std::memory_order_relaxed) ? 1 : 0,
            restartRequested_.load(std::memory_order_relaxed) ? 1 : 0,
            static_cast<long long>(inCbCount_.load(std::memory_order_relaxed)),
            static_cast<long long>(inZeroCbCount_.load(std::memory_order_relaxed)),
            static_cast<long long>(inFramesTotal_.load(std::memory_order_relaxed)),
            inLastPeak_.load(std::memory_order_relaxed),
            inPeakSinceStart_.load(std::memory_order_relaxed),
            static_cast<long long>(outCbCount_.load(std::memory_order_relaxed)),
            ringBuffer_.available(),
            static_cast<long long>(overrunDrops_.load(std::memory_order_relaxed)),
            static_cast<long long>(underrunFrames_.load(std::memory_order_relaxed)),
            errDirStr,
            (errCode == 0) ? "OK" : oboe::convertToText(static_cast<oboe::Result>(errCode)));
    return summary + tail;
}

oboe::DataCallbackResult OboeAudioEngine::InputCallback::onAudioReady(
        oboe::AudioStream* /*stream*/,
        void* audioData,
        int32_t numFrames) {
    if (!audioData || numFrames <= 0) {
        return oboe::DataCallbackResult::Continue;
    }

    const int32_t channels = owner_.inputChannelCount_.load(std::memory_order_relaxed);
    const bool isFloat = owner_.inputIsFloat_.load(std::memory_order_relaxed);
    const float invChannels = 1.0f / static_cast<float>(channels);

    float maxAbs = 0.0f;
    int64_t dropped = 0;

    if (isFloat && channels == 1) {
        const auto* samples = static_cast<const float*>(audioData);
        for (int32_t i = 0; i < numFrames; ++i) {
            const float a = std::fabs(samples[i]);
            if (a > maxAbs) maxAbs = a;
        }
        const size_t pushed = owner_.ringBuffer_.pushBulk(samples, static_cast<size_t>(numFrames));
        if (pushed < static_cast<size_t>(numFrames)) {
            dropped = static_cast<int64_t>(static_cast<size_t>(numFrames) - pushed);
        }
    } else {
        int32_t remaining = numFrames;
        int32_t offset = 0;
        while (remaining > 0) {
            const int32_t chunk = std::min(remaining, kMaxScratchFrames);
            if (isFloat) {
                const auto* samples = static_cast<const float*>(audioData);
                for (int32_t i = 0; i < chunk; ++i) {
                    const int32_t base = (offset + i) * channels;
                    float sum = 0.0f;
                    for (int32_t ch = 0; ch < channels; ++ch) {
                        sum += samples[base + ch];
                    }
                    const float mono = sum * invChannels;
                    owner_.inputScratch_[i] = mono;
                    const float a = std::fabs(mono);
                    if (a > maxAbs) maxAbs = a;
                }
            } else {
                const auto* samples = static_cast<const int16_t*>(audioData);
                constexpr float kInvI16 = 1.0f / 32768.0f;
                for (int32_t i = 0; i < chunk; ++i) {
                    const int32_t base = (offset + i) * channels;
                    float sum = 0.0f;
                    for (int32_t ch = 0; ch < channels; ++ch) {
                        sum += static_cast<float>(samples[base + ch]) * kInvI16;
                    }
                    const float mono = sum * invChannels;
                    owner_.inputScratch_[i] = mono;
                    const float a = std::fabs(mono);
                    if (a > maxAbs) maxAbs = a;
                }
            }

            const size_t pushed = owner_.ringBuffer_.pushBulk(owner_.inputScratch_.data(), static_cast<size_t>(chunk));
            if (pushed < static_cast<size_t>(chunk)) {
                dropped += static_cast<int64_t>(static_cast<size_t>(chunk) - pushed);
            }
            offset += chunk;
            remaining -= chunk;
        }
    }

    owner_.inCbCount_.fetch_add(1, std::memory_order_relaxed);
    owner_.inFramesTotal_.fetch_add(numFrames, std::memory_order_relaxed);
    owner_.inLastPeak_.store(maxAbs, std::memory_order_relaxed);
    updateAtomicMax(owner_.inPeakSinceStart_, maxAbs);
    if (maxAbs < 1e-6f) {
        owner_.inZeroCbCount_.fetch_add(1, std::memory_order_relaxed);
    }
    if (dropped > 0) {
        owner_.overrunDrops_.fetch_add(dropped, std::memory_order_relaxed);
    }
    return oboe::DataCallbackResult::Continue;
}

oboe::DataCallbackResult OboeAudioEngine::OutputCallback::onAudioReady(
        oboe::AudioStream* stream,
        void* audioData,
        int32_t numFrames) {
    if (!audioData || numFrames <= 0) {
        return oboe::DataCallbackResult::Continue;
    }

    owner_.outCbCount_.fetch_add(1, std::memory_order_relaxed);
    const int32_t channels = std::max<int32_t>(1, stream->getChannelCount());
    const bool isFloat = owner_.outputIsFloat_.load(std::memory_order_relaxed);

    if (owner_.muted_.load(std::memory_order_relaxed) || !owner_.dsp_) {
        const size_t totalSamples = static_cast<size_t>(numFrames) * static_cast<size_t>(channels);
        std::memset(audioData, 0, totalSamples * (isFloat ? sizeof(float) : sizeof(int16_t)));
        // Drain FIFO so unmuting doesn't replay stale audio
        float discard = 0.0f;
        for (int32_t i = 0; i < numFrames; ++i) {
            if (!owner_.ringBuffer_.pop(discard)) break;
        }
        return oboe::DataCallbackResult::Continue;
    }

    if (!owner_.preRollDone_.load(std::memory_order_relaxed)) {
        if (owner_.ringBuffer_.available() < owner_.preRollFrames_.load(std::memory_order_relaxed)) {
            const size_t totalSamples = static_cast<size_t>(numFrames) * static_cast<size_t>(channels);
            std::memset(audioData, 0, totalSamples * (isFloat ? sizeof(float) : sizeof(int16_t)));
            return oboe::DataCallbackResult::Continue;
        }
        owner_.preRollDone_.store(true, std::memory_order_relaxed);
    }

    // Drift cap: OutputCallback is the sole consumer, so discarding excess oldest frames is SPSC-safe.
    const size_t maxRb = owner_.maxTargetRbFrames_.load(std::memory_order_relaxed);
    const size_t targetRb = owner_.targetRbFrames_.load(std::memory_order_relaxed);
    const size_t avail = owner_.ringBuffer_.available();
    if (avail > maxRb) {
        size_t toDrop = avail - targetRb;
        int64_t dropped = 0;
        float discard = 0.0f;
        while (toDrop > 0 && owner_.ringBuffer_.pop(discard)) {
            --toDrop;
            ++dropped;
        }
        if (dropped > 0) {
            owner_.overrunDrops_.fetch_add(dropped, std::memory_order_relaxed);
        }
    }

    int32_t remaining = numFrames;
    int32_t offset = 0;
    int64_t underruns = 0;
    const int32_t fadeTotal = owner_.fadeTotalSamples_.load(std::memory_order_relaxed);
    int32_t fadeElapsed = owner_.fadeElapsedSamples_.load(std::memory_order_relaxed);

    while (remaining > 0) {
        const int32_t chunk = std::min(remaining, kMaxScratchFrames);
        for (int32_t i = 0; i < chunk; ++i) {
            float sample = 0.0f;
            if (!owner_.ringBuffer_.pop(sample)) {
                ++underruns;
            }
            owner_.scratchIn_[i] = sample;
        }

        stagemic_dsp_process(owner_.dsp_, owner_.scratchIn_.data(), owner_.scratchOut_.data(), chunk);

        if (isFloat) {
            auto* out = static_cast<float*>(audioData);
            for (int32_t i = 0; i < chunk; ++i) {
                float s = owner_.scratchOut_[i];
                if (fadeTotal > 0 && fadeElapsed < fadeTotal) {
                    const float ramp = static_cast<float>(fadeElapsed) / static_cast<float>(fadeTotal);
                    s *= ramp * ramp; // smooth equal-power-like fade-in
                    ++fadeElapsed;
                }
                const int32_t frameIdx = (offset + i) * channels;
                for (int32_t ch = 0; ch < channels; ++ch) {
                    out[frameIdx + ch] = s;
                }
            }
        } else {
            auto* out = static_cast<int16_t*>(audioData);
            for (int32_t i = 0; i < chunk; ++i) {
                float s = owner_.scratchOut_[i];
                if (fadeTotal > 0 && fadeElapsed < fadeTotal) {
                    const float ramp = static_cast<float>(fadeElapsed) / static_cast<float>(fadeTotal);
                    s *= ramp * ramp;
                    ++fadeElapsed;
                }
                const float clamped = std::max(-1.0f, std::min(1.0f, s));
                const auto pcm = static_cast<int16_t>(clamped * 32767.0f);
                const int32_t frameIdx = (offset + i) * channels;
                for (int32_t ch = 0; ch < channels; ++ch) {
                    out[frameIdx + ch] = pcm;
                }
            }
        }

        offset += chunk;
        remaining -= chunk;
    }

    if (underruns > 0) {
        owner_.underrunFrames_.fetch_add(underruns, std::memory_order_relaxed);
    }
    owner_.fadeElapsedSamples_.store(fadeElapsed, std::memory_order_relaxed);
    return oboe::DataCallbackResult::Continue;
}

void OboeAudioEngine::ErrorCallback::onErrorAfterClose(oboe::AudioStream* stream, oboe::Result error) {
    const bool isInput = (stream != nullptr && stream->getDirection() == oboe::Direction::Input);
    LOGE("Oboe %s stream closed with error: %s",
         isInput ? "INPUT" : "OUTPUT",
         oboe::convertToText(error));
    owner_.errorStreamDir_.store(isInput ? 1 : 2, std::memory_order_relaxed);
    owner_.lastError_.store(static_cast<int32_t>(error), std::memory_order_relaxed);
    owner_.running_.store(false, std::memory_order_release);
    if (error == oboe::Result::ErrorDisconnected) {
        owner_.restartRequested_.store(true, std::memory_order_release);
    }
}

} // namespace stagemic
