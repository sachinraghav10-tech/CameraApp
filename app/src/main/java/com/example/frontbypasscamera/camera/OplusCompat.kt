package com.example.frontbypasscamera.camera

import android.content.Context
import android.hardware.SensorPrivacyManager
import android.os.Build
import android.util.Size
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.viewfinder.core.ImplementationMode

object OplusCompat {
    private val oplusBrands = setOf("oppo", "realme", "oneplus")

    val isOplusDevice: Boolean
        get() = Build.MANUFACTURER.lowercase() in oplusBrands ||
            Build.BRAND.lowercase() in oplusBrands

    fun preferredViewfinderMode(): ImplementationMode {
        return if (isOplusDevice) ImplementationMode.EMBEDDED else ImplementationMode.EXTERNAL
    }

    fun previewResolutionSelector(): ResolutionSelector = ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        .setResolutionStrategy(
            ResolutionStrategy(
                Size(1440, 1080),
                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
            )
        )
        .build()

    fun imageCaptureResolutionSelector(): ResolutionSelector = ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
        .build()

    fun qrAnalysisResolutionSelector(): ResolutionSelector = ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        .setResolutionStrategy(
            ResolutionStrategy(
                Size(640, 480),
                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
            )
        )
        .build()

    fun supportsAndroid13CameraPrivacyToggle(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val spm = context.getSystemService(SensorPrivacyManager::class.java) ?: return false
        return runCatching {
            spm.supportsSensorToggle(SensorPrivacyManager.Sensors.CAMERA)
        }.getOrDefault(false)
    }
}