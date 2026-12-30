package com.example.frontbypasscamera.camera

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.camera.core.*
import androidx.camera.core.CameraState as CxCameraState
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import androidx.lifecycle.viewModelScope
import com.example.frontbypasscamera.document.DocumentEnhanceMode
import com.example.frontbypasscamera.document.DocumentScannerHelper
import com.example.frontbypasscamera.sound.ScanSoundHelper
import com.example.frontbypasscamera.storage.MediaStoreUtils
import com.example.frontbypasscamera.upi.UpiPaymentData
import com.example.frontbypasscamera.upi.UpiQrHelper
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

enum class CameraArcMode(val label: String) { PHOTO("Photo"), UPI("UPI"), DOC("Doc"), SMART("Smart") }

sealed interface CameraSessionState {
    data object Probing : CameraSessionState
    data class CameraXActive(val probe: FrontCameraProbeResult) : CameraSessionState
    data class Camera2FallbackActive(val probe: FrontCameraProbeResult, val fallbackReason: String) : CameraSessionState
    data class DiagnosticError(val title: String, val errorCode: Int?, val errorMessage: String, val skippedCameraErrors: List<String>, val engine: String) : CameraSessionState
}

data class CameraUiControlsState(
    val activeMode: CameraArcMode = CameraArcMode.UPI,
    val isScreenFlashEnabled: Boolean = false,
    val isScreenFlashOverlayVisible: Boolean = false,
    val isMirrorSelfieEnabled: Boolean = false,
    val isUpiScanEnabled: Boolean = true,
    val isDocScanEnabled: Boolean = false,
    val isDocAutoCaptureEnabled: Boolean = true,
    val isSoundEnabled: Boolean = true,
    val detectedUpiPayment: UpiPaymentData? = null,
    val isCapturing: Boolean = false,
    val showShutterPulse: Boolean = false,
    val lastCapturedUri: Uri? = null,
    val lastCapturedThumbnail: Bitmap? = null,
    val statusMessage: String? = null
)

class FrontCameraViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val _sessionState = MutableStateFlow<CameraSessionState>(CameraSessionState.Probing)
    val sessionState: StateFlow<CameraSessionState> = _sessionState.asStateFlow()
    private val _controlsState = MutableStateFlow(CameraUiControlsState())
    val controlsState: StateFlow<CameraUiControlsState> = _controlsState.asStateFlow()
    private val _surfaceRequests = MutableStateFlow<SurfaceRequest?>(null)
    val surfaceRequests: StateFlow<SurfaceRequest?> = _surfaceRequests.asStateFlow()

    private var cameraProvider: ProcessCameraProvider? = null
    private var boundCamera: Camera? = null
    private var previewUseCase: Preview? = null
    private var imageCaptureUseCase: ImageCapture? = null
    private var imageAnalysisUseCase: ImageAnalysis? = null
    private var cameraStateObserver: Observer<CxCameraState>? = null
    private var camera2Fallback: Camera2FallbackController? = null
    private var openWatchdogJob: Job? = null
    private var captureWatchdogJob: Job? = null
    private var hasRetriedOpenHang = false

    private val soundHelper = ScanSoundHelper(appContext)
    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private val isProcessingQr = AtomicBoolean(false)
    private val qrScanner by lazy {
        BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build())
    }
    @Volatile private var lastScanMs = 0L
    @Volatile private var lastDismissedQr: String? = null
    @Volatile private var lastDismissedMs = 0L

    fun selectMode(mode: CameraArcMode) = _controlsState.update {
        val upi = mode == CameraArcMode.UPI || mode == CameraArcMode.SMART
        val doc = mode == CameraArcMode.DOC || mode == CameraArcMode.SMART
        it.copy(activeMode = mode, isUpiScanEnabled = upi, isDocScanEnabled = doc, detectedUpiPayment = if (upi) it.detectedUpiPayment else null, statusMessage = "${mode.label} mode")
    }
    fun toggleScreenFlash() = _controlsState.update {
        val next = !it.isScreenFlashEnabled
        imageCaptureUseCase?.flashMode = if (next) ImageCapture.FLASH_MODE_SCREEN else ImageCapture.FLASH_MODE_OFF
        it.copy(isScreenFlashEnabled = next)
    }
    fun toggleMirrorSelfie() = _controlsState.update { it.copy(isMirrorSelfieEnabled = !it.isMirrorSelfieEnabled) }
    fun toggleDocAutoCapture() = _controlsState.update {
        val enableDoc = it.activeMode == CameraArcMode.DOC || it.activeMode == CameraArcMode.SMART
        val next = if (enableDoc) !it.isDocAutoCaptureEnabled else true
        it.copy(activeMode = if (enableDoc) it.activeMode else CameraArcMode.DOC, isDocScanEnabled = true, isDocAutoCaptureEnabled = next)
    }
    fun toggleSound() = _controlsState.update {
        val next = !it.isSoundEnabled
        if (!next) soundHelper.release()
        it.copy(isSoundEnabled = next)
    }
    fun toggleUpiScan() = _controlsState.update {
        val next = !it.isUpiScanEnabled
        it.copy(isUpiScanEnabled = next, detectedUpiPayment = if (next) it.detectedUpiPayment else null)
    }
    fun dismissUpiDialog() {
        lastDismissedQr = _controlsState.value.detectedUpiPayment?.rawUriString
        lastDismissedMs = System.currentTimeMillis()
        _controlsState.update { it.copy(detectedUpiPayment = null) }
    }
    fun showStatusMessage(msg: String) = _controlsState.update { it.copy(statusMessage = msg) }
    fun clearStatusMessage() = _controlsState.update { it.copy(statusMessage = null) }
    fun updateTargetRotation(rot: Int) {
        previewUseCase?.targetRotation = rot
        imageCaptureUseCase?.targetRotation = rot
        imageAnalysisUseCase?.targetRotation = rot
    }
    fun getCamera2FallbackController(): Camera2FallbackController? = camera2Fallback

    fun startFrontCameraSession(lifecycleOwner: LifecycleOwner, displayRotation: Int) {
        viewModelScope.launch {
            _sessionState.value = CameraSessionState.Probing
            unbindCameraX(); releaseCamera2()
            val probe = withContext(Dispatchers.Default) { CameraBypassHelper.probeFrontCameraSafely(appContext) }
            if (!probe.isFrontAvailable || probe.frontCameraId == null) {
                _sessionState.value = CameraSessionState.DiagnosticError("Front Camera Unavailable", probe.frontErrorCode, probe.frontErrorMessage ?: "Unavailable", probe.skippedCameraErrors, "CameraManager Probe")
                return@launch
            }
            if (CameraBypassHelper.debugForceCamera2Fallback) {
                activateCamera2Fallback(probe, "Forced Camera2 bypass")
                return@launch
            }
            try {
                val provider = ProcessCameraProvider.awaitInstance(appContext)
                cameraProvider = provider
                val selector = CameraBypassHelper.frontOnlySelector()
                if (!provider.hasCamera(selector)) error("hasCamera(FRONT) returned false")

                val screenFlash = object : ImageCapture.ScreenFlash {
                    override fun apply(exp: Long, listener: ImageCapture.ScreenFlashListener) {
                        _controlsState.update { it.copy(isScreenFlashOverlayVisible = true) }
                        mainHandler.postDelayed({ listener.onCompleted() }, 180L)
                    }
                    override fun clear() { _controlsState.update { it.copy(isScreenFlashOverlayVisible = false) } }
                }
                val preview = Preview.Builder()
                    .setResolutionSelector(OplusCompat.previewResolutionSelector())
                    .setTargetRotation(displayRotation)
                    .setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY)
                    .build().apply { setSurfaceProvider { _surfaceRequests.value = it } }
                val imageCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setResolutionSelector(OplusCompat.imageCaptureResolutionSelector())
                    .setJpegQuality(95)
                    .setTargetRotation(displayRotation)
                    .setScreenFlash(screenFlash)
                    .setFlashMode(if (_controlsState.value.isScreenFlashEnabled) ImageCapture.FLASH_MODE_SCREEN else ImageCapture.FLASH_MODE_OFF)
                    .build()
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(OplusCompat.qrAnalysisResolutionSelector())
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setTargetRotation(displayRotation)
                    .build().apply { setAnalyzer(analysisExecutor) { analyzeCameraXFrame(it) } }

                provider.unbindAll()
                val camera = try {
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture, analysis)
                } catch (e: IllegalArgumentException) {
                    provider.unbindAll()
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture)
                }
                previewUseCase = preview; imageCaptureUseCase = imageCapture; imageAnalysisUseCase = analysis; boundCamera = camera
                observeCameraX(lifecycleOwner, camera, probe, displayRotation)
                _sessionState.value = CameraSessionState.CameraXActive(probe)
            } catch (t: Throwable) {
                unbindCameraX()
                activateCamera2Fallback(probe, "CameraX failed: ${t.message}")
            }
        }
    }

    private fun observeCameraX(owner: LifecycleOwner, cam: Camera, probe: FrontCameraProbeResult, rot: Int) {
        openWatchdogJob?.cancel()
        openWatchdogJob = viewModelScope.launch {
            delay(3000L)
            if (cam.cameraInfo.cameraState.value?.type != CxCameraState.Type.OPEN) {
                if (!hasRetriedOpenHang) { hasRetriedOpenHang = true; startFrontCameraSession(owner, rot) }
                else { unbindCameraX(); activateCamera2Fallback(probe, "ColorOS CameraX open hang") }
            }
        }
        val obs = Observer<CxCameraState> { st ->
            if (st.type == CxCameraState.Type.OPEN) { hasRetriedOpenHang = false; openWatchdogJob?.cancel() }
            st.error?.let { err ->
                val (code, msg) = CameraBypassHelper.mapCameraXError(appContext, err)
                if (err.type == CxCameraState.ErrorType.CRITICAL || code == CxCameraState.ERROR_CAMERA_DISABLED || code == CxCameraState.ERROR_CAMERA_FATAL_ERROR) {
                    openWatchdogJob?.cancel(); unbindCameraX()
                    _sessionState.value = CameraSessionState.DiagnosticError("Front Camera Error", code, msg, probe.skippedCameraErrors, "CameraX")
                } else showStatusMessage("$msg (code $code)")
            }
        }
        cameraStateObserver = obs
        cam.cameraInfo.cameraState.observe(owner, obs)
    }

    private fun activateCamera2Fallback(probe: FrontCameraProbeResult, reason: String) {
        val id = probe.frontCameraId ?: return
        camera2Fallback = Camera2FallbackController(
            appContext, id, probe.sensorOrientation,
            onSessionReady = { showStatusMessage("Camera2 front bypass active (ID $id)") },
            onError = { code, msg -> releaseCamera2(); _sessionState.value = CameraSessionState.DiagnosticError("Camera2 Fallback Error", code, msg, probe.skippedCameraErrors, "Camera2") }
        ).also { it.start() }
        _sessionState.value = CameraSessionState.Camera2FallbackActive(probe, reason)
    }

    @OptIn(ExperimentalGetImage::class)
    private fun analyzeCameraXFrame(proxy: ImageProxy) {
        val c = _controlsState.value; val now = System.currentTimeMillis()
        if (!c.isUpiScanEnabled || c.detectedUpiPayment != null || now - lastScanMs < 250L || !isProcessingQr.compareAndSet(false, true)) {
            proxy.close(); return
        }
        val img = proxy.image ?: run { isProcessingQr.set(false); proxy.close(); return }
        lastScanMs = now
        qrScanner.process(InputImage.fromMediaImage(img, proxy.imageInfo.rotationDegrees))
            .addOnSuccessListener { handleBarcodes(it) }
            .addOnCompleteListener { isProcessingQr.set(false); proxy.close() }
    }

    fun analyzeFallbackBitmap(bitmap: Bitmap, mirror: Boolean) {
        val c = _controlsState.value
        if (!c.isUpiScanEnabled || c.detectedUpiPayment != null || !isProcessingQr.compareAndSet(false, true)) {
            bitmap.recycle(); return
        }
        val scanBmp = if (mirror) {
            val m = Matrix().apply { postScale(-1f, 1f) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, false).also { if (it !== bitmap) bitmap.recycle() }
        } else bitmap
        qrScanner.process(InputImage.fromBitmap(scanBmp, 0))
            .addOnSuccessListener { handleBarcodes(it) }
            .addOnCompleteListener { isProcessingQr.set(false); if (!scanBmp.isRecycled) scanBmp.recycle() }
    }

    private fun handleBarcodes(list: List<Barcode>) {
        val state = _controlsState.value
        if (state.detectedUpiPayment != null) return
        val now = System.currentTimeMillis()
        for (b in list) {
            val upi = UpiQrHelper.parseUpiQr(b.rawValue) ?: continue
            if (upi.rawUriString == lastDismissedQr && now - lastDismissedMs < 3000L) continue
            if (state.isSoundEnabled) soundHelper.playUpiSuccessSound()
            _controlsState.update { it.copy(detectedUpiPayment = upi) }
            break
        }
    }

    fun capturePhoto() {
        val c = _controlsState.value
        if (c.isCapturing) return
        when (_sessionState.value) {
            is CameraSessionState.CameraXActive -> {
                val ic = imageCaptureUseCase ?: return
                _controlsState.update { it.copy(isCapturing = true) }
                captureWatchdogJob?.cancel()
                captureWatchdogJob = viewModelScope.launch {
                    delay(6000L)
                    if (_controlsState.value.isCapturing) {
                        _controlsState.update { it.copy(isCapturing = false, isScreenFlashOverlayVisible = false, statusMessage = "Capture timed out — retry") }
                    }
                }
                val opts = ImageCapture.OutputFileOptions.Builder(appContext.contentResolver, MediaStoreUtils.collectionUri(), MediaStoreUtils.createMediaStoreContentValues())
                    .setMetadata(ImageCapture.Metadata().apply { isReversedHorizontal = c.isMirrorSelfieEnabled }).build()
                ic.takePicture(opts, ContextCompat.getMainExecutor(appContext), object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(r: ImageCapture.OutputFileResults) { captureWatchdogJob?.cancel(); r.savedUri?.let { onSaved(it) } ?: _controlsState.update { it.copy(isCapturing = false) } }
                    override fun onError(e: ImageCaptureException) { captureWatchdogJob?.cancel(); _controlsState.update { it.copy(isCapturing = false, isScreenFlashOverlayVisible = false, statusMessage = e.message) } }
                })
            }
            is CameraSessionState.Camera2FallbackActive -> {
                val ctl = camera2Fallback ?: return
                _controlsState.update { it.copy(isCapturing = true) }
                ctl.capturePhoto(c.isMirrorSelfieEnabled, c.isScreenFlashEnabled,
                    onFlash = { a -> _controlsState.update { it.copy(isScreenFlashOverlayVisible = a) } },
                    onSaved = { onSaved(it) },
                    onErr = { _, m -> _controlsState.update { it.copy(isCapturing = false, isScreenFlashOverlayVisible = false, statusMessage = m) } })
            }
            else -> Unit
        }
    }

    private fun onSaved(uri: Uri) {
        val cur = _controlsState.value
        if (cur.isSoundEnabled && cur.isDocScanEnabled) soundHelper.playDocumentScanSound()
        viewModelScope.launch {
            val thumb = withContext(Dispatchers.IO) {
                val raw = MediaStoreUtils.loadThumbnailBitmap(appContext, uri)
                if (raw != null && cur.isDocScanEnabled) DocumentScannerHelper.enhanceDocument(raw, DocumentEnhanceMode.MAGIC_CLEAN) else raw
            }
            _controlsState.update { it.copy(isCapturing = false, showShutterPulse = true, lastCapturedUri = uri, lastCapturedThumbnail = thumb, statusMessage = if (cur.isDocScanEnabled) "Document scanned & enhanced" else "Saved to Pictures/FrontBypassCamera") }
            delay(180L)
            _controlsState.update { it.copy(showShutterPulse = false) }
        }
    }

    fun pauseAndReleaseCamera() {
        openWatchdogJob?.cancel(); captureWatchdogJob?.cancel()
        soundHelper.release()
        unbindCameraX(); releaseCamera2()
        _controlsState.update { it.copy(isCapturing = false, isScreenFlashOverlayVisible = false) }
    }

    private fun unbindCameraX() {
        cameraStateObserver?.let { boundCamera?.cameraInfo?.cameraState?.removeObserver(it) }
        cameraStateObserver = null; boundCamera = null
        previewUseCase?.setSurfaceProvider(null); previewUseCase = null
        imageAnalysisUseCase?.clearAnalyzer(); imageAnalysisUseCase = null
        imageCaptureUseCase = null; _surfaceRequests.value = null
        runCatching { cameraProvider?.unbindAll() }
    }
    private fun releaseCamera2() { camera2Fallback?.release(); camera2Fallback = null }
    override fun onCleared() { pauseAndReleaseCamera(); runCatching { qrScanner.close() }; analysisExecutor.shutdown(); super.onCleared() }
}