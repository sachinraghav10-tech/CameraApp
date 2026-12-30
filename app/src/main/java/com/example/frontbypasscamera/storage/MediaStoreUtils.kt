package com.example.frontbypasscamera.storage

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object MediaStoreUtils {
    private val RELATIVE_PATH = "${Environment.DIRECTORY_PICTURES}/FrontBypassCamera"

    fun collectionUri(): Uri =
        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    fun createMediaStoreContentValues(): ContentValues {
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        return ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "FRONT_$ts.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, RELATIVE_PATH)
        }
    }

    fun saveJpegBytesToMediaStore(context: Context, jpegBytes: ByteArray, mirrorHorizontally: Boolean): Result<Uri> = runCatching {
        val resolver = context.contentResolver
        val bytes = if (mirrorHorizontally) mirrorJpegBytes(jpegBytes) else jpegBytes
        val values = createMediaStoreContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 1) }
        val uri = resolver.insert(collectionUri(), values) ?: error("MediaStore.insert returned null")
        try {
            resolver.openOutputStream(uri)?.use { it.write(bytes); it.flush() } ?: error("OutputStream null")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            uri
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
    }

    private fun mirrorJpegBytes(jpegBytes: ByteArray): ByteArray {
        val exif = runCatching {
            ExifInterface(ByteArrayInputStream(jpegBytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val bmp = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size) ?: return jpegBytes
        val m = Matrix().apply {
            when (exif) {
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            }
            postScale(-1f, 1f)
        }
        val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        if (out !== bmp) bmp.recycle()
        return ByteArrayOutputStream().use { baos ->
            out.compress(Bitmap.CompressFormat.JPEG, 95, baos)
            out.recycle()
            baos.toByteArray()
        }
    }

    fun loadThumbnailBitmap(context: Context, uri: Uri, maxSizePx: Int = 256): Bitmap? =
        runCatching { context.contentResolver.loadThumbnail(uri, Size(maxSizePx, maxSizePx), null) }.getOrNull()

    fun createViewIntent(uri: Uri): Intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "image/jpeg")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun createShareIntent(uri: Uri): Intent = Intent.createChooser(
        Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        },
        "Share photo"
    )
}