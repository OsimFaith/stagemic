# StageMic ProGuard / R8 rules
-keep class com.bona.stagemic.audio.NativeAudioBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
-keep class com.bona.stagemic.service.StageMicService { *; }
-keep class com.bona.stagemic.bluetooth.BluetoothSpeakerReceiver { *; }
