package com.example.frontbypasscamera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.frontbypasscamera.camera.FrontCameraViewModel
import com.example.frontbypasscamera.ui.CameraScreen
import com.example.frontbypasscamera.ui.PermissionGateScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val vm: FrontCameraViewModel = viewModel()
                val owner = LocalLifecycleOwner.current
                var granted by rememberSaveable { mutableStateOf(hasCam()) }
                var asked by rememberSaveable { mutableStateOf(false) }
                var rationale by rememberSaveable { mutableStateOf(false) }
                var permanent by rememberSaveable { mutableStateOf(false) }

                val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
                    asked = true; granted = ok
                    if (!ok) {
                        val r = ActivityCompat.shouldShowRequestPermissionRationale(this@MainActivity, Manifest.permission.CAMERA)
                        rationale = r; permanent = !r
                    } else { rationale = false; permanent = false }
                }
                DisposableEffect(owner) {
                    val obs = LifecycleEventObserver { _, e ->
                        if (e == Lifecycle.Event.ON_RESUME) { granted = hasCam(); if (granted) { rationale = false; permanent = false } }
                    }
                    owner.lifecycle.addObserver(obs)
                    onDispose { owner.lifecycle.removeObserver(obs) }
                }
                LaunchedEffect(Unit) { if (!granted && !asked) launcher.launch(Manifest.permission.CAMERA) }

                if (granted) CameraScreen(vm, this@MainActivity)
                else PermissionGateScreen(
                    rationale, permanent,
                    onRequestPermission = { launcher.launch(Manifest.permission.CAMERA) },
                    onOpenSettings = { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
                )
            }
        }
    }
    private fun hasCam() = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
}