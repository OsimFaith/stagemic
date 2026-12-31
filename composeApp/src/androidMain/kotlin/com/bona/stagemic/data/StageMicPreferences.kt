package com.bona.stagemic.data

import android.content.Context
import com.bona.stagemic.model.VocalParams
import com.bona.stagemic.model.VocalPreset

class StageMicPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("stagemic_prefs", Context.MODE_PRIVATE)

    init {
        if (prefs.getInt(KEY_PREFS_VERSION, 1) < CURRENT_PREFS_VERSION) {
            val defaultPreset = VocalPreset.KARAOKE
            val p = defaultPreset.params.clamped()
            prefs.edit()
                .putString("preset", defaultPreset.name)
                .putFloat("gainDb", p.gainDb)
                .putFloat("gateDb", p.gateDb)
                .putFloat("hpfHz", p.hpfHz)
                .putFloat("reverbWet", p.reverbWet)
                .putFloat("reverbDecay", p.reverbDecay)
                .putBoolean("limiterOn", p.limiterOn)
                .putInt(KEY_PREFS_VERSION, CURRENT_PREFS_VERSION)
                .apply()
        }
    }

    fun loadPreset(): VocalPreset {
        val name = prefs.getString("preset", VocalPreset.KARAOKE.name)
        return runCatching { VocalPreset.valueOf(name ?: VocalPreset.KARAOKE.name) }
            .getOrDefault(VocalPreset.KARAOKE)
    }

    fun savePreset(preset: VocalPreset) {
        prefs.edit().putString("preset", preset.name).apply()
    }

    fun loadParams(fallback: VocalParams): VocalParams = VocalParams(
        gainDb = prefs.getFloat("gainDb", fallback.gainDb),
        gateDb = prefs.getFloat("gateDb", fallback.gateDb),
        hpfHz = prefs.getFloat("hpfHz", fallback.hpfHz),
        reverbWet = prefs.getFloat("reverbWet", fallback.reverbWet),
        reverbDecay = prefs.getFloat("reverbDecay", fallback.reverbDecay),
        bassDb = prefs.getFloat("bassDb", fallback.bassDb),
        trebleDb = prefs.getFloat("trebleDb", fallback.trebleDb),
        limiterOn = prefs.getBoolean("limiterOn", fallback.limiterOn)
    ).clamped()

    fun saveParams(params: VocalParams) {
        val p = params.clamped()
        prefs.edit()
            .putFloat("gainDb", p.gainDb)
            .putFloat("gateDb", p.gateDb)
            .putFloat("hpfHz", p.hpfHz)
            .putFloat("reverbWet", p.reverbWet)
            .putFloat("reverbDecay", p.reverbDecay)
            .putFloat("bassDb", p.bassDb)
            .putFloat("trebleDb", p.trebleDb)
            .putBoolean("limiterOn", p.limiterOn)
            .apply()
    }

    fun hasCustomPreset(): Boolean = prefs.getBoolean("hasCustomPreset", false)

    fun saveCustomPreset(params: VocalParams) {
        val p = params.clamped()
        prefs.edit()
            .putBoolean("hasCustomPreset", true)
            .putFloat("custom_gainDb", p.gainDb)
            .putFloat("custom_gateDb", p.gateDb)
            .putFloat("custom_hpfHz", p.hpfHz)
            .putFloat("custom_reverbWet", p.reverbWet)
            .putFloat("custom_reverbDecay", p.reverbDecay)
            .putFloat("custom_bassDb", p.bassDb)
            .putFloat("custom_trebleDb", p.trebleDb)
            .putBoolean("custom_limiterOn", p.limiterOn)
            .apply()
    }

    fun loadCustomPreset(fallback: VocalParams): VocalParams? {
        if (!hasCustomPreset()) return null
        return VocalParams(
            gainDb = prefs.getFloat("custom_gainDb", fallback.gainDb),
            gateDb = prefs.getFloat("custom_gateDb", fallback.gateDb),
            hpfHz = prefs.getFloat("custom_hpfHz", fallback.hpfHz),
            reverbWet = prefs.getFloat("custom_reverbWet", fallback.reverbWet),
            reverbDecay = prefs.getFloat("custom_reverbDecay", fallback.reverbDecay),
            bassDb = prefs.getFloat("custom_bassDb", fallback.bassDb),
            trebleDb = prefs.getFloat("custom_trebleDb", fallback.trebleDb),
            limiterOn = prefs.getBoolean("custom_limiterOn", fallback.limiterOn)
        ).clamped()
    }

    fun loadAutoStart(): Boolean = prefs.getBoolean("autoStartBt", true)
    fun saveAutoStart(enabled: Boolean) = prefs.edit().putBoolean("autoStartBt", enabled).apply()

    fun loadSmartAutoPreset(): Boolean = prefs.getBoolean("smartAutoPreset", true)
    fun saveSmartAutoPreset(enabled: Boolean) = prefs.edit().putBoolean("smartAutoPreset", enabled).apply()

    fun loadKeepScreenOn(): Boolean = prefs.getBoolean("keepScreenOn", true)
    fun saveKeepScreenOn(enabled: Boolean) = prefs.edit().putBoolean("keepScreenOn", enabled).apply()

    fun loadAllowPhoneSpeaker(): Boolean = prefs.getBoolean("allowPhoneSpeaker", false)
    fun saveAllowPhoneSpeaker(enabled: Boolean) = prefs.edit().putBoolean("allowPhoneSpeaker", enabled).apply()

    fun loadAec(): Boolean = prefs.getBoolean("platformAec", false)
    fun saveAec(enabled: Boolean) = prefs.edit().putBoolean("platformAec", enabled).apply()

    fun resetDefaults(preset: VocalPreset) {
        val p = preset.params.clamped()
        prefs.edit()
            .putString("preset", preset.name)
            .putFloat("gainDb", p.gainDb)
            .putFloat("gateDb", p.gateDb)
            .putFloat("hpfHz", p.hpfHz)
            .putFloat("reverbWet", p.reverbWet)
            .putFloat("reverbDecay", p.reverbDecay)
            .putFloat("bassDb", p.bassDb)
            .putFloat("trebleDb", p.trebleDb)
            .putBoolean("limiterOn", p.limiterOn)
            .putBoolean("autoStartBt", true)
            .putBoolean("smartAutoPreset", true)
            .putBoolean("keepScreenOn", true)
            .putBoolean("allowPhoneSpeaker", false)
            .putBoolean("platformAec", false)
            .putInt(KEY_PREFS_VERSION, CURRENT_PREFS_VERSION)
            .apply()
    }

    companion object {
        private const val KEY_PREFS_VERSION = "prefsVersion"
        private const val CURRENT_PREFS_VERSION = 2
    }
}
