package com.qingyuan.lslife.feature.publish

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 选图后上传前压缩与 EXIF 方向矫正：
 * 原生支持 JPG / PNG / WebP / HEIC(HEIF) 及 50MP+ 高像素相机原图，统一输出规范旋转后的轻量化 JPEG。
 */
object ImageCompressor {

    fun compress(
        context: Context,
        filePath: String,
        maxBytes: Int = 500 * 1024,
        maxSide: Int = 1920,
    ): ByteArray {
        val file = File(filePath)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        FileInputStream(file).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("无法读取图片")

        val rotationDegrees = readExifRotation {
            ExifInterface(file.absolutePath)
        }
        val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxSide)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = FileInputStream(file).use { BitmapFactory.decodeStream(it, null, opts) }
            ?: error("无法解码图片")
        return finishCompress(decoded, rotationDegrees, maxBytes, maxSide)
    }

    /** 直接从 Android Photo Picker / ContentResolver Uri 压缩输出 JPEG 字节，原生兼容 HEIC 与超清原图 */
    fun compressUri(
        context: Context,
        uri: Uri,
        maxBytes: Int = 600 * 1024,
        maxSide: Int = 1600,
    ): ByteArray {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            ?: error("无法打开所选图片")
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("所选文件不是有效图片")

        val rotationDegrees = readExifRotation {
            resolver.openInputStream(uri)?.use { ExifInterface(it) }
        }
        val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxSide)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: error("无法解码所选图片")
        return finishCompress(decoded, rotationDegrees, maxBytes, maxSide)
    }

    private fun computeInSampleSize(width: Int, height: Int, maxSide: Int): Int {
        var sample = 1
        val longer = max(width.coerceAtLeast(1), height.coerceAtLeast(1))
        while (longer / sample > maxSide * 2) sample *= 2
        return sample
    }

    private inline fun readExifRotation(exifProvider: () -> ExifInterface?): Int {
        return try {
            val exif = exifProvider() ?: return 0
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } catch (_: Exception) {
            0
        }
    }

    private fun finishCompress(
        initialBitmap: Bitmap,
        rotationDegrees: Int,
        maxBytes: Int,
        maxSide: Int,
    ): ByteArray {
        var bitmap = initialBitmap
        try {
            if (rotationDegrees != 0) {
                val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                if (rotated !== bitmap) {
                    bitmap.recycle()
                    bitmap = rotated
                }
            }

            val scale = max(bitmap.width, bitmap.height).toFloat() / maxSide
            if (scale > 1f) {
                val w = (bitmap.width / scale).roundToInt().coerceAtLeast(1)
                val h = (bitmap.height / scale).roundToInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(bitmap, w, h, true)
                if (scaled !== bitmap) {
                    bitmap.recycle()
                    bitmap = scaled
                }
            }

            var quality = 88
            var bytes = encodeJpeg(bitmap, quality)
            while (bytes.size > maxBytes && quality > 48) {
                quality -= 10
                bytes = encodeJpeg(bitmap, quality)
            }

            var guard = 0
            while (bytes.size > maxBytes && guard < 5) {
                guard++
                val w = (bitmap.width * 0.8f).roundToInt().coerceAtLeast(640)
                val h = (bitmap.height * 0.8f).roundToInt().coerceAtLeast(640)
                if (w >= bitmap.width && h >= bitmap.height) break
                val next = Bitmap.createScaledBitmap(bitmap, w, h, true)
                bitmap.recycle()
                bitmap = next
                bytes = encodeJpeg(bitmap, 72)
            }
            return bytes
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun encodeJpeg(bitmap: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(40, 95), out)
        return out.toByteArray()
    }
}
