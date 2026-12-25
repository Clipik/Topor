package app.topor.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File

/** Where the camera app writes a new receipt photo. */
fun newShotUri(context: Context): Uri {
    val dir = File(context.cacheDir, "shots").apply { mkdirs() }
    val file = File(dir, "shot.jpg")
    file.delete()
    return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
}

/**
 * Reads a photo, turns it upright, shrinks it so the long side is at most [maxSide] pixels
 * and returns JPEG bytes. Null when the picture cannot be read.
 */
fun loadJpeg(context: Context, uri: Uri, maxSide: Int = 1600): ByteArray? = try {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val longSide = maxOf(bounds.outWidth, bounds.outHeight)
    if (longSide <= 0) {
        null
    } else {
        var sample = 1
        while (longSide / (sample * 2) >= maxSide) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        if (bitmap == null) {
            null
        } else {
            val degrees = resolver.openInputStream(uri)?.use { stream ->
                when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
            val scale = minOf(1f, maxSide.toFloat() / maxOf(bitmap.width, bitmap.height))
            val matrix = Matrix().apply {
                postScale(scale, scale)
                postRotate(degrees)
            }
            val upright = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            ByteArrayOutputStream().use { out ->
                upright.compress(Bitmap.CompressFormat.JPEG, 85, out)
                out.toByteArray()
            }
        }
    }
} catch (e: Exception) {
    null
} catch (e: OutOfMemoryError) {
    null
}
