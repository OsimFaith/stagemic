package com.bona.stagemic.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.bona.stagemic.model.OutputRoute
import com.bona.stagemic.model.OutputRouteType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AudioRouteMonitor(context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var scoActive = false
    private val _route = MutableStateFlow(readCurrentRoute())
    val route: StateFlow<OutputRoute> = _route.asStateFlow()

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            _route.value = readCurrentRoute()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            _route.value = readCurrentRoute()
        }
    }

    fun start() {
        _route.value = readCurrentRoute()
        audioManager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
    }

    fun stopCallbackOnly() {
        runCatching { audioManager.unregisterAudioDeviceCallback(callback) }
    }

    fun stop() {
        stopCallbackOnly()
        setScoMode(false)
    }

    fun isMediaVolumeZero(): Boolean =
        runCatching { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0 }.getOrDefault(false)

    fun isMediaVolumeVeryHigh(): Boolean = runCatching {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) false else audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) >= (max * 0.9f).toInt()
    }.getOrDefault(false)

    fun hasExternalOutputDevice(): Boolean = readCurrentRoute().isExternalSpeaker

    fun findBuiltInMicDeviceId(): Int = runCatching {
        val builtInMics = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .filter { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
        val preferred = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builtInMics.firstOrNull { it.address.equals("bottom", ignoreCase = true) }
        } else {
            null
        } ?: builtInMics.firstOrNull()
        preferred?.id ?: 0
    }.getOrDefault(0)

    fun refresh(): OutputRoute {
        val r = readCurrentRoute()
        _route.value = r
        return r
    }

    fun setScoMode(enabled: Boolean): Boolean {
        var success = true
        if (enabled) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val scoDevice = audioManager.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                }
                if (scoDevice == null) {
                    success = false
                } else {
                    val commSet = runCatching { audioManager.setCommunicationDevice(scoDevice) }
                        .getOrDefault(false)
                    if (commSet) {
                        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                        scoActive = true
                    } else {
                        success = false
                    }
                }
            } else {
                val hasSco = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                    .any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
                if (!hasSco) {
                    success = false
                } else {
                    audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                    @Suppress("DEPRECATION")
                    audioManager.startBluetoothSco()
                    @Suppress("DEPRECATION")
                    audioManager.isBluetoothScoOn = true
                    scoActive = true
                }
            }
        } else {
            if (scoActive || audioManager.mode == AudioManager.MODE_IN_COMMUNICATION) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching { audioManager.clearCommunicationDevice() }
                } else {
                    @Suppress("DEPRECATION")
                    audioManager.isBluetoothScoOn = false
                    @Suppress("DEPRECATION")
                    audioManager.stopBluetoothSco()
                }
                audioManager.mode = AudioManager.MODE_NORMAL
            }
            scoActive = false
        }
        _route.value = readCurrentRoute()
        return success
    }

    private fun readCurrentRoute(): OutputRoute {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val sinks = outputs.mapNotNull { info ->
            val type = when {
                info.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    info.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    info.type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
                    info.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    info.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                        info.type == AudioDeviceInfo.TYPE_USB_ACCESSORY) -> OutputRouteType.WIRED_LOW_LATENCY

                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    info.type == AudioDeviceInfo.TYPE_BLE_HEADSET) ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        (info.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                            info.type == AudioDeviceInfo.TYPE_BLE_BROADCAST)) -> OutputRouteType.BT_LE_AUDIO

                info.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> OutputRouteType.BT_A2DP

                info.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> OutputRouteType.BT_SCO

                else -> null
            }
            type?.let {
                RawAudioSink(
                    type = it,
                    name = info.productName?.toString()?.trim().orEmpty()
                )
            }
        }
        return RouteClassifier.classify(sinks)
    }
}
