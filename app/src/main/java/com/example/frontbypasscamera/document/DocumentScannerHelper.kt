package com.example.frontbypasscamera.document

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.max
import kotlin.math.min

enum class DocumentEnhanceMode { MAGIC_CLEAN, BLACK_AND_WHITE, GRAYSCALE, ORIGINAL }

/**
 * Offline document readability enhancer for ColorOS 13 / Realme UI 4.0.
 * Flattens uneven room shadows using an integral-image local mean map and boosts text contrast
 * without relying on cloud services or extra camera streams.
 */
object DocumentScannerHelper {
    fun enhanceDocument(source: Bitmap, mode: DocumentEnhanceMode): Bitmap {
        if (mode == DocumentEnhanceMode.ORIGINAL) return source.copy(Bitmap.Config.ARGB_8888, false)
        val w = source.width
        val h = source.height
        val total = w * h
        val pixels = IntArray(total)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val gray = IntArray(total)
        for (i in 0 until total) {
            val c = pixels[i]
            gray[i] = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
        }

        val radius = max(12, (min(w, h) * 0.045f).toInt())
        val meanMap = buildLocalMean(gray, w, h, radius)
        val out = IntArray(total)

        for (i in 0 until total) {
            val c = pixels[i]
            val bg = max(36, meanMap[i])
            when (mode) {
                DocumentEnhanceMode.BLACK_AND_WHITE -> {
                    val delta = bg - gray[i]
                    val v = when {
                        delta > 17 -> 12
                        delta < 7 -> 252
                        else -> 252 - ((delta - 7) * 240) / 10
                    }
                    out[i] = Color.rgb(v, v, v)
                }
                DocumentEnhanceMode.GRAYSCALE -> {
                    var v = ((gray[i].toFloat() / bg) * 242f).toInt()
                    v = when {
                        v > 195 -> 255
                        v < 155 -> (v * 0.72f).toInt()
                        else -> (((v - 155) / 40f) * 143f + 112f).toInt()
                    }.coerceIn(0, 255)
                    out[i] = Color.rgb(v, v, v)
                }
                DocumentEnhanceMode.MAGIC_CLEAN -> {
                    val gain = min(2.6f, 246f / bg)
                    var r = Color.red(c) * gain
                    var g = Color.green(c) * gain
                    var b = Color.blue(c) * gain
                    val luma = r * 0.299f + g * 0.587f + b * 0.114f
                    val sat = max(r, max(g, b)) - min(r, min(g, b))
                    if (luma > 188f && sat < 45f) {
                        val lift = min(1f, (luma - 188f) / 48f)
                        r += (255f - r) * lift
                        g += (255f - g) * lift
                        b += (255f - b) * lift
                    } else if (luma < 165f) {
                        r *= 0.86f; g *= 0.86f; b *= 0.86f
                    }
                    out[i] = Color.rgb(r.toInt().coerceIn(0, 255), g.toInt().coerceIn(0, 255), b.toInt().coerceIn(0, 255))
                }
                DocumentEnhanceMode.ORIGINAL -> out[i] = c
            }
        }

        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun buildLocalMean(gray: IntArray, w: Int, h: Int, radius: Int): IntArray {
        val stride = w + 1
        val integral = LongArray(stride * (h + 1))
        for (y in 1..h) {
            var rowSum = 0L
            val srcRow = (y - 1) * w
            val curRow = y * stride
            val prevRow = (y - 1) * stride
            for (x in 1..w) {
                rowSum += gray[srcRow + x - 1]
                integral[curRow + x] = integral[prevRow + x] + rowSum
            }
        }
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - radius)
            val y1 = min(h, y + radius + 1)
            val r0 = y0 * stride
            val r1 = y1 * stride
            for (x in 0 until w) {
                val x0 = max(0, x - radius)
                val x1 = min(w, x + radius + 1)
                val area = (x1 - x0) * (y1 - y0)
                val sum = integral[r1 + x1] - integral[r0 + x1] - integral[r1 + x0] + integral[r0 + x0]
                out[y * w + x] = (sum / area).toInt()
            }
        }
        return out
    }
}