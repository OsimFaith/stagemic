package com.bona.stagemic.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.Cable
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bona.stagemic.model.LatencyTier
import com.bona.stagemic.model.OutputRouteType
import com.bona.stagemic.model.StageMicState
import com.bona.stagemic.model.VocalPreset
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StageMicScreen(
    state: StageMicState,
    onPrimaryTap: () -> Unit,
    onStopMic: () -> Unit,
    onPresetSelected: (VocalPreset) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onEchoChange: (Float) -> Unit,
    onGateDbChange: (Float) -> Unit,
    onHpfHzChange: (Float) -> Unit,
    onBassDbChange: (Float) -> Unit,
    onTrebleDbChange: (Float) -> Unit,
    onAutoStartChange: (Boolean) -> Unit,
    onSmartAutoPresetChange: (Boolean) -> Unit,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onAllowPhoneSpeakerChange: (Boolean) -> Unit,
    onScoLowLagChange: (Boolean) -> Unit,
    onPlatformAecChange: (Boolean) -> Unit,
    onResetDefaults: () -> Unit,
    onAntiHowlCut: () -> Unit,
    onSaveCustomPreset: () -> Unit,
    onApplyCustomPreset: () -> Unit,
    onTestLag: () -> Unit,
    onOpenYouTube: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onDismissNotice: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    var showFineTune by remember { mutableStateOf(false) }

    val presetAccent by animateColorAsState(
        targetValue = when (state.activePreset) {
            VocalPreset.NORMAL -> StageColors.PresetNormal
            VocalPreset.KARAOKE -> StageColors.PresetKaraoke
            VocalPreset.BIG_HALL -> StageColors.PresetHall
        },
        animationSpec = tween(350),
        label = "presetAccent"
    )

    val routeColor = when (state.outputRoute.tier) {
        LatencyTier.INSTANT, LatencyTier.GOOD -> StageColors.LiveEmerald
        LatencyTier.HIGH_LAG -> StageColors.CautionAmber
        LatencyTier.LOW_QUALITY, LatencyTier.NO_EXTERNAL -> StageColors.TextSecondary
    }

    val routeIcon = when (state.outputRoute.type) {
        OutputRouteType.WIRED_LOW_LATENCY -> Icons.Rounded.Cable
        OutputRouteType.BT_A2DP, OutputRouteType.BT_LE_AUDIO, OutputRouteType.BT_SCO -> Icons.Rounded.BluetoothConnected
        OutputRouteType.PHONE_SPEAKER -> Icons.Rounded.Bluetooth
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        presetAccent.copy(alpha = 0.14f),
                        StageColors.Background,
                        StageColors.Background
                    )
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. Clean Top Header + Connected Speaker Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "StageMic",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp,
                    color = StageColors.TextPrimary
                )

                Surface(
                    shape = RoundedCornerShape(50),
                    color = StageColors.Surface,
                    border = BorderStroke(1.dp, routeColor.copy(alpha = 0.45f)),
                    onClick = onOpenBluetoothSettings
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = routeIcon,
                            contentDescription = null,
                            tint = routeColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (state.outputRoute.isExternalSpeaker) state.outputRoute.deviceName else "No speaker",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = StageColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 2. Friendly Context Banner (only when helpful!)
            AnimatedVisibility(visible = !state.outputRoute.isExternalSpeaker) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = StageColors.Surface,
                    border = BorderStroke(1.dp, StageColors.CautionAmber.copy(alpha = 0.4f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bluetooth,
                            contentDescription = null,
                            tint = StageColors.CautionAmber,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Connect a speaker to sing",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = StageColors.TextPrimary
                            )
                            Text(
                                text = "Bluetooth speaker or AUX cable avoids loud echo",
                                fontSize = 12.sp,
                                color = StageColors.TextSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        TextButton(onClick = onOpenBluetoothSettings) {
                            Text("Pair", color = StageColors.CautionAmber, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            AnimatedVisibility(visible = state.outputRoute.isExternalSpeaker) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = StageColors.Surface.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, StageColors.SurfaceBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = state.lagMessage ?: state.outputRoute.tier.shortLabel,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = routeColor
                        )
                        if (state.isRunning) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (state.clipped) "Cut Howl!" else "Anti-Howl",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (state.clipped) StageColors.AlertCoral else StageColors.CautionAmber,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (state.clipped) StageColors.AlertCoral.copy(alpha = 0.22f)
                                            else StageColors.CautionAmber.copy(alpha = 0.14f)
                                        )
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onAntiHowlCut()
                                        }
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Stop",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = StageColors.AlertCoral,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onStopMic()
                                        }
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = state.statusNotice != null) {
                state.statusNotice?.let { notice ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onDismissNotice),
                        shape = RoundedCornerShape(12.dp),
                        color = StageColors.AlertCoral.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, StageColors.AlertCoral.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = notice,
                            fontSize = 12.sp,
                            color = StageColors.TextPrimary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 3. Center Hero — Huge One-Tap Mic Button + Live VU Ring
            RadialVuMicButton(
                runState = state.runState,
                level = state.normalizedLevel,
                clipped = state.clipped,
                accentColor = presetAccent,
                permissionsGranted = state.permissionsGranted,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onPrimaryTap()
                }
            )

            Spacer(modifier = Modifier.height(22.dp))

            // 4. Three Simple Sound Presets
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                VocalPreset.entries.forEach { preset ->
                    val selected = state.activePreset == preset
                    val chipColor = when (preset) {
                        VocalPreset.NORMAL -> StageColors.PresetNormal
                        VocalPreset.KARAOKE -> StageColors.PresetKaraoke
                        VocalPreset.BIG_HALL -> StageColors.PresetHall
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (selected) chipColor.copy(alpha = 0.22f) else StageColors.Surface)
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) chipColor else StageColors.SurfaceBorder,
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPresetSelected(preset)
                            }
                            .padding(vertical = 13.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = preset.displayName,
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) StageColors.TextPrimary else StageColors.TextSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 5. Just TWO Friendly Sliders on the Main Screen
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = StageColors.Surface,
                border = BorderStroke(1.dp, StageColors.SurfaceBorder)
            ) {
                Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                    SimpleSliderRow(
                        icon = Icons.AutoMirrored.Rounded.VolumeUp,
                        label = "Mic Volume",
                        valueText = "${(state.params.volumeFraction * 100).roundToInt()}%",
                        value = state.params.volumeFraction,
                        accent = StageColors.LiveEmerald,
                        onValueChange = onVolumeChange
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    SimpleSliderRow(
                        icon = Icons.Rounded.GraphicEq,
                        label = "Echo",
                        valueText = "${(state.params.echoFraction * 100).roundToInt()}%",
                        value = state.params.echoFraction,
                        accent = presetAccent,
                        onValueChange = onEchoChange
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // 6. Primary Friendly Actions: Open YouTube + Fine Tune
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onOpenYouTube,
                    modifier = Modifier
                        .weight(1.45f)
                        .height(54.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFFF0033),
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open YouTube", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = { showFineTune = true },
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, StageColors.SurfaceBorder)
                ) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, tint = StageColors.TextPrimary, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Fine Tune", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = StageColors.TextPrimary)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Keeps singing in the background while YouTube plays",
                fontSize = 12.sp,
                color = StageColors.TextSecondary.copy(alpha = 0.85f)
            )
        }
    }

    // Collapsible Fine-Tune Sheet (keeps main screen super simple!)
    if (showFineTune) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showFineTune = false },
            sheetState = sheetState,
            containerColor = StageColors.Surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 26.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Fine Tune",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = StageColors.TextPrimary
                    )
                    TextButton(onClick = onResetDefaults) {
                        Text("Reset defaults", color = StageColors.PresetNormal, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Optional tweaks — defaults already work great",
                    fontSize = 13.sp,
                    color = StageColors.TextSecondary
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Lag probe button
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = StageColors.SurfaceElevated,
                    border = BorderStroke(1.dp, StageColors.SurfaceBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Speed, contentDescription = null, tint = StageColors.LiveEmerald)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Test speaker delay", fontWeight = FontWeight.SemiBold, color = StageColors.TextPrimary)
                            Text(
                                text = state.lagMessage ?: state.outputRoute.tier.tip,
                                fontSize = 12.sp,
                                color = StageColors.TextSecondary
                            )
                        }
                        TextButton(
                            onClick = onTestLag,
                            enabled = state.isRunning && !state.testingLag
                        ) {
                            Text(if (state.testingLag) "Testing..." else "Test")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Bass / Treble vocal EQ
                val bassText = if (state.params.bassDb > 0.05f) "+${state.params.bassDb.roundToInt()} dB" else "${state.params.bassDb.roundToInt()} dB"
                Text(
                    text = "Bass warmth ($bassText)",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = StageColors.TextPrimary
                )
                Slider(
                    value = state.params.bassDb,
                    onValueChange = onBassDbChange,
                    valueRange = -8f..8f,
                    colors = SliderDefaults.colors(
                        thumbColor = StageColors.PresetKaraoke,
                        activeTrackColor = StageColors.PresetKaraoke
                    )
                )

                val trebleText = if (state.params.trebleDb > 0.05f) "+${state.params.trebleDb.roundToInt()} dB" else "${state.params.trebleDb.roundToInt()} dB"
                Text(
                    text = "Treble clarity ($trebleText)",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = StageColors.TextPrimary
                )
                Slider(
                    value = state.params.trebleDb,
                    onValueChange = onTrebleDbChange,
                    valueRange = -8f..8f,
                    colors = SliderDefaults.colors(
                        thumbColor = StageColors.PresetHall,
                        activeTrackColor = StageColors.PresetHall
                    )
                )

                Spacer(modifier = Modifier.height(6.dp))

                // Save / Load Custom Preset ("My Sound")
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = StageColors.SurfaceElevated,
                    border = BorderStroke(1.dp, StageColors.SurfaceBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("My Sound", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = StageColors.TextPrimary)
                            Text(
                                text = if (state.hasSavedCustomPreset) "Your saved vocal mix" else "Save your favorite sliders",
                                fontSize = 11.sp,
                                color = StageColors.TextSecondary
                            )
                        }
                        if (state.hasSavedCustomPreset) {
                            TextButton(onClick = onApplyCustomPreset) {
                                Text("Load", color = StageColors.LiveEmerald, fontWeight = FontWeight.Bold)
                            }
                        }
                        TextButton(onClick = onSaveCustomPreset) {
                            Text("Save", color = StageColors.PresetNormal, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Anti-hiss noise gate
                Text(
                    text = "Anti-hiss gate (${state.params.gateDb.roundToInt()} dB)",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = StageColors.TextPrimary
                )
                Slider(
                    value = state.params.gateDb,
                    onValueChange = onGateDbChange,
                    valueRange = -60f..-18f,
                    colors = SliderDefaults.colors(
                        thumbColor = StageColors.LiveEmerald,
                        activeTrackColor = StageColors.LiveEmerald
                    )
                )

                // Low-cut filter
                Text(
                    text = "Low-cut rumble filter (${state.params.hpfHz.roundToInt()} Hz)",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = StageColors.TextPrimary
                )
                Slider(
                    value = state.params.hpfHz,
                    onValueChange = onHpfHzChange,
                    valueRange = 60f..200f,
                    colors = SliderDefaults.colors(
                        thumbColor = StageColors.PresetNormal,
                        activeTrackColor = StageColors.PresetNormal
                    )
                )

                Spacer(modifier = Modifier.height(8.dp))

                SettingToggleRow(
                    title = "Smart preset by speaker",
                    subtitle = "Normal (0% Echo) on Bluetooth, Karaoke on wired AUX",
                    checked = state.smartAutoPreset,
                    onCheckedChange = onSmartAutoPresetChange
                )
                SettingToggleRow(
                    title = "Keep screen awake while singing",
                    subtitle = "Prevents screen timeout during live sessions",
                    checked = state.keepScreenOn,
                    onCheckedChange = onKeepScreenOnChange
                )
                SettingToggleRow(
                    title = "Auto-start when speaker connects",
                    subtitle = "Starts smoothly when app is open (notifies in background)",
                    checked = state.autoStartOnBtConnect,
                    onCheckedChange = onAutoStartChange
                )
                SettingToggleRow(
                    title = "Extra echo reduction",
                    subtitle = "Helpful if speaker is close (can soften long notes)",
                    checked = state.platformAecEnabled,
                    onCheckedChange = onPlatformAecChange
                )
                SettingToggleRow(
                    title = "Low-delay call mode (BT SCO)",
                    subtitle = "Lower Bluetooth lag, but phone-call voice quality",
                    checked = state.scoLowLagEnabled,
                    onCheckedChange = onScoLowLagChange
                )
                SettingToggleRow(
                    title = "Allow phone speaker testing",
                    subtitle = "Keep OFF to avoid loud feedback squeals",
                    checked = state.allowPhoneSpeaker,
                    onCheckedChange = onAllowPhoneSpeakerChange
                )

                if (state.isRunning) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = {
                            onStopMic()
                            showFineTune = false
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StageColors.AlertCoral.copy(alpha = 0.2f),
                            contentColor = StageColors.AlertCoral
                        )
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Turn Off Mic", fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "StageMic v1.2.0 · Audio stays 100% on your phone (never recorded or uploaded)",
                    fontSize = 11.sp,
                    color = StageColors.TextSecondary.copy(alpha = 0.7f)
                )
            }
        }
    }
}

@Composable
private fun SimpleSliderRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    valueText: String,
    value: Float,
    accent: Color,
    onValueChange: (Float) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = StageColors.TextPrimary,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = valueText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = accent
        )
    }
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = 0f..1f,
        colors = SliderDefaults.colors(
            thumbColor = accent,
            activeTrackColor = accent,
            inactiveTrackColor = StageColors.SurfaceBorder
        )
    )
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = StageColors.TextPrimary)
            Text(subtitle, fontSize = 12.sp, color = StageColors.TextSecondary)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedTrackColor = StageColors.LiveEmerald)
        )
    }
}
