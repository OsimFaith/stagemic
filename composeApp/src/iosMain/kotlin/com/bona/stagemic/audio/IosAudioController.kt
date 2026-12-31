package com.bona.stagemic.audio

import com.bona.stagemic.model.StageMicState
import com.bona.stagemic.model.VocalParams
import com.bona.stagemic.model.VocalPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared iOS controller contract for Phase 2 (Xcode on macOS).
 * Connects StageMicScreen to iosApp/StageMicIOSAudioEngine.swift (AVAudioEngine + stagemic_dsp.h).
 */
class IosAudioController : AudioController {
    private val _state = MutableStateFlow(StageMicState())
    override val state: StateFlow<StageMicState> = _state.asStateFlow()

    override fun onPrimaryButtonTap() = Unit
    override fun stopMic() = Unit
    override fun applyPreset(preset: VocalPreset) {
        _state.value = _state.value.copy(activePreset = preset, params = preset.params)
    }
    override fun updateVolumeFraction(fraction: Float) = updateParams(_state.value.params.copy(gainDb = fraction * 18f))
    override fun updateEchoFraction(fraction: Float) = updateParams(_state.value.params.copy(reverbWet = fraction * 0.60f))
    override fun updateParams(params: VocalParams) {
        _state.value = _state.value.copy(params = params.clamped())
    }
    override fun setAutoStartOnBtConnect(enabled: Boolean) {
        _state.value = _state.value.copy(autoStartOnBtConnect = enabled)
    }
    override fun setSmartAutoPreset(enabled: Boolean) {
        _state.value = _state.value.copy(smartAutoPreset = enabled)
    }
    override fun setKeepScreenOn(enabled: Boolean) {
        _state.value = _state.value.copy(keepScreenOn = enabled)
    }
    override fun setAllowPhoneSpeaker(enabled: Boolean) {
        _state.value = _state.value.copy(allowPhoneSpeaker = enabled)
    }
    override fun setScoLowLagEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(scoLowLagEnabled = enabled)
    }
    override fun setPlatformAecEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(platformAecEnabled = enabled)
    }
    override fun resetToDefaults() {
        applyPreset(VocalPreset.KARAOKE)
    }
    override fun triggerAntiHowlCut() {
        val p = _state.value.params
        updateParams(p.copy(gainDb = (p.gainDb - 6f).coerceAtLeast(0f), gateDb = (p.gateDb + 6f).coerceAtMost(-24f)))
    }
    override fun saveCustomPreset() {
        _state.value = _state.value.copy(hasSavedCustomPreset = true)
    }
    override fun applyCustomPreset() = Unit
    override fun triggerLagTest() = Unit
    override fun openYouTubeApp() = Unit
    override fun openBluetoothSettings() = Unit
    override fun requestPermissions() = Unit
    override fun clearNotice() {
        _state.value = _state.value.copy(statusNotice = null)
    }
}
