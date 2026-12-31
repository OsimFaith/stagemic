package com.bona.stagemic.audio

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.IBinder
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.bona.stagemic.data.StageMicPreferences
import com.bona.stagemic.model.MicRunState
import com.bona.stagemic.model.OutputRoute
import com.bona.stagemic.model.OutputRouteType
import com.bona.stagemic.model.StageMicState
import com.bona.stagemic.model.VocalParams
import com.bona.stagemic.model.VocalPreset
import com.bona.stagemic.service.StageMicService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class AndroidAudioController(
    private val context: Context,
    private val onRequestPermissions: () -> Unit
) : AudioController {

    private val prefs = StageMicPreferences(context)
    private val routeMonitor = AudioRouteMonitor(context)
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())

    private var boundService: StageMicService? = null
    private var snapshotJob: Job? = null
    private var isBound = false
    private var lastExternalConnected = false
    private var lastRouteType: OutputRouteType? = null
    private var pendingStartAfterBind = false

    private val initialPreset = prefs.loadPreset()
    private val _state = MutableStateFlow(
        StageMicState(
            outputRoute = routeMonitor.route.value,
            activePreset = initialPreset,
            params = prefs.loadParams(initialPreset.params),
            autoStartOnBtConnect = prefs.loadAutoStart(),
            smartAutoPreset = prefs.loadSmartAutoPreset(),
            keepScreenOn = prefs.loadKeepScreenOn(),
            allowPhoneSpeaker = prefs.loadAllowPhoneSpeaker(),
            platformAecEnabled = prefs.loadAec(),
            hasSavedCustomPreset = prefs.hasCustomPreset()
        )
    )
    override val state: StateFlow<StageMicState> = _state.asStateFlow()

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val svc = (service as? StageMicService.LocalBinder)?.getService() ?: return
            boundService = svc
            snapshotJob?.cancel()
            snapshotJob = scope.launch {
                svc.snapshot.collect { snap ->
                    val lagMsg = when {
                        snap.testingLag -> "Listening for speaker click..."
                        snap.lastLagMs == -2f -> "Couldn't hear speaker — turn it up slightly & retry"
                        snap.lastLagMs != null && snap.lastLagMs > 0f -> "Measured delay: ~${snap.lastLagMs.roundToInt()} ms"
                        else -> null
                    }
                    _state.value = _state.value.copy(
                        runState = snap.runState,
                        peakDb = snap.peakDb,
                        rmsDb = snap.rmsDb,
                        clipped = snap.clipped,
                        lastLagMs = snap.lastLagMs?.takeIf { it > 0f },
                        testingLag = snap.testingLag,
                        lagMessage = lagMsg,
                        statusNotice = snap.errorMessage ?: _state.value.statusNotice
                    )
                }
            }
            if (pendingStartAfterBind) {
                pendingStartAfterBind = false
                actuallyStartLiveMic(svc)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            snapshotJob?.cancel()
            boundService = null
        }
    }

    fun attach() {
        routeMonitor.start()
        val initialRoute = routeMonitor.route.value
        lastExternalConnected = initialRoute.isExternalSpeaker
        lastRouteType = initialRoute.type
        maybeApplySmartPreset(initialRoute, showNotice = false)
        bindServiceIfNeeded()

        scope.launch {
            routeMonitor.route.collect { route ->
                val wasExternal = lastExternalConnected
                val previousRouteType = lastRouteType
                lastExternalConnected = route.isExternalSpeaker
                lastRouteType = route.type
                _state.value = _state.value.copy(outputRoute = route)

                if (previousRouteType != route.type) {
                    maybeApplySmartPreset(route, showNotice = true)
                }

                // Safety cut if speaker disconnects while singing
                if (wasExternal && !route.isExternalSpeaker && _state.value.isRunning && !_state.value.allowPhoneSpeaker) {
                    boundService?.stopMicAndService()
                    _state.value = _state.value.copy(
                        statusNotice = "Speaker disconnected — mic paused to prevent echo"
                    )
                }

                // Auto-start smoothly when speaker connects while app is open
                if (!wasExternal && route.isExternalSpeaker &&
                    _state.value.autoStartOnBtConnect &&
                    _state.value.permissionsGranted &&
                    !_state.value.isRunning
                ) {
                    startLiveMic()
                }
            }
        }
    }

    fun detach() {
        routeMonitor.stopCallbackOnly()
        snapshotJob?.cancel()
        if (isBound) {
            runCatching { context.unbindService(connection) }
            isBound = false
        }
        scope.cancel()
    }

    fun setPermissionsGranted(granted: Boolean) {
        _state.value = _state.value.copy(
            permissionsGranted = granted,
            statusNotice = if (granted) null else _state.value.statusNotice
        )
    }

    fun startFromBtNotificationIfReady() {
        val current = _state.value
        if (current.permissionsGranted && current.outputRoute.isExternalSpeaker && !current.isRunning) {
            startLiveMic()
        }
    }

    override fun onPrimaryButtonTap() {
        val current = _state.value
        if (!current.permissionsGranted) {
            onRequestPermissions()
            return
        }
        when (current.runState) {
            MicRunState.IDLE -> startLiveMic()
            MicRunState.LIVE, MicRunState.WARMING_UP -> boundService?.setMuted(true)
            MicRunState.MUTED -> boundService?.setMuted(false)
        }
    }

    private fun startLiveMic() {
        val current = _state.value
        if (!current.outputRoute.isExternalSpeaker && !current.allowPhoneSpeaker) {
            _state.value = current.copy(
                statusNotice = "Connect a Bluetooth speaker or AUX cable first (or turn on Phone Speaker Testing in Fine Tune)."
            )
            return
        }
        _state.value = current.copy(statusNotice = null)
        val svc = boundService
        if (svc != null) {
            actuallyStartLiveMic(svc)
        } else {
            pendingStartAfterBind = true
            bindServiceIfNeeded()
        }
    }

    private fun actuallyStartLiveMic(svc: StageMicService, preserveMute: Boolean = false) {
        val current = _state.value
        val intent = Intent(context, StageMicService::class.java)
        ContextCompat.startForegroundService(context, intent)
        val started = svc.startLiveMic(
            params = current.params,
            safetyFadeMs = 1500, // gentle 1.5s fade-in prevents pops & sudden howling
            usePlatformAec = current.platformAecEnabled,
            useScoLowLag = current.scoLowLagEnabled,
            allowPhoneSpeaker = current.allowPhoneSpeaker,
            preserveMute = preserveMute
        )
        if (!started && svc.snapshot.value.errorMessage == null) {
            _state.value = _state.value.copy(
                statusNotice = "Couldn't start microphone. Check permissions and try again."
            )
        }
    }

    override fun stopMic() {
        boundService?.stopMicAndService()
    }

    override fun applyPreset(preset: VocalPreset) {
        prefs.savePreset(preset)
        prefs.saveParams(preset.params)
        _state.value = _state.value.copy(activePreset = preset, params = preset.params)
        boundService?.updateParams(preset.params)
    }

    override fun updateVolumeFraction(fraction: Float) {
        updateParams(_state.value.params.copy(gainDb = (fraction.coerceIn(0f, 1f) * 18f)))
    }

    override fun updateEchoFraction(fraction: Float) {
        updateParams(_state.value.params.copy(reverbWet = (fraction.coerceIn(0f, 1f) * 0.60f)))
    }

    override fun updateParams(params: VocalParams) {
        val clamped = params.clamped()
        prefs.saveParams(clamped)
        _state.value = _state.value.copy(params = clamped)
        boundService?.updateParams(clamped)
    }

    override fun setAutoStartOnBtConnect(enabled: Boolean) {
        prefs.saveAutoStart(enabled)
        _state.value = _state.value.copy(autoStartOnBtConnect = enabled)
    }

    override fun setSmartAutoPreset(enabled: Boolean) {
        prefs.saveSmartAutoPreset(enabled)
        _state.value = _state.value.copy(smartAutoPreset = enabled)
        if (enabled) {
            maybeApplySmartPreset(_state.value.outputRoute, showNotice = true)
        }
    }

    override fun setKeepScreenOn(enabled: Boolean) {
        prefs.saveKeepScreenOn(enabled)
        _state.value = _state.value.copy(keepScreenOn = enabled)
    }

    override fun setAllowPhoneSpeaker(enabled: Boolean) {
        prefs.saveAllowPhoneSpeaker(enabled)
        _state.value = _state.value.copy(allowPhoneSpeaker = enabled)
        boundService?.setAllowPhoneSpeaker(enabled)
    }

    override fun setScoLowLagEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(scoLowLagEnabled = enabled)
        if (_state.value.isRunning) {
            val wasMuted = _state.value.runState == MicRunState.MUTED
            boundService?.let { actuallyStartLiveMic(it, preserveMute = wasMuted) }
        }
    }

    override fun setPlatformAecEnabled(enabled: Boolean) {
        prefs.saveAec(enabled)
        _state.value = _state.value.copy(platformAecEnabled = enabled)
        if (_state.value.isRunning) {
            val wasMuted = _state.value.runState == MicRunState.MUTED
            boundService?.let { actuallyStartLiveMic(it, preserveMute = wasMuted) }
        }
    }

    override fun resetToDefaults() {
        val route = _state.value.outputRoute
        val targetPreset = RouteClassifier.recommendedPresetFor(route.type) ?: VocalPreset.KARAOKE
        prefs.resetDefaults(targetPreset)
        _state.value = _state.value.copy(
            activePreset = targetPreset,
            params = targetPreset.params,
            autoStartOnBtConnect = true,
            smartAutoPreset = true,
            keepScreenOn = true,
            allowPhoneSpeaker = false,
            platformAecEnabled = false,
            scoLowLagEnabled = false,
            statusNotice = "Reset to clean defaults (${targetPreset.displayName})"
        )
        boundService?.setAllowPhoneSpeaker(false)
        boundService?.updateParams(targetPreset.params)
    }

    override fun triggerAntiHowlCut() {
        val p = _state.value.params
        val cutParams = p.copy(
            gainDb = (p.gainDb - 6f).coerceAtLeast(0f),
            gateDb = (p.gateDb + 6f).coerceAtMost(-24f),
            hpfHz = (p.hpfHz + 20f).coerceAtMost(200f),
            bassDb = (p.bassDb - 2f).coerceAtLeast(-8f),
            limiterOn = true
        ).clamped()
        updateParams(cutParams)
        _state.value = _state.value.copy(
            statusNotice = "Anti-Howl applied — lowered gain & tightened hum filter"
        )
    }

    override fun saveCustomPreset() {
        prefs.saveCustomPreset(_state.value.params)
        _state.value = _state.value.copy(
            hasSavedCustomPreset = true,
            statusNotice = "Saved current mix as My Sound"
        )
    }

    override fun applyCustomPreset() {
        val custom = prefs.loadCustomPreset(_state.value.params) ?: return
        updateParams(custom)
        _state.value = _state.value.copy(statusNotice = "Loaded My Sound")
    }

    private fun maybeApplySmartPreset(route: OutputRoute, showNotice: Boolean) {
        if (!_state.value.smartAutoPreset) return
        val recommended = RouteClassifier.recommendedPresetFor(route.type) ?: return
        if (_state.value.activePreset == recommended && _state.value.params == recommended.params) return
        prefs.savePreset(recommended)
        prefs.saveParams(recommended.params)
        val notice = if (showNotice && route.type == OutputRouteType.BT_A2DP && recommended == VocalPreset.NORMAL) {
            "Switched to Normal (0% Echo) for Bluetooth — tap Karaoke anytime"
        } else {
            _state.value.statusNotice
        }
        _state.value = _state.value.copy(
            activePreset = recommended,
            params = recommended.params,
            statusNotice = notice
        )
        boundService?.updateParams(recommended.params)
    }

    override fun triggerLagTest() {
        if (!_state.value.isRunning) {
            _state.value = _state.value.copy(statusNotice = "Tap to sing first, then tap Test")
            return
        }
        boundService?.triggerLagProbe()
    }

    override fun openYouTubeApp() {
        val ytIntent = context.packageManager.getLaunchIntentForPackage("com.google.android.youtube")
            ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=karaoke")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        ytIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(ytIntent) }
    }

    override fun openBluetoothSettings() {
        val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    override fun requestPermissions() {
        onRequestPermissions()
    }

    override fun clearNotice() {
        _state.value = _state.value.copy(statusNotice = null)
        boundService?.clearErrorMessage()
    }

    private fun bindServiceIfNeeded() {
        if (isBound) return
        val intent = Intent(context, StageMicService::class.java)
        isBound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
    }
}
