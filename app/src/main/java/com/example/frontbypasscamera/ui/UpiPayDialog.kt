package com.example.frontbypasscamera.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.example.frontbypasscamera.upi.UpiPaymentData

@Composable
fun UpiPayDialog(payment: UpiPaymentData, isGPayInstalled: Boolean, hasOtherUpiApps: Boolean, onPayWithGPay: (UpiPaymentData) -> Unit, onPayWithOtherUpi: (UpiPaymentData) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("UPI QR Detected") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                payment.payeeName?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
                Text("UPI ID: ${payment.payeeVpa}", fontFamily = FontFamily.Monospace)
                payment.amount?.let { Text("Amount: ${payment.currency} $it", style = MaterialTheme.typography.titleMedium) }
                payment.note?.let { Text("Note: $it") }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasOtherUpiApps && isGPayInstalled) OutlinedButton(onClick = { onPayWithOtherUpi(payment) }) { Text("Other UPI") }
                if (isGPayInstalled) Button(onClick = { onPayWithGPay(payment) }) { Text("Pay via GPay") }
                else if (hasOtherUpiApps) Button(onClick = { onPayWithOtherUpi(payment) }) { Text("Pay via UPI") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}