package com.dogecoding.homelight.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.dogecoding.homelight.data.db.LampEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min

/**
 * Manages user-selected and camera-captured lamp icon photos in app-private storage
 * (`filesDir/lamp_icons/`), scaled to a crisp 512x512 square JPEG so icons load quickly
 * and sync cleanly to Google Drive / OneDrive.
 */
class LampIconStorage(private val context: Context) {

    private val iconsDir: File
        get() = File(context.filesDir, ICONS_DIR_NAME).apply { mkdirs() }

    private val cameraCacheDir: File
        get() = File(context.cacheDir, CAMERA_CACHE_DIR_NAME).apply { mkdirs() }

    fun createCameraCaptureUri(): Uri {
        val tempFile = File(cameraCacheDir, "capture_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            tempFile,
        )
    }

    /**
     * Imports an image from a gallery or camera [sourceUri], applies EXIF rotation,
     * center-crops to a square, downscales to at most [MAX_ICON_SIZE_PX], and saves as JPEG.
     *
     * Returns the stored `iconRef` (`"file:<filename>.jpg"`), or `null` on decode failure.
     */
    suspend fun saveIconFromUri(lampId: String, sourceUri: Uri): String? = withContext(Dispatchers.IO) {
        val rawBytes = context.contentResolver.openInputStream(sourceUri)?.use { it.readBytes() }
            ?: return@withContext null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

        val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_ICON_SIZE_PX * 2)
        val decoded = BitmapFactory.decodeByteArray(
            rawBytes,
            0,
            rawBytes.size,
            BitmapFactory.Options().apply { inSampleSize = sampleSize },
        ) ?: return@withContext null

        val exifRotation = runCatching {
            ExifInterface(rawBytes.inputStream()).rotationDegrees
        }.getOrDefault(0)

        val oriented = if (exifRotation != 0) {
            val matrix = Matrix().apply { postRotate(exifRotation.toFloat()) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }

        val side = min(oriented.width, oriented.height)
        val xOffset = (oriented.width - side) / 2
        val yOffset = (oriented.height - side) / 2
        val square = Bitmap.createBitmap(oriented, xOffset, yOffset, side, side).also {
            if (it !== oriented) oriented.recycle()
        }

        val finalBitmap = if (side > MAX_ICON_SIZE_PX) {
            Bitmap.createScaledBitmap(square, MAX_ICON_SIZE_PX, MAX_ICON_SIZE_PX, true).also {
                if (it !== square) square.recycle()
            }
        } else {
            square
        }

        val safeSlug = lampId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val fileName = "lamp_${safeSlug}_${System.currentTimeMillis()}.jpg"
        val targetFile = File(iconsDir, fileName)

        val jpegBytes = ByteArrayOutputStream().use { baos ->
            finalBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, baos)
            baos.toByteArray()
        }
        finalBitmap.recycle()

        FileOutputStream(targetFile).use { it.write(jpegBytes) }
        "${LampEntity.FILE_PREFIX}$fileName"
    }

    fun getIconFile(fileName: String): File = File(iconsDir, fileName)

    fun hasIconFile(fileName: String): Boolean {
        val file = getIconFile(fileName)
        return file.exists() && file.length() > 0L
    }

    suspend fun writeIconBytes(fileName: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        val targetFile = getIconFile(fileName)
        FileOutputStream(targetFile).use { it.write(bytes) }
    }

    suspend fun readIconBytes(fileName: String): ByteArray? = withContext(Dispatchers.IO) {
        val file = getIconFile(fileName)
        if (!file.exists()) return@withContext null
        file.readBytes()
    }

    suspend fun loadBitmap(fileName: String): Bitmap? = withContext(Dispatchers.IO) {
        val file = getIconFile(fileName)
        if (!file.exists()) return@withContext null
        BitmapFactory.decodeFile(file.absolutePath)
    }

    fun deleteIconFile(fileName: String) {
        runCatching {
            val file = getIconFile(fileName)
            if (file.exists()) file.delete()
        }
    }

    private fun computeInSampleSize(width: Int, height: Int, targetMaxDim: Int): Int {
        var inSampleSize = 1
        while (width / inSampleSize > targetMaxDim * 2 || height / inSampleSize > targetMaxDim * 2) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    companion object {
        private const val ICONS_DIR_NAME = "lamp_icons"
        private const val CAMERA_CACHE_DIR_NAME = "camera_captures"
        private const val MAX_ICON_SIZE_PX = 512
        private const val JPEG_QUALITY = 85
    }
}
