package com.example.frontbypasscamera.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.hardware.display.DisplayManager
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.frontbypasscamera.camera.CameraSessionState
import com.example.frontbypasscamera.camera.FrontCameraViewModel
import com.example.frontbypasscamera.camera.OplusCompat
import com.example.frontbypasscamera.storage.MediaStoreUtils
import com.example.frontbypasscamera.upi.UpiQrHelper
import kotlinx.coroutines.delay

@Composable
fun CameraScreen(viewModel: FrontCameraViewModel, activity: ComponentActivity) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val session by viewModel.sessionState.collectAsStateWithLifecycle()
    val controls by viewModel.controlsState.collectAsStateWithLifecycle()
    val surfaceReq by viewModel.surfaceRequests.collectAsStateWithLifecycle()
    var retryNonce by remember { mutableIntStateOf(0) }
    var showLast by remember { mutableStateOf(false) }
    var showGrid by remember { mutableStateOf(false) }
    var crop43 by remember { mutableStateOf(false) }

    val upiLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        viewModel.showStatusMessage(UpiQrHelper.extractUpiResultSummary(res.data) ?: "Returned from UPI app")
    }

    // Hold wake lock only while a live scanner (UPI or Doc) is active for lower battery drain
    DisposableEffect(activity, controls.isUpiScanEnabled, controls.isDocScanEnabled) {
        val keepAwake = controls.isUpiScanEnabled || controls.isDocScanEnabled
        if (keepAwake) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity.window.attributes = activity.window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        }
    }
    DisposableEffect(ctx) {
        val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val l = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int) = Unit
            override fun onDisplayRemoved(id: Int) = Unit
            override fun onDisplayChanged(id: Int) {
                viewModel.updateTargetRotation(activity.display?.rotation ?: Surface.ROTATION_0)
                viewModel.getCamera2FallbackController()?.refreshTransform()
            }
        }
        dm?.registerDisplayListener(l, null)
        onDispose { dm?.unregisterDisplayListener(l) }
    }
    DisposableEffect(owner, retryNonce) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> viewModel.startFrontCameraSession(owner, activity.display?.rotation ?: Surface.ROTATION_0)
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> viewModel.pauseAndReleaseCamera()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(obs)
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) viewModel.startFrontCameraSession(owner, activity.display?.rotation ?: Surface.ROTATION_0)
        onDispose { owner.lifecycle.removeObserver(obs); viewModel.pauseAndReleaseCamera() }
    }
    LaunchedEffect(controls.isScreenFlashOverlayVisible) {
        activity.window.attributes = activity.window.attributes.apply {
            screenBrightness = if (controls.isScreenFlashOverlayVisible) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }
    LaunchedEffect(session, controls.isUpiScanEnabled, controls.isDocScanEnabled, controls.detectedUpiPayment) {
        if (session is CameraSessionState.Camera2FallbackActive && controls.isUpiScanEnabled && controls.detectedUpiPayment == null) {
            var flip = false
            val interval = if (controls.isDocScanEnabled) 750L else 500L
            while (true) {
                delay(interval)
                viewModel.getCamera2FallbackController()?.grabPreviewBitmap()?.let { viewModel.analyzeFallbackBitmap(it, flip); flip = !flip }
            }
        }
    }
    LaunchedEffect(controls.statusMessage) { if (controls.statusMessage != null) { delay(2400L); viewModel.clearStatusMessage() } }

    when (val cur = session) {
        is CameraSessionState.DiagnosticError -> CameraDiagnosticScreen(cur) { retryNonce++ }
        else -> Box(Modifier.fillMaxSize().background(Color.Black)) {
            when (cur) {
                is CameraSessionState.Probing -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
                is CameraSessionState.CameraXActive -> surfaceReq?.let { CameraXViewfinder(it, implementationMode = OplusCompat.preferredViewfinderMode(), modifier = Modifier.fillMaxSize()) }
                is CameraSessionState.Camera2FallbackActive -> viewModel.getCamera2FallbackController()?.let { ctl ->
                    AndroidView({ TextureView(it).also(ctl::attachTextureView) }, Modifier.fillMaxSize())
                }
                is CameraSessionState.DiagnosticError -> Unit
            }
            if (crop43) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight(0.11f).background(Color.Black.copy(alpha = 0.78f)))
                    Box(Modifier.fillMaxWidth().fillMaxHeight(0.11f).background(Color.Black.copy(alpha = 0.78f)))
                }
            }
            if (showGrid) {
                Canvas(Modifier.fillMaxSize()) {
                    val c = Color.White.copy(alpha = 0.2f)
                    drawLine(c, androidx.compose.ui.geometry.Offset(size.width / 3f, 0f), androidx.compose.ui.geometry.Offset(size.width / 3f, size.height), 1.dp.toPx())
                    drawLine(c, androidx.compose.ui.geometry.Offset(size.width * 2f / 3f, 0f), androidx.compose.ui.geometry.Offset(size.width * 2f / 3f, size.height), 1.dp.toPx())
                    drawLine(c, androidx.compose.ui.geometry.Offset(0f, size.height / 3f), androidx.compose.ui.geometry.Offset(size.width, size.height / 3f), 1.dp.toPx())
                    drawLine(c, androidx.compose.ui.geometry.Offset(0f, size.height * 2f / 3f), androidx.compose.ui.geometry.Offset(size.width, size.height * 2f / 3f), 1.dp.toPx())
                }
            }
            AnimatedVisibility(controls.isScreenFlashOverlayVisible, Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.96f))) }
            AnimatedVisibility(controls.showShutterPulse, Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.35f))) }

            // Minimal top corners (grid + status + FULL / 4:3)
            Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp, vertical = 12.dp).align(Alignment.TopCenter), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(onClick = { showGrid = !showGrid }, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.GridOn, "Toggle grid", tint = if (showGrid) Color(0xFFFDE68A) else Color.White)
                }
                controls.statusMessage?.let { Text(it, color = Color.White, fontSize = 12.sp) } ?: Spacer(Modifier.width(1.dp))
                Box(Modifier.clip(RoundedCornerShape(8.dp)).border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.35f)).clickable { crop43 = !crop43 }.padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Text(if (crop43) "4:3" else "FULL", color = Color.White, fontSize = 11.sp)
                }
            }

            // Bottom-left last captured thumbnail
            Box(Modifier.align(Alignment.BottomStart).windowInsetsPadding(WindowInsets.navigationBars).padding(start = 18.dp, bottom = 22.dp)) {
                if (controls.lastCapturedUri != null) {
                    Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).border(2.dp, Color.White, RoundedCornerShape(12.dp)).clickable { showLast = true }) {
                        controls.lastCapturedThumbnail?.let { bmp -> Image(bmp.asImageBitmap(), "Last shot", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    }
                } else {
                    Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.CameraAlt, null, tint = Color.White.copy(alpha = 0.45f))
                    }
                }
            }

            // Bottom-right one-handed radial dial (NO rear flip button)
            RadialCameraDial(
                controls = controls,
                onSelectMode = { viewModel.selectMode(it) },
                onCapture = { viewModel.capturePhoto() },
                onToggleFlash = { viewModel.toggleScreenFlash() },
                onToggleSound = { viewModel.toggleSound() },
                onToggleMirror = { viewModel.toggleMirrorSelfie() },
                onToggleAuto = { viewModel.toggleDocAutoCapture() },
                modifier = Modifier.align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.navigationBars)
            )
        }
    }
    controls.lastCapturedUri?.takeIf { showLast }?.let { uri ->
        LastPhotoDialog(uri, controls.lastCapturedThumbnail,
            onViewExternal = { runCatching { ctx.startActivity(MediaStoreUtils.createViewIntent(it)) } },
            onShare = { runCatching { ctx.startActivity(MediaStoreUtils.createShareIntent(it)) } },
            onDismiss = { showLast = false })
    }
    controls.detectedUpiPayment?.let { upi ->
        UpiPayDialog(upi, UpiQrHelper.isGPayInstalled(ctx), UpiQrHelper.hasAnyUpiApp(ctx),
            onPayWithGPay = { viewModel.dismissUpiDialog(); try { upiLauncher.launch(UpiQrHelper.createGPayIntent(Uri.parse(it.rawUriString))) } catch (_: ActivityNotFoundException) { Toast.makeText(ctx, "GPay not found", Toast.LENGTH_SHORT).show() } },
            onPayWithOtherUpi = { viewModel.dismissUpiDialog(); runCatching { upiLauncher.launch(UpiQrHelper.createGenericUpiIntent(Uri.parse(it.rawUriString))) } },
            onDismiss = { viewModel.dismissUpiDialog() })
    }
}