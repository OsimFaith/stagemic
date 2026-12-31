package com.bona.stagemic.model

enum class OutputRouteType {
    WIRED_LOW_LATENCY,
    BT_LE_AUDIO,
    BT_A2DP,
    BT_SCO,
    PHONE_SPEAKER
}

enum class LatencyTier(val shortLabel: String, val tip: String) {
    INSTANT("Instant · ~15 ms", "Best for singing — zero echo lag"),
    GOOD("Smooth · ~40 ms", "Great wireless karaoke feel"),
    HIGH_LAG("Slight delay · ~200 ms", "Normal for Bluetooth speakers. Use AUX for instant sound."),
    LOW_QUALITY("Low lag · Call quality", "Faster response, but voice sounds like a phone call"),
    NO_EXTERNAL("Phone speaker", "Connect a Bluetooth speaker or AUX cable to avoid loud echo")
}

data class OutputRoute(
    val type: OutputRouteType = OutputRouteType.PHONE_SPEAKER,
    val deviceName: String = "Phone Speaker",
    val tier: LatencyTier = LatencyTier.NO_EXTERNAL
) {
    val isExternalSpeaker: Boolean
        get() = type != OutputRouteType.PHONE_SPEAKER
}

enum class VocalPreset(val displayName: String, val params: VocalParams) {
    NORMAL(
        displayName = "Normal",
        params = VocalParams(
            gainDb = 1.5f,
            gateDb = -36f,
            hpfHz = 140f,
            reverbWet = 0.0f,
            reverbDecay = 0.20f,
            limiterOn = true
        )
    ),
    KARAOKE(
        displayName = "Karaoke",
        params = VocalParams(
            gainDb = 3.0f,
            gateDb = -34f,
            hpfHz = 150f,
            reverbWet = 0.12f,
            reverbDecay = 0.26f,
            limiterOn = true
        )
    ),
    BIG_HALL(
        displayName = "Big Hall",
        params = VocalParams(
            gainDb = 3.5f,
            gateDb = -34f,
            hpfHz = 145f,
            reverbWet = 0.28f,
            reverbDecay = 0.48f,
            limiterOn = true
        )
    )
}

data class VocalParams(
    val gainDb: Float = 3.0f,     // 0 .. 18 dB
    val gateDb: Float = -34f,     // -60 .. -18 dB
    val hpfHz: Float = 150f,      // 60 .. 200 Hz
    val reverbWet: Float = 0.12f, // 0 .. 0.65
    val reverbDecay: Float = 0.26f, // 0.1 .. 0.75
    val bassDb: Float = 0f,       // -8 .. +8 dB (low-shelf @ 250 Hz)
    val trebleDb: Float = 0f,     // -8 .. +8 dB (high-shelf @ 4 kHz)
    val limiterOn: Boolean = true
) {
    fun clamped(): VocalParams = copy(
        gainDb = gainDb.coerceIn(0f, 18f),
        gateDb = gateDb.coerceIn(-60f, -18f),
        hpfHz = hpfHz.coerceIn(60f, 200f),
        reverbWet = reverbWet.coerceIn(0f, 0.65f),
        reverbDecay = reverbDecay.coerceIn(0.1f, 0.75f),
        bassDb = bassDb.coerceIn(-8f, 8f),
        trebleDb = trebleDb.coerceIn(-8f, 8f)
    )

    val volumeFraction: Float get() = (gainDb / 18f).coerceIn(0f, 1f)
    val echoFraction: Float get() = (reverbWet / 0.60f).coerceIn(0f, 1f)
}

enum class MicRunState {
    IDLE,
    WARMING_UP,
    LIVE,
    MUTED
}

data class StageMicState(
    val runState: MicRunState = MicRunState.IDLE,
    val permissionsGranted: Boolean = false,
    val outputRoute: OutputRoute = OutputRoute(),
    val activePreset: VocalPreset = VocalPreset.KARAOKE,
    val params: VocalParams = VocalPreset.KARAOKE.params,
    val peakDb: Float = -90f,
    val rmsDb: Float = -90f,
    val clipped: Boolean = false,
    val lastLagMs: Float? = null,
    val testingLag: Boolean = false,
    val lagMessage: String? = null,
    val autoStartOnBtConnect: Boolean = true,
    val smartAutoPreset: Boolean = true,
    val keepScreenOn: Boolean = true,
    val allowPhoneSpeaker: Boolean = false,
    val scoLowLagEnabled: Boolean = false,
    val platformAecEnabled: Boolean = false,
    val hasSavedCustomPreset: Boolean = false,
    val statusNotice: String? = null
) {
    val isRunning: Boolean
        get() = runState == MicRunState.LIVE || runState == MicRunState.WARMING_UP || runState == MicRunState.MUTED

    val normalizedLevel: Float
        get() = ((peakDb + 60f) / 60f).coerceIn(0f, 1f)
}
