package com.dristi.app.platform.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import com.dristi.app.core.log.Log
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

data class EncodedVisionFrame(
    val dataUrl: String,
    val thumbnail: Bitmap,
    val byteSize: Int,
    val width: Int,
    val height: Int,
    val preview: Bitmap = thumbnail,
)

/**
 * Downscales captured frames to max 1024px (preserving aspect ratio) and encodes JPEG @ 70%
 * into a `data:image/jpeg;base64,...` URI for on-demand Sarvam Vision requests.
 */
object VisionFrameEncoder {
    private const val TAG = "VisionFrameEncoder"
    const val MAX_DIMENSION_PX = 1024
    const val THUMBNAIL_MAX_PX = 240
    const val JPEG_QUALITY = 70

    fun encode(source: Bitmap, includeFullPreview: Boolean = false): EncodedVisionFrame {
        val readable = if (source.config == Bitmap.Config.HARDWARE) {
            source.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            source
        }
        val scaled = scaleDown(readable, MAX_DIMENSION_PX)
        val rawThumb = scaleDown(readable, THUMBNAIL_MAX_PX)
        // Always decouple returned bitmaps from caller-owned `source`, because callers may recycle `source` right after encode().
        val thumb = if (rawThumb === source) {
            rawThumb.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            rawThumb
        }
        val preview = if (includeFullPreview) {
            if (scaled === source || scaled === readable) {
                scaled.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                scaled
            }
        } else {
            thumb
        }
        val jpegBytes = ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            out.toByteArray()
        }
        val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val width = scaled.width
        val height = scaled.height
        if (scaled !== source && scaled !== readable && scaled !== thumb && scaled !== preview) {
            scaled.recycle()
        }
        if (readable !== source && readable !== thumb && readable !== preview) {
            readable.recycle()
        }
        return EncodedVisionFrame(
            dataUrl = "data:image/jpeg;base64,$b64",
            thumbnail = thumb,
            byteSize = jpegBytes.size,
            width = width,
            height = height,
            preview = preview,
        )
    }

    fun decodeAndEncodeUri(context: Context, uri: Uri): EncodedVisionFrame? {
        return try {
            val bitmap = decodeBitmapWithFactory(context, uri)
                ?: decodeBitmapWithImageDecoder(context, uri)
            if (bitmap == null) {
                Log.w(TAG, "Unable to decode image URI: scheme=${uri.scheme} authority=${uri.authority}")
                return null
            }
            try {
                encode(bitmap, includeFullPreview = true)
            } finally {
                bitmap.recycle()
            }
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "OOM while decoding image URI: ${e.message}")
            null
        } catch (e: Exception) {
            Log.w(TAG, "Failed to decode/encode image URI: ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }

    private fun decodeBitmapWithFactory(context: Context, uri: Uri): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val openedForBounds = resolver.openInputStream(uri)?.use { stream ->
            // Note: decodeStream always returns null when inJustDecodeBounds = true.
            BitmapFactory.decodeStream(stream, null, bounds)
            true
        } ?: false
        if (!openedForBounds) {
            Log.w(TAG, "openInputStream returned null for bounds check")
            return null
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            Log.w(TAG, "Invalid decoded bounds: ${bounds.outWidth}x${bounds.outHeight}")
            return null
        }

        val orientation = readExifOrientation(context, uri)
        val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_DIMENSION_PX)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        return applyExifOrientation(decoded, orientation)
    }

    private fun decodeBitmapWithImageDecoder(context: Context, uri: Uri): Bitmap? = runCatching {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val (targetW, targetH) = computeScaledDimensions(
                width = info.size.width,
                height = info.size.height,
                maxDim = MAX_DIMENSION_PX,
            )
            if (targetW < info.size.width || targetH < info.size.height) {
                decoder.setTargetSize(targetW, targetH)
            }
        }
    }.onFailure { err ->
        Log.w(TAG, "ImageDecoder fallback failed: ${err.javaClass.simpleName}: ${err.message}")
    }.getOrNull()

    private fun readExifOrientation(context: Context, uri: Uri): Int = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) {
            bitmap.recycle()
        }
        return rotated
    }

    private fun scaleDown(bitmap: Bitmap, maxDim: Int): Bitmap {
        val (newW, newH) = computeScaledDimensions(bitmap.width, bitmap.height, maxDim)
        if (newW == bitmap.width && newH == bitmap.height) return bitmap
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }

    internal fun computeScaledDimensions(width: Int, height: Int, maxDim: Int): Pair<Int, Int> {
        val largest = max(width, height)
        if (largest <= maxDim || largest <= 0 || width <= 0 || height <= 0) {
            return width to height
        }
        val ratio = maxDim.toFloat() / largest.toFloat()
        val newW = (width * ratio).roundToInt().coerceAtLeast(1)
        val newH = (height * ratio).roundToInt().coerceAtLeast(1)
        return newW to newH
    }

    internal fun computeInSampleSize(width: Int, height: Int, targetMax: Int): Int {
        var inSampleSize = 1
        val largest = max(width, height)
        while ((largest / inSampleSize) > targetMax * 2) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    /**
     * K4: Computes a fast downscaled luminance grid (default 16×16) for cheap frame change detection.
     */
    fun computeLuminanceGrid(source: Bitmap, gridSize: Int = 16): IntArray {
        val safeSize = gridSize.coerceIn(4, 32)
        val readable = if (source.config == Bitmap.Config.HARDWARE) {
            source.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            source
        }
        val tiny = Bitmap.createScaledBitmap(readable, safeSize, safeSize, true)
        val pixels = IntArray(safeSize * safeSize)
        tiny.getPixels(pixels, 0, safeSize, 0, 0, safeSize, safeSize)
        if (tiny !== readable && tiny !== source) tiny.recycle()
        if (readable !== source) readable.recycle()

        val luma = IntArray(pixels.size)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            luma[i] = ((r * 299) + (g * 587) + (b * 114)) / 1000
        }
        return luma
    }
}
