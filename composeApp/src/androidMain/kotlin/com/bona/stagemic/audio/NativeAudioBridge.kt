package com.bona.stagemic.audio

import com.bona.stagemic.model.VocalParams

object NativeAudioBridge {
    init {
        System.loadLibrary("stagemic_native")
    }

    external fun nativeStart(safetyFadeMs: Int, useVoiceCommPreset: Boolean, inputDeviceId: Int): Boolean
    external fun nativeStop()
    external fun nativeSetMuted(muted: Boolean)
    external fun nativeSetParams(
        gainDb: Float,
        gateDb: Float,
        hpfHz: Float,
        reverbWet: Float,
        reverbDecay: Float,
        bassDb: Float,
        trebleDb: Float,
        limiterOn: Boolean
    )
    external fun nativeTriggerLagProbe()
    external fun nativeGetInputSessionId(): Int
    external fun nativePollTelemetry(): FloatArray
    external fun nativeIsRunning(): Boolean
    external fun nativeConsumeRestartNeeded(): Boolean
    external fun nativeGetStreamInfo(): String

    fun applyParams(params: VocalParams) {
        val p = params.clamped()
        nativeSetParams(
            p.gainDb,
            p.gateDb,
            p.hpfHz,
            p.reverbWet,
            p.reverbDecay,
            p.bassDb,
            p.trebleDb,
            p.limiterOn
        )
    }
}
