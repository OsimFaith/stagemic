package com.bona.stagemic

import com.bona.stagemic.audio.RawAudioSink
import com.bona.stagemic.audio.RouteClassifier
import com.bona.stagemic.model.LatencyTier
import com.bona.stagemic.model.OutputRouteType
import com.bona.stagemic.model.VocalPreset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RouteClassifierTest {

    @Test
    fun emptyOrPhoneOnlyReturnsPhoneSpeaker() {
        val route = RouteClassifier.classify(emptyList())
        assertEquals(OutputRouteType.PHONE_SPEAKER, route.type)
        assertEquals(LatencyTier.NO_EXTERNAL, route.tier)
        assertFalse(route.isExternalSpeaker)
    }

    @Test
    fun wiredTakesPriorityOverBluetooth() {
        val route = RouteClassifier.classify(
            listOf(
                RawAudioSink(OutputRouteType.BT_A2DP, "JBL Flip 6"),
                RawAudioSink(OutputRouteType.WIRED_LOW_LATENCY, "AUX Cable")
            )
        )
        assertEquals(OutputRouteType.WIRED_LOW_LATENCY, route.type)
        assertEquals(LatencyTier.INSTANT, route.tier)
        assertEquals("AUX Cable", route.deviceName)
        assertTrue(route.isExternalSpeaker)
    }

    @Test
    fun leAudioTakesPriorityOverClassicA2dp() {
        val route = RouteClassifier.classify(
            listOf(
                RawAudioSink(OutputRouteType.BT_A2DP, "Old Speaker"),
                RawAudioSink(OutputRouteType.BT_LE_AUDIO, "PartyBox LE")
            )
        )
        assertEquals(OutputRouteType.BT_LE_AUDIO, route.type)
        assertEquals(LatencyTier.GOOD, route.tier)
        assertEquals("PartyBox LE", route.deviceName)
    }

    @Test
    fun a2dpUsesHighLagTierAndSpeakerName() {
        val route = RouteClassifier.classify(
            listOf(RawAudioSink(OutputRouteType.BT_A2DP, "Sony XB100"))
        )
        assertEquals(OutputRouteType.BT_A2DP, route.type)
        assertEquals(LatencyTier.HIGH_LAG, route.tier)
        assertEquals("Sony XB100", route.deviceName)
    }

    @Test
    fun smartAutoPresetPicksNormalForClassicBtAndKaraokeForWired() {
        assertEquals(VocalPreset.NORMAL, RouteClassifier.recommendedPresetFor(OutputRouteType.BT_A2DP))
        assertEquals(VocalPreset.NORMAL, RouteClassifier.recommendedPresetFor(OutputRouteType.BT_SCO))
        assertEquals(VocalPreset.KARAOKE, RouteClassifier.recommendedPresetFor(OutputRouteType.WIRED_LOW_LATENCY))
        assertEquals(VocalPreset.KARAOKE, RouteClassifier.recommendedPresetFor(OutputRouteType.BT_LE_AUDIO))
        assertNull(RouteClassifier.recommendedPresetFor(OutputRouteType.PHONE_SPEAKER))
    }
}
