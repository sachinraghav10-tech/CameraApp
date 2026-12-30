package com.example.frontbypasscamera.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.example.frontbypasscamera.camera.CameraSessionState

@Composable
fun CameraDiagnosticScreen(errorState: CameraSessionState.DiagnosticError, onRetry: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.WarningAmber, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(16.dp))
            Text(errorState.title, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(12.dp))
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Engine: ${errorState.engine}", style = MaterialTheme.typography.labelLarge)
                    errorState.errorCode?.let { Text("Code: $it", fontFamily = FontFamily.Monospace) }
                    Spacer(Modifier.height(8.dp))
                    Text(errorState.errorMessage, fontFamily = FontFamily.Monospace)
                }
            }
            Spacer(Modifier.height(24.dp))
            Button(onClick = onRetry) { Text("Retry Front Camera") }
        }
    }
}