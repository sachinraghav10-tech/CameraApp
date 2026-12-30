package com.example.frontbypasscamera.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.*
import android.media.ImageReader
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Size
import android.view.Surface
import android.view.TextureView
import com.example.frontbypasscamera.storage.MediaStoreUtils
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max

class Camera2FallbackController(
    private val context: Context,
    private val frontCameraId: String,
    private val sensorOrientation: Int,
    private val onSessionReady: () -> Unit,
    private val onError: (Int?, String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var previewSize: Size = Size(1280, 720)
    private var textureView: TextureView? = null
    private val isReleased = AtomicBoolean(false)
    private val isCaptureInProgress = AtomicBoolean(false)

    @Volatile private var pendingMirrorSelfie = false
    @Volatile private var pendingOnSaved: ((Uri) -> Unit)? = null
    @Volatile private var pendingOnCaptureError: ((Int?, String) -> Unit)? = null

    fun attachTextureView(view: TextureView) {
        textureView = view
        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) = openFrontCamera(w, h)
            override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) = configureTransform(w, h)
            override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean = true
            override fun onSurfaceTextureUpdated(s: SurfaceTexture) = Unit
        }
        if (view.isAvailable) openFrontCamera(view.width, view.height)
    }

    fun start() {
        isReleased.set(false)
        if (bgThread == null) {
            bgThread = HandlerThread("FrontCamera2Bg").also { it.start(); bgHandler = Handler(it.looper) }
        }
        textureView?.let { if (it.isAvailable && cameraDevice == null) openFrontCamera(it.width, it.height) }
    }

    fun refreshTransform() {
        val tv = textureView ?: return
        if (tv.width > 0 && tv.height > 0) mainHandler.post { configureTransform(tv.width, tv.height) }
    }

    fun grabPreviewBitmap(targetWidth: Int = 480, targetHeight: Int = 640): Bitmap? {
        val tv = textureView ?: return null
        if (!tv.isAvailable || tv.width == 0 || tv.height == 0) return null
        return runCatching { tv.getBitmap(targetWidth, targetHeight) }.getOrNull()
    }

    @SuppressLint("MissingPermission")
    private fun openFrontCamera(viewWidth: Int, viewHeight: Int) {
        if (isReleased.get()) return
        start()
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: run { mainHandler.post { onError(null, "CameraManager unavailable.") }; return }
        try {
            val chars = manager.getCameraCharacteristics(frontCameraId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?: run { mainHandler.post { onError(null, "Null stream config map for front ID=$frontCameraId") }; return }
            val jpeg = map.getOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width * it.height } ?: Size(1920, 1080)
            val choices = map.getOutputSizes(SurfaceTexture::class.java)
            previewSize = choices?.filter { it.width <= 1920 && it.height <= 1080 }
                ?.minByOrNull { abs(it.width - max(viewWidth, viewHeight).coerceAtLeast(1280)) }
                ?: choices?.firstOrNull() ?: Size(1280, 720)

            imageReader?.close()
            imageReader = ImageReader.newInstance(jpeg.width, jpeg.height, ImageFormat.JPEG, 2).apply {
                setOnImageAvailableListener({ reader ->
                    val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                    try {
                        val buf = img.planes[0].buffer
                        val bytes = ByteArray(buf.remaining()).also { buf.get(it) }
                        MediaStoreUtils.saveJpegBytesToMediaStore(context, bytes, pendingMirrorSelfie)
                            .onSuccess { uri -> mainHandler.post { pendingOnSaved?.invoke(uri) } }
                            .onFailure { err -> mainHandler.post { pendingOnCaptureError?.invoke(null, err.message ?: "Save failed") } }
                    } finally {
                        img.close()
                        isCaptureInProgress.set(false)
                    }
                }, bgHandler)
            }
            mainHandler.post { configureTransform(viewWidth, viewHeight) }
            manager.openCamera(frontCameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (isReleased.get()) { camera.close(); return }
                    cameraDevice = camera
                    createSession(camera)
                }
                override fun onDisconnected(camera: CameraDevice) {
                    camera.close(); cameraDevice = null
                    mainHandler.post { onError(CameraAccessException.CAMERA_DISCONNECTED, "Front camera disconnected.") }
                }
                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close(); cameraDevice = null
                    mainHandler.post { onError(error, "Camera2 device error code=$error") }
                }
            }, bgHandler)
        } catch (t: Throwable) {
            mainHandler.post { onError(null, "Camera2 fallback failed: ${t.message}") }
        }
    }

    private fun createSession(camera: CameraDevice) {
        val st = textureView?.surfaceTexture ?: return
        val readerSurface = imageReader?.surface ?: return
        st.setDefaultBufferSize(previewSize.width, previewSize.height)
        val previewSurface = Surface(st)
        val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(previewSurface)
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
        }
        @Suppress("DEPRECATION")
        camera.createCaptureSession(listOf(previewSurface, readerSurface), object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (isReleased.get()) { session.close(); return }
                captureSession = session
                runCatching { session.setRepeatingRequest(req.build(), null, bgHandler) }
                    .onSuccess { mainHandler.post { onSessionReady() } }
                    .onFailure { mainHandler.post { onError(null, it.message ?: "Preview failed") } }
            }
            override fun onConfigureFailed(session: CameraCaptureSession) {
                mainHandler.post { onError(null, "CaptureSession configuration failed.") }
            }
        }, bgHandler)
    }

    fun capturePhoto(mirrorSelfie: Boolean, useScreenFlash: Boolean, onFlash: (Boolean) -> Unit, onSaved: (Uri) -> Unit, onErr: (Int?, String) -> Unit) {
        val dev = cameraDevice; val ses = captureSession; val rdr = imageReader
        if (dev == null || ses == null || rdr == null) return onErr(null, "Front camera not ready.")
        if (!isCaptureInProgress.compareAndSet(false, true)) return
        pendingMirrorSelfie = mirrorSelfie; pendingOnSaved = onSaved; pendingOnCaptureError = onErr
        val fire = {
            runCatching {
                val displayRot = textureView?.display?.rotation ?: Surface.ROTATION_0
                val deg = when (displayRot) { Surface.ROTATION_90 -> 90; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 270; else -> 0 }
                val b = dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(rdr.surface)
                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    set(CaptureRequest.JPEG_ORIENTATION, (sensorOrientation + deg) % 360)
                }
                ses.capture(b.build(), object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, res: TotalCaptureResult) {
                        if (useScreenFlash) mainHandler.post { onFlash(false) }
                    }
                    override fun onCaptureFailed(s: CameraCaptureSession, r: CaptureRequest, f: CaptureFailure) {
                        isCaptureInProgress.set(false)
                        mainHandler.post { if (useScreenFlash) onFlash(false); onErr(f.reason, "Capture failed") }
                    }
                }, bgHandler)
            }.onFailure {
                isCaptureInProgress.set(false)
                mainHandler.post { if (useScreenFlash) onFlash(false); onErr(null, it.message ?: "Capture error") }
            }
        }
        if (useScreenFlash) { onFlash(true); mainHandler.postDelayed({ fire() }, 220L) } else fire()
    }

    private fun configureTransform(w: Int, h: Int) {
        val tv = textureView ?: return
        if (w == 0 || h == 0) return
        val rot = tv.display?.rotation ?: Surface.ROTATION_0
        val m = Matrix()
        val viewRect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val cx = viewRect.centerX(); val cy = viewRect.centerY()
        if (rot == Surface.ROTATION_90 || rot == Surface.ROTATION_270) {
            val buf = RectF(0f, 0f, previewSize.height.toFloat(), previewSize.width.toFloat())
            buf.offset(cx - buf.centerX(), cy - buf.centerY())
            m.setRectToRect(viewRect, buf, Matrix.ScaleToFit.FILL)
            val s = max(h.toFloat() / previewSize.height, w.toFloat() / previewSize.width)
            m.postScale(s, s, cx, cy)
            m.postRotate((90 * (rot - 2)).toFloat(), cx, cy)
        } else {
            val portrait = sensorOrientation == 90 || sensorOrientation == 270
            val cw = if (portrait) previewSize.height.toFloat() else previewSize.width.toFloat()
            val ch = if (portrait) previewSize.width.toFloat() else previewSize.height.toFloat()
            val cs = max(w / cw, h / ch)
            m.setScale((cw * cs) / w, (ch * cs) / h, cx, cy)
            if (rot == Surface.ROTATION_180) m.postRotate(180f, cx, cy)
        }
        tv.setTransform(m)
    }

    fun release() {
        isReleased.set(true)
        runCatching { captureSession?.close() }; captureSession = null
        runCatching { cameraDevice?.close() }; cameraDevice = null
        runCatching { imageReader?.close() }; imageReader = null
        bgThread?.quitSafely(); bgThread = null; bgHandler = null
    }
}