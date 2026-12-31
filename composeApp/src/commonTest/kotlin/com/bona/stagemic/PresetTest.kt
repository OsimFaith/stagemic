package com.bona.stagemic

import com.bona.stagemic.model.VocalParams
import com.bona.stagemic.model.VocalPreset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PresetTest {

    @Test
    fun allPresetsStayWithinSafeDspBounds() {
        VocalPreset.entries.forEach { preset ->
            val p = preset.params
            assertTrue(p.gainDb in 0f..18f, "${preset.name} gain out of bounds")
            assertTrue(p.gateDb in -60f..-18f, "${preset.name} gate out of bounds")
            assertTrue(p.hpfHz in 60f..200f, "${preset.name} hpf out of bounds")
            assertTrue(p.reverbWet in 0f..0.65f, "${preset.name} reverb out of bounds")
            assertTrue(p.reverbDecay in 0.1f..0.75f, "${preset.name} decay out of bounds")
            assertTrue(p.limiterOn, "${preset.name} should keep limiter ON by default")
        }
    }

    @Test
    fun clampedProtectsExtremeValues() {
        val extreme = VocalParams(
            gainDb = 99f,
            gateDb = -120f,
            hpfHz = 10f,
            reverbWet = 5f,
            reverbDecay = -2f,
            bassDb = 20f,
            trebleDb = -20f
        )
        val clamped = extreme.clamped()
        assertEquals(18f, clamped.gainDb)
        assertEquals(-60f, clamped.gateDb)
        assertEquals(60f, clamped.hpfHz)
        assertEquals(0.65f, clamped.reverbWet)
        assertEquals(0.1f, clamped.reverbDecay)
        assertEquals(8f, clamped.bassDb)
        assertEquals(-8f, clamped.trebleDb)
    }
}
