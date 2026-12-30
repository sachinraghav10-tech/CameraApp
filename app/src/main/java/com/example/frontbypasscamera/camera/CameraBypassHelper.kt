package com.example.frontbypasscamera.camera

import android.content.Context
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState

data class FrontCameraProbeResult(
    val frontCameraId: String?,
    val sensorOrientation: Int,
    val skippedCameraErrors: List<String>,
    val frontErrorCode: Int?,
    val frontErrorMessage: String?
) {
    val isFrontAvailable: Boolean get() = frontCameraId != null
}

object CameraBypassHelper {
    private const val TAG = "CameraBypassHelper"

    @Volatile var debugSimulateBrokenRearCamera: Boolean = false
    @Volatile var debugForceCamera2Fallback: Boolean = false

    fun probeFrontCameraSafely(context: Context): FrontCameraProbeResult {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return FrontCameraProbeResult(null, 270, emptyList(), null, "CameraManager unavailable.")

        val cameraIds: Array<String> = try {
            manager.cameraIdList
        } catch (e: CameraAccessException) {
            return FrontCameraProbeResult(
                null, 270, emptyList(), e.reason,
                "Failed to query camera list (${cameraAccessReasonToString(e.reason)}): ${e.message}"
            )
        } catch (t: Throwable) {
            return FrontCameraProbeResult(
                null, 270, emptyList(), null,
                "HAL error while enumerating devices: ${t.javaClass.simpleName}: ${t.message}"
            )
        }

        val skippedErrors = mutableListOf<String>()
        var lastFrontCode: Int? = null
        var lastFrontMessage: String? = null

        for (cameraId in cameraIds) {
            try {
                if (debugSimulateBrokenRearCamera && cameraId == "0") {
                    throw CameraAccessException(CameraAccessException.CAMERA_ERROR, "Simulated rear HAL fault")
                }
                val chars = manager.getCameraCharacteristics(cameraId)
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                if (facing != CameraCharacteristics.LENS_FACING_FRONT) continue

                val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                if (map == null) {
                    lastFrontMessage = "Front camera ID=$cameraId returned null stream map"
                    continue
                }
                val sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270
                return FrontCameraProbeResult(cameraId, sensorOrientation, skippedErrors, null, null)
            } catch (e: CameraAccessException) {
                val msg = "Bypassed cameraId=$cameraId (${cameraAccessReasonToString(e.reason)})"
                Log.w(TAG, msg, e)
                skippedErrors.add(msg)
                lastFrontCode = e.reason
            } catch (t: Throwable) {
                val msg = "Bypassed cameraId=$cameraId (${t.javaClass.simpleName}: ${t.message})"
                Log.w(TAG, msg, t)
                skippedErrors.add(msg)
            }
        }

        return FrontCameraProbeResult(
            null, 270, skippedErrors, lastFrontCode,
            lastFrontMessage ?: "No healthy front camera found among IDs: ${cameraIds.joinToString()}"
        )
    }

    fun frontOnlySelector(): CameraSelector =
        CameraSelector.Builder().requireLensFacing(CameraSelector.LENS_FACING_FRONT).build()

    fun mapCameraXError(context: Context, error: CameraState.StateError): Pair<Int, String> {
        val hint = if (OplusCompat.supportsAndroid13CameraPrivacyToggle(context)) {
            " Check Quick Settings -> Camera access tile or Settings -> Privacy -> Permission manager."
        } else ""
        val desc = when (error.code) {
            CameraState.ERROR_CAMERA_IN_USE -> "Front camera is in use by another app or floating window."
            CameraState.ERROR_MAX_CAMERAS_IN_USE -> "Maximum concurrent cameras already open."
            CameraState.ERROR_OTHER_RECOVERABLE_ERROR -> "Recoverable front camera interruption occurred."
            CameraState.ERROR_STREAM_CONFIG -> "Front camera stream configuration is unsupported."
            CameraState.ERROR_CAMERA_DISABLED -> "Camera access is disabled by privacy toggle or policy.$hint"
            CameraState.ERROR_CAMERA_FATAL_ERROR -> "Fatal front camera HAL error. Tap Retry to reinitialize."
            CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> "Camera restricted by Do Not Disturb mode."
            else -> "Unknown CameraX session error."
        }
        return error.code to desc
    }

    fun cameraAccessReasonToString(reason: Int): String = when (reason) {
        CameraAccessException.CAMERA_DISABLED -> "CAMERA_DISABLED ($reason)"
        CameraAccessException.CAMERA_DISCONNECTED -> "CAMERA_DISCONNECTED ($reason)"
        CameraAccessException.CAMERA_ERROR -> "CAMERA_ERROR ($reason)"
        CameraAccessException.CAMERA_IN_USE -> "CAMERA_IN_USE ($reason)"
        CameraAccessException.MAX_CAMERAS_IN_USE -> "MAX_CAMERAS_IN_USE ($reason)"
        else -> "CODE_$reason"
    }
}