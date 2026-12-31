package com.bona.stagemic.audio

import com.bona.stagemic.model.LatencyTier
import com.bona.stagemic.model.OutputRoute
import com.bona.stagemic.model.OutputRouteType
import com.bona.stagemic.model.VocalPreset

data class RawAudioSink(
    val type: OutputRouteType,
    val name: String
)

object RouteClassifier {
    /**
     * Picks the best active audio output route in priority order so users
     * immediately see accurate latency guidance.
     */
    fun classify(sinks: List<RawAudioSink>): OutputRoute {
        if (sinks.isEmpty()) return OutputRoute()

        val wired = sinks.firstOrNull { it.type == OutputRouteType.WIRED_LOW_LATENCY }
        if (wired != null) {
            return OutputRoute(
                type = OutputRouteType.WIRED_LOW_LATENCY,
                deviceName = wired.name.ifBlank { "Wired Speaker" },
                tier = LatencyTier.INSTANT
            )
        }

        val leAudio = sinks.firstOrNull { it.type == OutputRouteType.BT_LE_AUDIO }
        if (leAudio != null) {
            return OutputRoute(
                type = OutputRouteType.BT_LE_AUDIO,
                deviceName = leAudio.name.ifBlank { "Bluetooth LE Speaker" },
                tier = LatencyTier.GOOD
            )
        }

        val a2dp = sinks.firstOrNull { it.type == OutputRouteType.BT_A2DP }
        if (a2dp != null) {
            return OutputRoute(
                type = OutputRouteType.BT_A2DP,
                deviceName = a2dp.name.ifBlank { "Bluetooth Speaker" },
                tier = LatencyTier.HIGH_LAG
            )
        }

        val sco = sinks.firstOrNull { it.type == OutputRouteType.BT_SCO }
        if (sco != null) {
            return OutputRoute(
                type = OutputRouteType.BT_SCO,
                deviceName = sco.name.ifBlank { "Bluetooth Call Device" },
                tier = LatencyTier.LOW_QUALITY
            )
        }

        return OutputRoute()
    }

    /**
     * Recommends the cleanest starting preset for the active speaker route:
     * - Classic BT A2DP / SCO: Normal (0% Echo) so reverb never stacks on BT delay.
     * - Wired AUX / USB-C / LE Audio: Karaoke (light echo with tight low-latency feel).
     * - Phone speaker: null (keep current preset).
     */
    fun recommendedPresetFor(routeType: OutputRouteType): VocalPreset? = when (routeType) {
        OutputRouteType.BT_A2DP, OutputRouteType.BT_SCO -> VocalPreset.NORMAL
        OutputRouteType.WIRED_LOW_LATENCY, OutputRouteType.BT_LE_AUDIO -> VocalPreset.KARAOKE
        OutputRouteType.PHONE_SPEAKER -> null
    }
}
