package app.bleapp.core.media

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import app.bleapp.core.protocol.ImageCodec
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

object ImageTools {
    const val IMAGE_DIR = "images"

    data class CompressedImage(
        val file: File,
        val width: Int,
        val height: Int,
        val byteSize: Int,
    )

    private val COMPRESS_STEPS = listOf(
        1280 to 80,
        1280 to 62,
        1280 to 48,
        960 to 62,
        960 to 48,
        768 to 58,
    )

    fun compressImage(context: Context, uri: Uri): CompressedImage? {
        val resolver: ContentResolver = context.contentResolver
        val raw = resolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(chunk)
                if (read < 0) break
                total += read
                if (total > 40 * 1024 * 1024) return null
                buffer.write(chunk, 0, read)
            }
            buffer.toByteArray()
        } ?: return null
        if (raw.isEmpty()) return null

        val rotation = ImageExif.rotationDegrees(raw)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val opts = BitmapFactory.Options().apply {
            inSampleSize = ImageExif.inSampleSize(bounds.outWidth, bounds.outHeight, 1280)
        }
        val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size, opts) ?: return null
        val oriented = rotateIfNeeded(decoded, rotation)

        var best: ByteArray? = null
        var bestSize: Pair<Int, Int> = oriented.width to oriented.height
        for ((maxDim, quality) in COMPRESS_STEPS) {
            val stepBitmap = scaleDown(oriented, maxDim)
            val out = ByteArrayOutputStream()
            stepBitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            val bytes = out.toByteArray()
            if (bytes.size <= ImageCodec.MAX_IMAGE_BYTES) {
                val w = stepBitmap.width
                val h = stepBitmap.height
                if (stepBitmap !== oriented) stepBitmap.recycle()
                recycleSafely(oriented, decoded)
                return saveOutgoing(context, bytes, w, h)
            }
            best = bytes
            bestSize = stepBitmap.width to stepBitmap.height
            if (stepBitmap !== oriented) stepBitmap.recycle()
        }
        recycleSafely(oriented, decoded)
        val fallback = best ?: return null
        if (fallback.size > ImageCodec.MAX_IMAGE_BYTES) return null
        return saveOutgoing(context, fallback, bestSize.first, bestSize.second)
    }

    private fun saveOutgoing(context: Context, bytes: ByteArray, width: Int, height: Int): CompressedImage {
        val dir = File(context.filesDir, IMAGE_DIR)
        dir.mkdirs()
        val file = File(dir, "img_${UUID.randomUUID()}.jpg")
        file.writeBytes(bytes)
        return CompressedImage(file, width, height, bytes.size)
    }

    fun decodeSampled(file: File, targetMaxPx: Int): Bitmap? {
        if (!file.exists() || file.length() == 0L) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = ImageExif.inSampleSize(bounds.outWidth, bounds.outHeight, targetMaxPx)
        }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    fun saveToGallery(context: Context, file: File): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !file.exists()) return false
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "BleApp_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/BleApp")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        return try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: return false
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } catch (_: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            false
        }
    }

    private fun recycleSafely(oriented: Bitmap, decoded: Bitmap) {
        if (!oriented.isRecycled) oriented.recycle()
        if (!decoded.isRecycled) decoded.recycle()
    }

    private fun rotateIfNeeded(bitmap: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return bitmap
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    private fun scaleDown(bitmap: Bitmap, maxDim: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / longest
        val w = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val h = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }
}
