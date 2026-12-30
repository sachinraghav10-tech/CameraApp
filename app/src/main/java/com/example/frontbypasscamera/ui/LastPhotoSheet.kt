package com.example.frontbypasscamera.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

@Composable
fun LastPhotoDialog(uri: Uri, thumbnail: Bitmap?, onViewExternal: (Uri) -> Unit, onShare: (Uri) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Last Captured Photo", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                thumbnail?.let {
                    Image(it.asImageBitmap(), "Captured photo", Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop)
                    Spacer(Modifier.height(16.dp))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { onViewExternal(uri) }, modifier = Modifier.weight(1f)) { Text("View") }
                    Button(onClick = { onShare(uri) }, modifier = Modifier.weight(1f)) { Text("Share") }
                }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    }
}