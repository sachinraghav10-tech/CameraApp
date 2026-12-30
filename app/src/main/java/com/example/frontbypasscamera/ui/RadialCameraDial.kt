package com.example.frontbypasscamera.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.frontbypasscamera.camera.CameraArcMode
import com.example.frontbypasscamera.camera.CameraUiControlsState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private data class DialModeItem(val mode: CameraArcMode, val angleDeg: Double, val icon: ImageVector)

@Composable
fun RadialCameraDial(
    controls: CameraUiControlsState,
    onSelectMode: (CameraArcMode) -> Unit,
    onCapture: () -> Unit,
    onToggleFlash: () -> Unit,
    onToggleSound: () -> Unit,
    onToggleMirror: () -> Unit,
    onToggleAuto: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val dialSize = 256.dp
    val cx = 200f / 256f
    val cy = 200f / 256f
    val rOuter = 188f / 256f
    val rInner = 68f / 256f
    val rMode = 124f / 256f
    val isDoc = controls.activeMode == CameraArcMode.DOC || controls.activeMode == CameraArcMode.SMART
    val accent = if (isDoc) Color(0xFF34D399) else Color(0xFFFDE68A)

    val modes = listOf(
        DialModeItem(CameraArcMode.PHOTO, 176.0, Icons.Rounded.CameraAlt),
        DialModeItem(CameraArcMode.UPI, 148.0, Icons.Rounded.QrCodeScanner),
        DialModeItem(CameraArcMode.DOC, 120.0, Icons.Rounded.DocumentScanner),
        DialModeItem(CameraArcMode.SMART, 92.0, Icons.Rounded.Layers)
    )
    val activeAngle = modes.firstOrNull { it.mode == controls.activeMode }?.angleDeg ?: 148.0

    Box(modifier = modifier.size(width = 336.dp, height = 326.dp)) {
        // Diagonal quick-toggle frosted strip (Mirror & Auto) with upright icons/labels
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = (-168).dp, y = (-178).dp)
                .rotate(-29f)
                .clip(CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                .background(Color.Black.copy(alpha = 0.48f))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                Modifier.size(44.dp).rotate(29f).clip(CircleShape)
                    .background(if (controls.isMirrorSelfieEnabled) Color.White else Color.Transparent)
                    .clickable { onToggleMirror() },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.Flip, "Mirror save", tint = if (controls.isMirrorSelfieEnabled) Color(0xFF0D0F12) else Color.White, modifier = Modifier.size(16.dp))
                    Text("Mirror", fontSize = 8.sp, color = if (controls.isMirrorSelfieEnabled) Color(0xFF0D0F12) else Color.White)
                }
            }
            Box(
                Modifier.size(44.dp).rotate(29f).clip(CircleShape)
                    .background(if (controls.isDocAutoCaptureEnabled && controls.isDocScanEnabled) Color(0xFF10B981) else Color.Transparent)
                    .clickable { onToggleAuto() },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.CenterFocusStrong, "Auto capture", tint = if (controls.isDocAutoCaptureEnabled && controls.isDocScanEnabled) Color(0xFF04140E) else Color.White, modifier = Modifier.size(16.dp))
                    Text("Auto", fontSize = 8.sp, color = if (controls.isDocAutoCaptureEnabled && controls.isDocScanEnabled) Color(0xFF04140E) else Color.White)
                }
            }
        }

        // Two floating circular buttons above the arc (Flash + Sound — NO rear flip button)
        Box(
            Modifier.align(Alignment.BottomEnd).offset(x = (-90).dp, y = (-266).dp).size(44.dp)
                .clip(CircleShape)
                .border(1.dp, if (controls.isScreenFlashEnabled) Color(0xFFFDE68A) else Color.White.copy(alpha = 0.22f), CircleShape)
                .background(if (controls.isScreenFlashEnabled) Color(0x40FDE68A) else Color.Black.copy(alpha = 0.48f))
                .clickable { onToggleFlash() },
            contentAlignment = Alignment.Center
        ) {
            Icon(if (controls.isScreenFlashEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff, "Screen flash", tint = if (controls.isScreenFlashEnabled) Color(0xFFFDE68A) else Color.White, modifier = Modifier.size(18.dp))
        }
        Box(
            Modifier.align(Alignment.BottomEnd).offset(x = (-24).dp, y = (-276).dp).size(44.dp)
                .clip(CircleShape)
                .border(1.dp, Color.White.copy(alpha = if (controls.isSoundEnabled) 0.4f else 0.2f), CircleShape)
                .background(Color.White.copy(alpha = if (controls.isSoundEnabled) 0.22f else 0.08f))
                .clickable { onToggleSound() },
            contentAlignment = Alignment.Center
        ) {
            Icon(if (controls.isSoundEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff, "Scan sounds", tint = if (controls.isSoundEnabled) Color.White else Color(0xFF9AA3B2), modifier = Modifier.size(18.dp))
        }

        // Quarter-circle radial dial anchored flush at bottom-right
        Box(Modifier.align(Alignment.BottomEnd).size(dialSize)) {
            Canvas(Modifier.fillMaxSize()) {
                val center = Offset(size.width * cx, size.height * cy)
                val outerR = size.width * rOuter
                val innerR = size.width * rInner
                drawCircle(
                    brush = Brush.radialGradient(listOf(Color(0xD80D0F12), Color(0xB014181E), Color(0x7020252E)), center, outerR),
                    radius = outerR, center = center
                )
                drawCircle(Color.White.copy(alpha = 0.22f), outerR, center, style = Stroke(width = 1.2.dp.toPx()))
                for (i in 0..40) {
                    val ang = (192.0 - i * 2.9) * PI / 180.0
                    val major = i % 5 == 0
                    val r1 = outerR * (if (major) 0.88f else 0.915f)
                    val r2 = outerR * 0.96f
                    drawLine(
                        color = Color.White.copy(alpha = if (major) 0.58f else 0.26f),
                        start = Offset(center.x + (r1 * cos(ang)).toFloat(), center.y - (r1 * sin(ang)).toFloat()),
                        end = Offset(center.x + (r2 * cos(ang)).toFloat(), center.y - (r2 * sin(ang)).toFloat()),
                        strokeWidth = (if (major) 1.4.dp else 0.9.dp).toPx(),
                        cap = StrokeCap.Round
                    )
                }
                drawCircle(Color(0xDC0A0C0F), innerR, center)
                drawCircle(Color.White.copy(alpha = 0.18f), innerR, center, style = Stroke(width = 1.2.dp.toPx()))
                val dotRad = activeAngle * PI / 180.0
                val dotR = outerR * 0.935f
                drawCircle(accent, 5.dp.toPx(), Offset(center.x + (dotR * cos(dotRad)).toFloat(), center.y - (dotR * sin(dotRad)).toFloat()))
            }

            val sizePx = with(density) { dialSize.toPx() }
            val btnHalfPx = with(density) { 24.dp.toPx() }
            for (item in modes) {
                val rad = item.angleDeg * PI / 180.0
                val x = (sizePx * cx + sizePx * rMode * cos(rad) - btnHalfPx).roundToInt()
                val y = (sizePx * cy - sizePx * rMode * sin(rad) - btnHalfPx).roundToInt()
                val active = controls.activeMode == item.mode
                Box(
                    Modifier.offset { IntOffset(x, y) }.size(48.dp).clip(CircleShape).clickable { onSelectMode(item.mode) },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(item.icon, item.mode.label, tint = if (active) accent else Color.White.copy(alpha = 0.72f), modifier = Modifier.size(18.dp))
                        Text(item.mode.label, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = if (active) accent else Color.White.copy(alpha = 0.72f))
                    }
                }
            }

            // Primary Shutter Button inside inner hub
            val shutterHalfPx = with(density) { 36.dp.toPx() }
            val sx = (sizePx * cx - shutterHalfPx).roundToInt()
            val sy = (sizePx * cy - shutterHalfPx).roundToInt()
            Box(
                Modifier.offset { IntOffset(sx, sy) }.size(72.dp).clip(CircleShape)
                    .border(3.dp, if (isDoc) Color(0xFF34D399) else Color.White, CircleShape)
                    .padding(6.dp).clip(CircleShape)
                    .background(if (controls.isCapturing || isDoc) Color(0xFF10B981) else Color.White)
                    .clickable(enabled = !controls.isCapturing) { onCapture() },
                contentAlignment = Alignment.Center
            ) {
                if (isDoc && !controls.isCapturing) {
                    Icon(Icons.Rounded.DocumentScanner, "Scan document", tint = Color(0xFF04140E), modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}