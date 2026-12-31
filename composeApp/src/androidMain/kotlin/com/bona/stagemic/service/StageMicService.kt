package com.bona.stagemic.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.audiofx.AcousticEchoCanceler
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.bona.stagemic.audio.AudioRouteMonitor
import com.bona.stagemic.audio.NativeAudioBridge
import com.bona.stagemic.model.MicRunState
import com.bona.stagemic.model.VocalParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ServiceSnapshot(
    val runState: MicRunState = MicRunState.IDLE,
    val peakDb: Float = -90f,
    val rmsDb: Float = -90f,
    val clipped: Boolean = false,
    val lastLagMs: Float? = null,
    val testingLag: Boolean = false,
    val errorMessage: String? = null
)

class StageMicService : Service() {

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private var telemetryJob: Job? = null
    private var fadeJob: Job? = null
    private var routeWatchJob: Job? = null
    private var aec: AcousticEchoCanceler? = null
    private lateinit var routeMonitor: AudioRouteMonitor

    private var lastParams: VocalParams = VocalParams()
    private var lastSafetyFadeMs: Int = 1500
    private var lastUsePlatformAec: Boolean = false
    private var lastUseScoLowLag: Boolean = false
    private var lastAllowPhoneSpeaker: Boolean = false
    private var lastRouteWasExternal: Boolean = false
    private var isMutedState: Boolean = false
    private var autoRestartAttempts: Int = 0

    private val _snapshot = MutableStateFlow(ServiceSnapshot())
    val snapshot: StateFlow<ServiceSnapshot> = _snapshot.asStateFlow()

    inner class LocalBinder : Binder() {
        fun getService(): StageMicService = this@StageMicService
    }

    override fun onCreate() {
        super.onCreate()
        isServiceRunning = true
        routeMonitor = AudioRouteMonitor(this).also { it.start() }
        lastRouteWasExternal = routeMonitor.route.value.isExternalSpeaker
        routeWatchJob = serviceScope.launch {
            routeMonitor.route.collect { route ->
                val wasExternal = lastRouteWasExternal
                lastRouteWasExternal = route.isExternalSpeaker
                if (isLiveActive && wasExternal && !route.isExternalSpeaker && !lastAllowPhoneSpeaker) {
                    stopMicInternal("Speaker disconnected — mic paused for safety")
                    stopSelf()
                }
            }
        }
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE_MUTE -> {
                val nowMuted = _snapshot.value.runState != MicRunState.MUTED
                setMuted(nowMuted)
            }
            ACTION_STOP -> {
                stopMicAndService()
            }
            ACTION_BT_DISCONNECTED -> {
                // Anti-howl safety: immediately cut mic when BT speaker turns off while live
                if (isLiveActive) {
                    stopMicInternal("Speaker disconnected — mic paused for safety")
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    fun startLiveMic(
        params: VocalParams,
        safetyFadeMs: Int,
        usePlatformAec: Boolean,
        useScoLowLag: Boolean,
        allowPhoneSpeaker: Boolean = lastAllowPhoneSpeaker,
        preserveMute: Boolean = false
    ): Boolean {
        lastParams = params
        lastSafetyFadeMs = safetyFadeMs
        lastUsePlatformAec = usePlatformAec
        lastUseScoLowLag = useScoLowLag
        lastAllowPhoneSpeaker = allowPhoneSpeaker
        autoRestartAttempts = 0
        if (!preserveMute) {
            isMutedState = false
        }

        if (!enterForeground(muted = isMutedState)) {
            stopMicInternal("Couldn't start microphone service. Check permissions and try again.")
            stopSelf()
            return false
        }

        val scoOk = routeMonitor.setScoMode(useScoLowLag)
        val notice = when {
            useScoLowLag && !scoOk -> "Low-delay call mode unavailable for this speaker — using standard audio"
            routeMonitor.isMediaVolumeZero() -> "Phone media volume is 0 — turn it up to hear yourself"
            routeMonitor.isMediaVolumeVeryHigh() && !isMutedState -> "Tip: lower Media volume to ~70% to avoid hum/echo"
            else -> null
        }

        // Avoid double-AEC: attach platform AcousticEchoCanceler on non-VoiceComm input preset.
        // Pin to phone's built-in mic so TRRS/AUX cables never steal capture to a dead jack pin.
        val useVoiceCommPreset = false
        val builtInMicId = routeMonitor.findBuiltInMicDeviceId()
        Log.w(LOG_TAG, "Starting native engine: builtInMicId=$builtInMicId")
        NativeAudioBridge.applyParams(params)
        val started = NativeAudioBridge.nativeStart(safetyFadeMs, useVoiceCommPreset, builtInMicId)
        if (!started) {
            val info = runCatching { NativeAudioBridge.nativeGetStreamInfo() }.getOrNull().orEmpty()
            Log.e(LOG_TAG, "nativeStart failed: $info")
            stopMicInternal("Couldn't start microphone. Check mic permission and try again.")
            stopSelf()
            return false
        }

        if (isMutedState) {
            NativeAudioBridge.nativeSetMuted(true)
        }

        attachAecIfRequested(usePlatformAec)
        isLiveActive = true
        lastRouteWasExternal = routeMonitor.route.value.isExternalSpeaker
        runCatching { Log.w(LOG_TAG, "startLiveMic: ${NativeAudioBridge.nativeGetStreamInfo()}") }

        val initialState = if (isMutedState) MicRunState.MUTED else MicRunState.WARMING_UP
        _snapshot.value = _snapshot.value.copy(
            runState = initialState,
            errorMessage = notice
        )
        updateNotification(muted = isMutedState)

        fadeJob?.cancel()
        if (!isMutedState) {
            fadeJob = serviceScope.launch {
                delay(safetyFadeMs.toLong().coerceAtLeast(50L))
                if (_snapshot.value.runState == MicRunState.WARMING_UP) {
                    _snapshot.value = _snapshot.value.copy(runState = MicRunState.LIVE)
                }
            }
        }

        startTelemetryLoop()
        return true
    }

    fun setAllowPhoneSpeaker(enabled: Boolean) {
        lastAllowPhoneSpeaker = enabled
    }

    fun clearErrorMessage() {
        if (_snapshot.value.errorMessage != null) {
            _snapshot.value = _snapshot.value.copy(errorMessage = null)
        }
    }

    fun setMuted(muted: Boolean) {
        isMutedState = muted
        NativeAudioBridge.nativeSetMuted(muted)
        val nextState = when {
            muted -> MicRunState.MUTED
            _snapshot.value.runState == MicRunState.IDLE -> MicRunState.IDLE
            else -> MicRunState.LIVE
        }
        _snapshot.value = _snapshot.value.copy(runState = nextState)
        if (nextState != MicRunState.IDLE) {
            updateNotification(muted = muted)
        }
    }

    fun updateParams(params: VocalParams) {
        lastParams = params
        NativeAudioBridge.applyParams(params)
    }

    fun triggerLagProbe() {
        _snapshot.value = _snapshot.value.copy(testingLag = true, lastLagMs = null)
        NativeAudioBridge.nativeTriggerLagProbe()
    }

    fun stopMicAndService() {
        stopMicInternal(null)
        stopSelf()
    }

    private fun stopMicInternal(notice: String?) {
        isLiveActive = false
        isMutedState = false
        fadeJob?.cancel()
        telemetryJob?.cancel()
        releaseAec()
        runCatching { NativeAudioBridge.nativeStop() }
        routeMonitor.setScoMode(false)
        _snapshot.value = ServiceSnapshot(runState = MicRunState.IDLE, errorMessage = notice)
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
    }

    private fun attachAecIfRequested(enabled: Boolean) {
        releaseAec()
        if (!enabled) return
        val sessionId = NativeAudioBridge.nativeGetInputSessionId()
        if (sessionId > 0 && AcousticEchoCanceler.isAvailable()) {
            runCatching {
                aec = AcousticEchoCanceler.create(sessionId)?.apply { this.enabled = true }
            }
        }
    }

    private fun releaseAec() {
        runCatching {
            aec?.enabled = false
            aec?.release()
        }
        aec = null
    }

    private fun startTelemetryLoop() {
        telemetryJob?.cancel()
        telemetryJob = serviceScope.launch {
            var ticks = 0
            while (true) {
                ticks++
                if (ticks % 30 == 0 && ticks <= 150) {
                    runCatching { Log.d(LOG_TAG, "t=${ticks * 33}ms ${NativeAudioBridge.nativeGetStreamInfo()}") }
                }

                val restartNeeded = runCatching { NativeAudioBridge.nativeConsumeRestartNeeded() }.getOrDefault(false)
                val nativeRunning = runCatching { NativeAudioBridge.nativeIsRunning() }.getOrDefault(true)
                if (restartNeeded || !nativeRunning) {
                    val info = runCatching { NativeAudioBridge.nativeGetStreamInfo() }.getOrNull().orEmpty()
                    Log.w(LOG_TAG, "Stream issue: restartNeeded=$restartNeeded running=$nativeRunning attempts=$autoRestartAttempts $info")
                    if (autoRestartAttempts < 1) {
                        autoRestartAttempts++
                        delay(250L)
                        if (!isLiveActive) return@launch
                        runCatching { NativeAudioBridge.nativeStop() }
                        val builtInMicId = routeMonitor.findBuiltInMicDeviceId()
                        NativeAudioBridge.applyParams(lastParams)
                        val restarted = runCatching {
                            NativeAudioBridge.nativeStart(lastSafetyFadeMs, false, builtInMicId)
                        }.getOrDefault(false)
                        if (restarted) {
                            attachAecIfRequested(lastUsePlatformAec)
                            if (isMutedState) {
                                NativeAudioBridge.nativeSetMuted(true)
                            }
                            runCatching { Log.w(LOG_TAG, "Auto-restart OK: ${NativeAudioBridge.nativeGetStreamInfo()}") }
                            ticks = 0
                            continue
                        }
                    }
                    stopMicInternal("Audio stream disconnected — tap to restart")
                    stopSelf()
                    return@launch
                }

                val values = NativeAudioBridge.nativePollTelemetry()
                val rawLag = values.getOrNull(3) ?: -1f
                val current = _snapshot.value
                val stillTesting = current.testingLag && rawLag == -1f
                val resolvedLag = when {
                    rawLag > 0f -> rawLag
                    rawLag == -2f -> -2f // timeout sentinel
                    else -> current.lastLagMs
                }
                _snapshot.value = current.copy(
                    peakDb = values.getOrNull(0) ?: -90f,
                    rmsDb = values.getOrNull(1) ?: -90f,
                    clipped = (values.getOrNull(2) ?: 0f) > 0.5f,
                    testingLag = stillTesting,
                    lastLagMs = resolvedLag
                )
                delay(33L) // ~30 fps meter updates
            }
        }
    }

    private fun enterForeground(muted: Boolean): Boolean {
        val notification = buildNotification(muted)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
                true
            } catch (e: SecurityException) {
                Log.w(LOG_TAG, "startForeground full types failed, retrying without CONNECTED_DEVICE", e)
                try {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    )
                    true
                } catch (e2: Exception) {
                    Log.e(LOG_TAG, "startForeground fallback failed", e2)
                    false
                }
            } catch (e: IllegalStateException) {
                Log.e(LOG_TAG, "startForeground not allowed", e)
                false
            }
        } else {
            try {
                startForeground(NOTIFICATION_ID, notification)
                true
            } catch (e: Exception) {
                Log.e(LOG_TAG, "startForeground failed", e)
                false
            }
        }
    }

    private fun updateNotification(muted: Boolean) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(muted))
    }

    private fun buildNotification(muted: Boolean): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            100,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val muteIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, StageMicService::class.java).setAction(ACTION_TOGGLE_MUTE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            102,
            Intent(this, StageMicService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (muted) "StageMic is muted" else "StageMic is live"
        val text = if (muted) "Tap Unmute to sing again" else "Singing through your speaker alongside YouTube"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent)
            .addAction(0, if (muted) "Unmute" else "Mute", muteIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "StageMic Live Microphone",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        routeWatchJob?.cancel()
        isServiceRunning = false
        stopMicInternal(null)
        routeMonitor.stop()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val LOG_TAG = "StageMicOboe"
        const val CHANNEL_ID = "stagemic_live_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_TOGGLE_MUTE = "com.bona.stagemic.action.TOGGLE_MUTE"
        const val ACTION_STOP = "com.bona.stagemic.action.STOP"
        const val ACTION_BT_DISCONNECTED = "com.bona.stagemic.action.BT_DISCONNECTED"

        @Volatile
        var isServiceRunning: Boolean = false

        @Volatile
        var isLiveActive: Boolean = false
    }
}
