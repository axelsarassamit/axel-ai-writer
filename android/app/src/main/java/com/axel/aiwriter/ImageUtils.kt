package com.axel.aiwriter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

object ImageUtils {
    private const val MAX_INPUT_BYTES = 25 * 1024 * 1024
    private const val CACHE_FILENAME = "active_screenshot.jpg"

    data class LoadedImage(
        val bytes: ByteArray,
        val mimeType: String,
        val width: Int,
        val height: Int,
        val cachePath: String
    )

    fun loadAndOptimize(context: Context, uri: Uri, maxEdge: Int = 1600): LoadedImage {
        val rawBytes = readUriBytes(context, uri)
        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(rawBytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IllegalArgumentException("Could not decode the selected image.")
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
        }
        var bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
            ?: throw IllegalArgumentException("Could not decode the selected image.")

        val rotated = applyExifOrientation(bitmap, orientation)
        if (rotated !== bitmap) {
            bitmap.recycle()
            bitmap = rotated
        }

        val longest = max(bitmap.width, bitmap.height)
        if (longest > maxEdge) {
            val scale = maxEdge.toFloat() / longest.toFloat()
            val targetW = max(1, (bitmap.width * scale).roundToInt())
            val targetH = max(1, (bitmap.height * scale).roundToInt())
            val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
            if (scaled !== bitmap) {
                bitmap.recycle()
                bitmap = scaled
            }
        }

        val finalWidth = bitmap.width
        val finalHeight = bitmap.height
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 86, out)
        bitmap.recycle()

        val jpegBytes = out.toByteArray()
        val cacheFile = File(context.cacheDir, CACHE_FILENAME)
        runCatching { cacheFile.writeBytes(jpegBytes) }

        return LoadedImage(
            bytes = jpegBytes,
            mimeType = "image/jpeg",
            width = finalWidth,
            height = finalHeight,
            cachePath = cacheFile.absolutePath
        )
    }

    fun loadFromCache(path: String?): LoadedImage? {
        if (path.isNullOrBlank()) return null
        val file = File(path)
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            val bytes = file.readBytes()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            LoadedImage(
                bytes = bytes,
                mimeType = "image/jpeg",
                width = bounds.outWidth,
                height = bounds.outHeight,
                cachePath = file.absolutePath
            )
        }.getOrNull()
    }

    fun clearCache(context: Context) {
        runCatching {
            val file = File(context.cacheDir, CACHE_FILENAME)
            if (file.exists()) file.delete()
        }
    }

    private fun readUriBytes(context: Context, uri: Uri): ByteArray {
        val stream = try {
            context.contentResolver.openInputStream(uri)
        } catch (sec: SecurityException) {
            throw IllegalArgumentException("Permission to read this image expired. Pick it again.", sec)
        } catch (err: Exception) {
            throw IllegalArgumentException("Could not open the selected image.", err)
        } ?: throw IllegalArgumentException("Could not open the selected image.")

        return stream.use { input ->
            val buffer = ByteArray(8192)
            val out = ByteArrayOutputStream()
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                if (total > MAX_INPUT_BYTES) {
                    throw IllegalArgumentException("Image exceeds 25 MB limit.")
                }
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxEdge: Int): Int {
        var sample = 1
        if (height > maxEdge || width > maxEdge) {
            val halfH = height / 2
            val halfW = width / 2
            while ((halfH / sample) >= maxEdge && (halfW / sample) >= maxEdge) {
                sample *= 2
            }
        }
        return sample
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
