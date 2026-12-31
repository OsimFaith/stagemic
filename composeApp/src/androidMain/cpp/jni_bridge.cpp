#include <jni.h>
#include "OboeAudioEngine.h"

namespace {
stagemic::OboeAudioEngine gEngine;
}

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_bona_stagemic_audio_NativeAudioBridge_nativeStart(
        JNIEnv* /*env*/,
        jobject /*thiz*/,
        jint safetyFadeMs,
        jboolean useVoiceCommPreset,
        jint inputDeviceId) {
    return gEngine.start(safetyFadeMs, useVoiceCommPreset == JNI_TRUE, inputDeviceId) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_bona_stagemic_audio_NativeAudioBridge_nativeStop(
        JNIEnv* /*env*/,
        jobject /*thiz*/) {
    gEngine.stop();
}

JNIEXPORT void JNICALL
Java_com_bona_stagemic_audio_NativeAudioBridge_nativeSetMuted(
        JNIEnv* /*env*/,
        jobject /*thiz*/,
        jboolean muted) {
    gEngine.setMuted(muted == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_bona_stagemic_audio_NativeAudioBridge_nativeSetParams(
        JNIEnv* /*env*/,
        jobject /*thiz*/,
        jfloat gainDb,
        jfloat gateDb,
        jfloat hpfHz,
        jfloat reverbWet,
        jfloat reverbDecay,
        jfloat bassDb,
        jfloat trebleDb,
        jboolean limiterOn) {
    StageMicDspParams params{};
    params.gainDb = gainDb;
    params.gateDb = gateDb;
    params.hpfHz = hpfHz;
    params.reverbWet = reverbWet;
    params.reverbDecay = reverbDecay;
    params.bassDb = bassDb;
    params.trebleDb = trebleDb;
    params.limiterOn = (limiterOn == JNI_TRUE) ? 1 : 0;
    gEngine.setParams(params);
}

JNIEXPORT void JNICALL
Java_com_bona_stagemic_audio_NativeAudioBridge_nativeTriggerLagProbe(
        JNIEnv* /*env*/,
        jobject /*thiz*/) {
    gEngine.triggerLagProbe();
}

JNIEXPORT jint JNICALL
Java_com_bona_stagemic_audio_NativeAudioBridge_nativeGetInputSessionId(
        JNIEnv* /*env*/,
        jobject /*thiz*/) {
    return gEngine.getInputSessionId();
}

JNIEXPORT jfloatArray JNICALL
Java_com_bona_stagemic_audio_NativeAudioBridge_nativePollTelemetry(
        JNIEnv* env,
        jobject /*thiz*/) {
    StageMicTelemetry tel{};
    gEngine.pollTelemetry(tel);
    jfloat values[4] = {
        tel.peakDb,
        tel.rmsDb,
        tel.clipped ? 1.0f : 0.0f,
        tel.lastLagMs
    };
    jfloatArray out = env->NewFloatArray(4);
    if (out) {
        env->SetFloatArrayRegion(out, 0, 4, values);
    }
    return out;
}

JNIEXPORT jboolean JNICALL
Java_com_bona_stagemic_audio_NativeAudioBridge_nativeIsRunning(
        JNIEnv* /*env*/,
        jobject /*thiz*/) {
    return gEngine.isRunning() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bona_stagemic_audio_NativeAudioBridge_nativeConsumeRestartNeeded(
        JNIEnv* /*env*/,
        jobject /*thiz*/) {
    return gEngine.consumeRestartNeeded() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_bona_stagemic_audio_NativeAudioBridge_nativeGetStreamInfo(
        JNIEnv* env,
        jobject /*thiz*/) {
    const std::string info = gEngine.getStreamInfo();
    return env->NewStringUTF(info.c_str());
}

} // extern "C"
