package com.bona.stagemic

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import com.bona.stagemic.audio.AndroidAudioController
import com.bona.stagemic.bluetooth.BluetoothSpeakerReceiver
import com.bona.stagemic.ui.StageMicScreen
import com.bona.stagemic.ui.StageMicTheme

class MainActivity : ComponentActivity() {

    private lateinit var controller: AndroidAudioController

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val micGranted = hasRequiredPermissions()
        controller.setPermissionsGranted(micGranted)
        if (micGranted && intent?.getBooleanExtra(BluetoothSpeakerReceiver.EXTRA_FROM_BT_PROMPT, false) == true) {
            controller.startFromBtNotificationIfReady()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        controller = AndroidAudioController(
            context = applicationContext,
            onRequestPermissions = ::requestNeededPermissions
        )
        controller.attach()
        controller.setPermissionsGranted(hasRequiredPermissions())

        // Seamless first-launch experience: prompt once automatically if needed
        if (!hasRequiredPermissions()) {
            requestNeededPermissions()
        } else if (intent?.getBooleanExtra(BluetoothSpeakerReceiver.EXTRA_FROM_BT_PROMPT, false) == true) {
            controller.startFromBtNotificationIfReady()
        }

        setContent {
            val state by controller.state.collectAsState()
            val shouldKeepOn = state.keepScreenOn && state.isRunning
            LaunchedEffect(shouldKeepOn) {
                if (shouldKeepOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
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
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(BluetoothSpeakerReceiver.EXTRA_FROM_BT_PROMPT, false) &&
            hasRequiredPermissions()
        ) {
            controller.startFromBtNotificationIfReady()
        }
    }

    override fun onResume() {
        super.onResume()
        controller.setPermissionsGranted(hasRequiredPermissions())
    }

    override fun onDestroy() {
        controller.detach()
        super.onDestroy()
    }

    private fun requiredRuntimePermissions(): Array<String> = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }.toTypedArray()

    private fun hasRequiredPermissions(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestNeededPermissions() {
        permissionLauncher.launch(requiredRuntimePermissions())
    }
}
