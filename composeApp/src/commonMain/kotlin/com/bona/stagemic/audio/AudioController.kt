package com.bona.stagemic.audio

import com.bona.stagemic.model.StageMicState
import com.bona.stagemic.model.VocalParams
import com.bona.stagemic.model.VocalPreset
import kotlinx.coroutines.flow.StateFlow

interface AudioController {
    val state: StateFlow<StageMicState>
    fun onPrimaryButtonTap()
    fun stopMic()
    fun applyPreset(preset: VocalPreset)
    fun updateVolumeFraction(fraction: Float)
    fun updateEchoFraction(fraction: Float)
    fun updateParams(params: VocalParams)
    fun setAutoStartOnBtConnect(enabled: Boolean)
    fun setSmartAutoPreset(enabled: Boolean)
    fun setKeepScreenOn(enabled: Boolean)
    fun setAllowPhoneSpeaker(enabled: Boolean)
    fun setScoLowLagEnabled(enabled: Boolean)
    fun setPlatformAecEnabled(enabled: Boolean)
    fun resetToDefaults()
    fun triggerAntiHowlCut()
    fun saveCustomPreset()
    fun applyCustomPreset()
    fun triggerLagTest()
    fun openYouTubeApp()
    fun openBluetoothSettings()
    fun requestPermissions()
    fun clearNotice()
}
