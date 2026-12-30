package com.example.frontbypasscamera.upi

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

data class UpiPaymentData(
    val rawUriString: String,
    val payeeVpa: String,
    val payeeName: String?,
    val amount: String?,
    val currency: String,
    val note: String?
)

object UpiQrHelper {
    const val GPAY_INDIA_PACKAGE = "com.google.android.apps.nbu.paisa.user"

    fun parseUpiQr(rawValue: String?): UpiPaymentData? {
        val trimmed = rawValue?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (scheme != "upi" || (host != "pay" && host != "mandate")) return null
        val vpa = uri.getQueryParameter("pa")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return UpiPaymentData(
            rawUriString = trimmed,
            payeeVpa = vpa,
            payeeName = uri.getQueryParameter("pn")?.trim()?.takeIf { it.isNotEmpty() },
            amount = uri.getQueryParameter("am")?.trim()?.takeIf { it.isNotEmpty() },
            currency = uri.getQueryParameter("cu")?.trim()?.takeIf { it.isNotEmpty() } ?: "INR",
            note = uri.getQueryParameter("tn")?.trim()?.takeIf { it.isNotEmpty() }
        )
    }

    fun isGPayInstalled(context: Context): Boolean {
        val intent = createGPayIntent(Uri.parse("upi://pay?pa=test@upi&cu=INR"))
        val pm = context.packageManager
        val res = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.resolveActivity(intent, 0)
        }
        return res != null
    }

    fun hasAnyUpiApp(context: Context): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay?pa=test@upi&cu=INR"))
        val pm = context.packageManager
        val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        return list.isNotEmpty()
    }

    fun createGPayIntent(upiUri: Uri): Intent = Intent(Intent.ACTION_VIEW).apply {
        data = upiUri
        setPackage(GPAY_INDIA_PACKAGE)
    }

    fun createGenericUpiIntent(upiUri: Uri): Intent =
        Intent.createChooser(Intent(Intent.ACTION_VIEW, upiUri), "Pay with UPI app")

    fun extractUpiResultSummary(data: Intent?): String? {
        val response = data?.getStringExtra("response") ?: return null
        val status = response.split("&")
            .firstOrNull { it.startsWith("Status=", ignoreCase = true) }
            ?.substringAfter("=")?.uppercase()
        return when (status) {
            "SUCCESS" -> "GPay: Payment succeeded"
            "SUBMITTED" -> "GPay: Payment submitted / pending"
            "FAILURE", "FAILED" -> "GPay: Payment failed or cancelled"
            else -> if (status != null) "GPay status: $status" else null
        }
    }
}