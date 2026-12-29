package com.dristi.app.platform.documents

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class PreparedDocumentFile(
    val file: File,
    val title: String,
    val mimeType: String,
)

/**
 * Copies picked or captured documents into app-private storage (`filesDir/documents/`).
 * Images are downscaled to ≤ 1,600 px on the long edge and re-encoded as JPEG q80.
 * PDFs and other document formats are copied untouched.
 */
class DocumentPreprocessor(
    private val context: Context,
) {
    private val docsDir: File
        get() = File(context.applicationContext.filesDir, "documents").apply { mkdirs() }

    fun prepareFromUri(uri: Uri): PreparedDocumentFile {
        val resolver = context.applicationContext.contentResolver
        val rawMime = resolver.getType(uri).orEmpty().ifBlank { "application/octet-stream" }
        val displayName = queryDisplayName(uri) ?: "document_${System.currentTimeMillis()}"
        val id = UUID.randomUUID().toString()

        return if (rawMime.startsWith("image/", ignoreCase = true)) {
            val outFile = File(docsDir, "$id.jpg")
            downscaleImageToJpeg(uri, outFile)
            PreparedDocumentFile(
                file = outFile,
                title = displayName,
                mimeType = "image/jpeg",
            )
        } else {
            val ext = extensionForMime(rawMime, displayName)
            val normalizedMime = normalizeTextMime(rawMime, displayName)
            val outFile = File(docsDir, "$id.$ext")
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output -> input.copyTo(output) }
            } ?: error("Unable to open selected document")
            PreparedDocumentFile(
                file = outFile,
                title = displayName,
                mimeType = normalizedMime,
            )
        }
    }

    fun prepareFromBitmap(bitmap: Bitmap, title: String = "Scanned page"): PreparedDocumentFile {
        val id = UUID.randomUUID().toString()
        val outFile = File(docsDir, "$id.jpg")
        val scaled = scaleDownIfNeeded(bitmap, MAX_LONG_EDGE_PX)
        FileOutputStream(outFile).use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        }
        if (scaled !== bitmap) {
            scaled.recycle()
        }
        return PreparedDocumentFile(
            file = outFile,
            title = title,
            mimeType = "image/jpeg",
        )
    }

    private fun downscaleImageToJpeg(uri: Uri, outFile: File) {
        val resolver = context.applicationContext.contentResolver
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) {
            error("Unable to decode image bounds")
        }
        val srcW = boundsOpts.outWidth
        val srcH = boundsOpts.outHeight
        var sampleSize = 1
        while (maxOf(srcW, srcH) / sampleSize > MAX_LONG_EDGE_PX * 2) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
            ?: error("Unable to decode selected image")
        val scaled = scaleDownIfNeeded(decoded, MAX_LONG_EDGE_PX)
        FileOutputStream(outFile).use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        }
        if (scaled !== decoded) scaled.recycle()
        decoded.recycle()
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val maxDim = maxOf(bitmap.width, bitmap.height)
        if (maxDim <= maxEdge) return bitmap
        val ratio = maxEdge.toFloat() / maxDim.toFloat()
        val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun queryDisplayName(uri: Uri): String? =
        runCatching {
            context.applicationContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun normalizeTextMime(mimeType: String, displayName: String): String {
        val lowerName = displayName.lowercase()
        return when {
            lowerName.endsWith(".md") || lowerName.endsWith(".markdown") -> "text/markdown"
            lowerName.endsWith(".txt") || lowerName.endsWith(".log") -> "text/plain"
            else -> mimeType
        }
    }

    private fun extensionForMime(mimeType: String, displayName: String): String {
        val lowerName = displayName.lowercase()
        return when {
            lowerName.endsWith(".md") || lowerName.endsWith(".markdown") -> "md"
            mimeType.contains("markdown", ignoreCase = true) -> "md"
            mimeType.contains("pdf", ignoreCase = true) -> "pdf"
            mimeType.contains("tiff", ignoreCase = true) -> "tiff"
            mimeType.contains("word", ignoreCase = true) -> "docx"
            mimeType.equals("audio/mpeg", ignoreCase = true) -> "mp3"
            mimeType.equals("audio/wav", ignoreCase = true) || mimeType.equals("audio/x-wav", ignoreCase = true) -> "wav"
            mimeType.equals("audio/mp4", ignoreCase = true) -> "m4a"
            mimeType.equals("audio/ogg", ignoreCase = true) -> "ogg"
            mimeType.equals("video/mp4", ignoreCase = true) -> "mp4"
            mimeType.equals("video/quicktime", ignoreCase = true) -> "mov"
            mimeType.equals("video/webm", ignoreCase = true) -> "webm"
            mimeType.startsWith("text/", ignoreCase = true) -> "txt"
            displayName.contains('.') -> displayName.substringAfterLast('.').lowercase().take(6)
            else -> "bin"
        }
    }

    companion object {
        const val MAX_LONG_EDGE_PX = 1_600
        const val JPEG_QUALITY = 80
    }
}
