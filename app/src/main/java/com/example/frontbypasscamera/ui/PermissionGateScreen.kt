package com.example.frontbypasscamera.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraFront
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
fun PermissionGateScreen(showRationale: Boolean, isPermanentlyDenied: Boolean, onRequestPermission: () -> Unit, onOpenSettings: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.CameraFront, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(20.dp))
            Text("Front Camera Permission Required", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(
                when {
                    isPermanentlyDenied -> "Camera permission was permanently denied. Enable it in Android App Settings."
                    showRationale -> "This app uses only your front camera while bypassing broken rear hardware."
                    else -> "Grant Camera permission to start the front preview and UPI QR scanner."
                },
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(28.dp))
            if (isPermanentlyDenied) Button(onClick = onOpenSettings) { Text("Open App Settings") }
            else Button(onClick = onRequestPermission) { Text("Grant Camera Permission") }
        }
    }
}