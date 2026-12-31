package com.bona.stagemic.bluetooth

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.bona.stagemic.audio.AudioRouteMonitor
import com.bona.stagemic.data.StageMicPreferences
import com.bona.stagemic.service.StageMicService

class BluetoothSpeakerReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == BluetoothDevice.ACTION_ACL_DISCONNECTED) {
            if (!StageMicService.isLiveActive) return
            if (StageMicPreferences(context).loadAllowPhoneSpeaker()) return

            val canReadBt = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            if (canReadBt) {
                val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                }
                val majorClass = device?.bluetoothClass?.majorDeviceClass
                if (majorClass != null && majorClass != BluetoothClass.Device.Major.AUDIO_VIDEO) {
                    return
                }
            }

            // Only pause if no external audio speaker output remains connected
            if (AudioRouteMonitor(context).hasExternalOutputDevice()) return

            val stopIntent = Intent(context, StageMicService::class.java).apply {
                this.action = StageMicService.ACTION_BT_DISCONNECTED
            }
            runCatching { context.startService(stopIntent) }
            return
        }

        if (action != BluetoothDevice.ACTION_ACL_CONNECTED) return
        val prefs = StageMicPreferences(context)
        if (!prefs.loadAutoStart()) return

        // On Android 12+, check BLUETOOTH_CONNECT before touching device class/name
        val canReadBt = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        if (!canReadBt) return

        val device: BluetoothDevice = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }) ?: return

        val majorClass = device.bluetoothClass?.majorDeviceClass
        if (majorClass != BluetoothClass.Device.Major.AUDIO_VIDEO) return

        // Respect Android 14+ background microphone start limits: post a 1-tap notification
        val speakerName = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Bluetooth Speaker"
        postTapToSingNotification(context, speakerName)
    }

    private fun postTapToSingNotification(context: Context, speakerName: String) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Speaker Connected Alerts",
                NotificationManager.IMPORTANCE_HIGH
            )
            manager.createNotificationChannel(channel)
        }

        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_FROM_BT_PROMPT, true)
        } ?: return

        val pending = PendingIntent.getActivity(
            context,
            2001,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("$speakerName connected")
            .setContentText("Tap to turn on StageMic and start singing")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pending)
            .build()

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) {
            manager.notify(NOTIFICATION_ID, notif)
        }
    }

    companion object {
        const val CHANNEL_ID = "stagemic_bt_prompt"
        const val NOTIFICATION_ID = 1002
        const val EXTRA_FROM_BT_PROMPT = "extra_from_bt_prompt"
    }
}
