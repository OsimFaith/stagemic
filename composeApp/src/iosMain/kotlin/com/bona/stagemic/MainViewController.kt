package com.bona.stagemic

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.window.ComposeUIViewController
import com.bona.stagemic.audio.IosAudioController
import com.bona.stagemic.ui.StageMicScreen
import com.bona.stagemic.ui.StageMicTheme

fun MainViewController() = ComposeUIViewController {
    val controller = IosAudioController()
    val state by controller.state.collectAsState()
    StageMicTheme {
        StageMicScreen(
            state = state,
            onPrimaryTap = controller::onPrimaryButtonTap,
            onStopMic = controller::stopMic,
            onPresetSelected = controller::applyPreset,
            onVolumeChange = controller::updateVolumeFraction,
            onEchoChange = controller::updateEchoFraction,
            onGateDbChange = { controller.updateParams(state.params.copy(gateDb = it)) },
            onHpfHzChange = { controller.updateParams(state.params.copy(hpfHz = it)) },
            onBassDbChange = { controller.updateParams(state.params.copy(bassDb = it)) },
            onTrebleDbChange = { controller.updateParams(state.params.copy(trebleDb = it)) },
            onAutoStartChange = controller::setAutoStartOnBtConnect,
            onSmartAutoPresetChange = controller::setSmartAutoPreset,
            onKeepScreenOnChange = controller::setKeepScreenOn,
            onAllowPhoneSpeakerChange = controller::setAllowPhoneSpeaker,
            onScoLowLagChange = controller::setScoLowLagEnabled,
            onPlatformAecChange = controller::setPlatformAecEnabled,
            onResetDefaults = controller::resetToDefaults,
            onAntiHowlCut = controller::triggerAntiHowlCut,
            onSaveCustomPreset = controller::saveCustomPreset,
            onApplyCustomPreset = controller::applyCustomPreset,
            onTestLag = controller::triggerLagTest,
            onOpenYouTube = controller::openYouTubeApp,
            onOpenBluetoothSettings = controller::openBluetoothSettings,
            onDismissNotice = controller::clearNotice
        )
    }
}
