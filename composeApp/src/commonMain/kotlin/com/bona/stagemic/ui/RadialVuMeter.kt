package com.bona.stagemic.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bona.stagemic.model.MicRunState

@Composable
fun RadialVuMicButton(
    runState: MicRunState,
    level: Float,
    clipped: Boolean,
    accentColor: Color,
    permissionsGranted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val smoothLevel by animateFloatAsState(
        targetValue = if (runState == MicRunState.LIVE || runState == MicRunState.WARMING_UP) level else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.72f),
        label = "vuLevel"
    )

    val ringColor by animateColorAsState(
        targetValue = when {
            !permissionsGranted -> accentColor
            runState == MicRunState.MUTED -> StageColors.AlertCoral
            runState == MicRunState.WARMING_UP -> StageColors.CautionAmber
            runState == MicRunState.LIVE && clipped -> StageColors.AlertCoral
            runState == MicRunState.LIVE && level > 0.75f -> StageColors.CautionAmber
            runState == MicRunState.LIVE -> StageColors.LiveEmerald
            else -> accentColor
        },
        animationSpec = tween(220),
        label = "ringColor"
    )

    val buttonFill by animateColorAsState(
        targetValue = when {
            runState == MicRunState.LIVE -> Color(0xFF0E2B22)
            runState == MicRunState.WARMING_UP -> Color(0xFF2B220E)
            runState == MicRunState.MUTED -> Color(0xFF2E121A)
            else -> StageColors.SurfaceElevated
        },
        animationSpec = tween(220),
        label = "btnFill"
    )

    val title = when {
        !permissionsGranted -> "ENABLE MIC"
        runState == MicRunState.IDLE -> "TAP TO SING"
        runState == MicRunState.WARMING_UP -> "STARTING..."
        runState == MicRunState.LIVE -> "LIVE"
        else -> "MUTED"
    }

    val subtitle = when {
        !permissionsGranted -> "Quick 1-tap setup"
        runState == MicRunState.IDLE -> "Tap once to go live"
        runState == MicRunState.WARMING_UP -> "Smooth fade-in"
        runState == MicRunState.LIVE && clipped -> "Whoa! Slightly too loud"
        runState == MicRunState.LIVE -> "Tap to mute"
        else -> "Tap to unmute"
    }

    Box(
        modifier = modifier.size(236.dp),
        contentAlignment = Alignment.Center
    ) {
        // Ambient reactive glow & radial VU ring
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = size.minDimension / 2f - 18.dp.toPx()

            // Soft outer halo pulse tied directly to voice level
            val haloAlpha = when (runState) {
                MicRunState.LIVE -> 0.14f + smoothLevel * 0.24f
                MicRunState.WARMING_UP -> 0.16f
                MicRunState.MUTED -> 0.12f
                MicRunState.IDLE -> 0.10f
            }
            val haloRadius = baseRadius + 16.dp.toPx() + (smoothLevel * 14.dp.toPx())
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(ringColor.copy(alpha = haloAlpha), Color.Transparent),
                    center = center,
                    radius = haloRadius
                ),
                radius = haloRadius,
                center = center
            )

            // Dim background track
            drawCircle(
                color = StageColors.SurfaceBorder.copy(alpha = 0.6f),
                radius = baseRadius,
                center = center,
                style = Stroke(width = 10.dp.toPx())
            )

            // Live VU arc sweep
            val arcSweep = when (runState) {
                MicRunState.LIVE -> (0.08f + smoothLevel * 0.92f) * 360f
                MicRunState.WARMING_UP -> 120f
                MicRunState.MUTED -> 360f
                MicRunState.IDLE -> 360f
            }
            val arcAlpha = if (runState == MicRunState.IDLE) 0.35f else 0.95f
            drawArc(
                color = ringColor.copy(alpha = arcAlpha),
                startAngle = -90f,
                sweepAngle = arcSweep,
                useCenter = false,
                topLeft = Offset(center.x - baseRadius, center.y - baseRadius),
                size = Size(baseRadius * 2f, baseRadius * 2f),
                style = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        // Tactile circular hero button
        Box(
            modifier = Modifier
                .size(168.dp)
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        listOf(buttonFill.copy(alpha = 1f), StageColors.Surface)
                    )
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = if (runState == MicRunState.MUTED) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                    contentDescription = title,
                    tint = ringColor,
                    modifier = Modifier.size(48.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp,
                    color = StageColors.TextPrimary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = if (clipped && runState == MicRunState.LIVE) StageColors.AlertCoral else StageColors.TextSecondary
                )
            }
        }
    }
}
